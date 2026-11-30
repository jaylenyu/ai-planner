"""Engine for the contract-diff harness: HTTP, JWT forging, normalisation, comparison, report."""
import base64
import datetime
import hashlib
import hmac
import http.client
import json
import re
import subprocess
import time
import urllib.parse

SEED = '00000000-0000-4000-8000-'
UUID_RE = re.compile(r'[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}')
TS_RE = re.compile(r'^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}(\.\d+)?Z$')
JWT_RE = re.compile(r'^[A-Za-z0-9_-]{8,}\.[A-Za-z0-9_-]{8,}\.[A-Za-z0-9_-]*$')
HEX_RE = re.compile(r'[0-9a-f]{32,}')
MS_RE = re.compile(r'(?<![0-9])1[0-9]{12}(?![0-9])')
TS_TOLERANCE_S = 30

USERS = {
    'alice': ('00000000-0000-4000-8000-000000000001', 'alice@example.test', 'alice', 'USER', False),
    'bob': ('00000000-0000-4000-8000-000000000002', 'bob@example.test', '밥', 'USER', False),
    'admin': ('00000000-0000-4000-8000-000000000003', 'admin@example.test', '관리자', 'ADMIN', False),
    'viewer': ('00000000-0000-4000-8000-000000000004', 'viewer@example.test', 'viewer', 'ADMIN', True),
    'social': ('00000000-0000-4000-8000-000000000005', 'social@example.test', '소셜유저', 'USER', False),
    'naveronly': ('00000000-0000-4000-8000-000000000006', None, 'naveronly', 'USER', False),
    'suspended': ('00000000-0000-4000-8000-000000000007', 'suspended@example.test', 'suspended', 'USER', False),
    'deleted': ('00000000-0000-4000-8000-000000000008', 'deleted@example.test', 'deleted', 'USER', False),
    'carol': ('00000000-0000-4000-8000-000000000009', 'carol@example.test', 'carol', 'USER', False),
    'grace': ('00000000-0000-4000-8000-000000000010', 'grace@example.test', 'grace', 'USER', False),
    'expired': ('00000000-0000-4000-8000-000000000011', 'expired@example.test', 'expired', 'USER', False),
    'frank': ('00000000-0000-4000-8000-000000000012', 'frank@example.test', 'frank', 'USER', False),
}


def uid(name):
    return USERS[name][0]


# ── numbers keep their raw JSON text so 1 vs 1.0 vs 1.0E8 are distinguishable ──────────────────
class Num:
    def __init__(self, s):
        self.s = s

    def __repr__(self):
        return self.s


class Tok:
    """Normalised leaf (timestamp, masked token ...)."""

    def __init__(self, kind, val):
        self.kind, self.val = kind, val

    def __repr__(self):
        return '<%s:%s>' % (self.kind, self.val) if self.kind != 'ts' else str(self.val)


def b64url(b):
    return base64.urlsafe_b64encode(b).rstrip(b'=').decode()


def b64url_dec(s):
    return base64.urlsafe_b64decode(s + '=' * (-len(s) % 4))


def jwt_sign(claims, secret, alg='HS256', header_extra=None):
    hdr = {'alg': alg, 'typ': 'JWT'}
    if header_extra:
        hdr.update(header_extra)
    h = b64url(json.dumps(hdr, separators=(',', ':')).encode())
    p = b64url(json.dumps(claims, separators=(',', ':')).encode())
    if alg == 'none':
        return '%s.%s.' % (h, p)
    digest = {'HS256': hashlib.sha256, 'HS384': hashlib.sha384, 'HS512': hashlib.sha512}[alg]
    sig = hmac.new(secret.encode(), ('%s.%s' % (h, p)).encode(), digest).digest()
    return '%s.%s.%s' % (h, p, b64url(sig))


def jwt_decode(tok):
    try:
        h, p, _ = tok.split('.')
        return json.loads(b64url_dec(h)), json.loads(b64url_dec(p))
    except Exception:
        return None, None


class Env:
    def __init__(self, a):
        self.secret = a.secret
        self.servers = {'nest': a.nest, 'spring': a.spring}
        self.redis = {'nest': a.redis_nest, 'spring': a.redis_spring}
        self.seed_now = datetime.datetime.strptime(a.seed_now, '%Y-%m-%d %H:%M:%S.%f')
        self.daily_limit = a.daily_limit
        self.state = {'nest': {}, 'spring': {}}
        self.shared = {}  # values visible to both servers (e.g. a token issued by one of them)
        self.upd_cache = {}

    # access token as NestJS signs it (claims: sub, nickname, role, adminReadOnly, email?)
    def token(self, who, ttl=900, **over):
        if who in USERS:
            i, email, nick, role, ro = USERS[who]
            claims = {'sub': i, 'nickname': nick, 'role': role, 'adminReadOnly': ro}
            if email:
                claims['email'] = email
        else:
            claims = {'sub': who}
        now = int(time.time())
        claims['iat'] = now
        claims['exp'] = now + ttl
        claims.update(over)
        return jwt_sign(claims, self.secret)

    def redis_cmd(self, server, *args):
        out = subprocess.run(['docker', 'exec', self.redis[server], 'redis-cli'] + [str(x) for x in args],
                             capture_output=True, text=True, timeout=20)
        return out.stdout.strip()

    def link_token_sign(self, payload_obj):
        payload = json.dumps(payload_obj, separators=(',', ':'), ensure_ascii=False)
        sig = hmac.new(self.secret.encode(), payload.encode(), hashlib.sha256).hexdigest()
        return json.dumps({'payload': payload, 'sig': sig}, separators=(',', ':'))


class Ctx:
    """What a case's lambdas see: the server name, its state dict, and a few helpers."""

    def __init__(self, env, name):
        self.env, self.name, self.st = env, name, env.state[name]
        self.base = env.servers[name]

    def get(self, path, who='alice'):
        r = send(self.base, 'GET', path, {'Authorization': 'Bearer ' + self.env.token(who)}, None)
        return r

    def upd(self, plan_id, who='alice'):
        """Current updatedAt of a plan, as this server renders it (optimistic-lock token)."""
        r = self.get('/api/plan/' + plan_id, who)
        try:
            return json.loads(r['text'])['updatedAt']
        except Exception:
            return '1970-01-01T00:00:00.000Z'


class Resp(dict):
    pass


def send(base, method, path, headers, body_bytes):
    u = urllib.parse.urlparse(base)
    conn = http.client.HTTPConnection(u.hostname, u.port, timeout=40)
    h = dict(headers or {})
    try:
        conn.request(method, path, body=body_bytes, headers=h)
        r = conn.getresponse()
        data = r.read()
        hdrs = {}
        for k, v in r.getheaders():
            hdrs.setdefault(k.lower(), []).append(v)
        return Resp(status=r.status, headers=hdrs, raw=data, text=data.decode('utf-8', 'replace'))
    except Exception as e:  # connection reset etc
        return Resp(status=-1, headers={}, raw=b'', text='<<transport error: %r>>' % (e,))
    finally:
        conn.close()


# ── Case model ───────────────────────────────────────────────────────────────────────────────────
class Case:
    def __init__(self, id, method, route, path, auth=None, body=None, raw=None, ctype='application/json',
                 headers=None, pre=None, save=None, mask=None, accept=None, note='', cover=True,
                 compare_headers=None, no_ct=False, section='', accept_diffs=None):
        self.id, self.method, self.route, self.path = id, method, route, path
        self.auth, self.body, self.raw, self.ctype = auth, body, raw, ctype
        self.headers, self.pre, self.save, self.mask = headers or {}, pre, save, mask
        self.accept, self.note, self.cover = accept, note, cover
        self.compare_headers = compare_headers
        self.no_ct, self.section = no_ct, section
        self.accept_diffs = accept_diffs  # list of (kind-prefix, path-prefix); None = accept every diff of the case


def resolve(v, x):
    return v(x) if callable(v) else v


def build_request(env, c, x):
    path = resolve(c.path, x)
    headers = {}
    tok = None
    a = resolve(c.auth, x)
    if a:
        tok = auth_token(env, a)
    if tok is not None:
        headers['Authorization'] = tok[4:] if tok.startswith('RAW:') else 'Bearer ' + tok
    body = None
    if c.raw is not None:
        body = resolve(c.raw, x)
        if isinstance(body, str):
            body = body.encode()
        headers['Content-Type'] = c.ctype
    elif c.body is not None:
        b = resolve(c.body, x)
        body = json.dumps(b, ensure_ascii=False).encode()
        headers['Content-Type'] = 'application/json'
    for k, v in c.headers.items():
        headers[k] = resolve(v, x)
    return path, headers, body


def auth_token(env, a):
    if a in USERS:
        return env.token(a)
    t = env.token('alice')
    now = int(time.time())
    special = {
        'expired': lambda: env.token('alice', ttl=-60),
        'badsig': lambda: t[:-3] + ('AAA' if not t.endswith('AAA') else 'BBB'),
        'wrongsecret': lambda: jwt_sign({'sub': uid('alice'), 'iat': now, 'exp': now + 900}, 'another-secret-another-secret-123456'),
        'none_alg': lambda: jwt_sign({'sub': uid('alice'), 'iat': now, 'exp': now + 900}, '', alg='none'),
        'malformed': lambda: 'not-a-jwt',
        'hs512': lambda: jwt_sign({'sub': uid('alice'), 'iat': now, 'exp': now + 900}, env.secret, alg='HS512'),
        'subonly': lambda: jwt_sign({'sub': uid('alice'), 'exp': now + 900}, env.secret),
        'noexp': lambda: jwt_sign({'sub': uid('alice')}, env.secret),
        'ghost': lambda: env.token('00000000-0000-4000-8000-0000000fffff'),
        'nosub': lambda: jwt_sign({'email': 'alice@example.test', 'exp': now + 900}, env.secret),
        'setup_alice': lambda: jwt_sign({'sub': uid('alice'), 'purpose': 'password_setup', 'iat': now, 'exp': now + 300}, env.secret),
        'rawbasic': lambda: 'RAW:Basic abc',
        'rawlower': lambda: 'RAW:bearer ' + t,
        'rawnoprefix': lambda: 'RAW:' + t,
        'rawempty': lambda: 'RAW:Bearer ',
    }
    if a in special:
        return special[a]()
    return a  # already a token string (from a login response)


# ── normalisation ────────────────────────────────────────────────────────────────────────────────
def parse_json(text):
    try:
        return json.loads(text, parse_float=Num, parse_int=Num, parse_constant=lambda s: Num(s)), True
    except Exception:
        return text, False


def parse_ts(s):
    m = re.match(r'^(\d{4})-(\d{2})-(\d{2})T(\d{2}):(\d{2}):(\d{2})(?:\.(\d+))?Z$', s)
    if not m:
        return None
    y, mo, d, h, mi, se = [int(m.group(i)) for i in range(1, 7)]
    frac = m.group(7) or '0'
    return datetime.datetime(y, mo, d, h, mi, se) + datetime.timedelta(microseconds=int((frac + '000000')[:6]))


def norm_str(s, key=None):
    if TS_RE.match(s):
        return Tok('ts', s)
    if JWT_RE.match(s):
        h, p = jwt_decode(s)
        if p is not None:
            claims = {k: normalize(v, k) for k, v in p.items() if k not in ('iat', 'exp')}
            ttl = p.get('exp', 0) - p.get('iat', 0) if 'iat' in p and 'exp' in p else None
            return Tok('jwt', json.dumps({'alg': h.get('alg'), 'claims': claims, 'ttl': ttl,
                                          'claim_keys': sorted(p.keys())}, ensure_ascii=False, sort_keys=True))
    if key in ('refresh_token',) and re.fullmatch(r'[0-9a-f]{80}', s):
        return Tok('refresh', '80hex')
    s2 = HEX_RE.sub('<hex>', s)
    s2 = MS_RE.sub('<ms>', s2)

    def u(m):
        v = m.group(0)
        return v if v.startswith(SEED) else '<uuid>'
    s2 = UUID_RE.sub(u, s2)
    return s2


def normalize(v, key=None):
    if isinstance(v, dict):
        return {k: normalize(x, k) for k, x in v.items()}
    if isinstance(v, list):
        return [normalize(x, key) for x in v]
    if isinstance(v, str):
        return norm_str(v, key)
    return v


def show(v, limit=170):
    def conv(x):
        if isinstance(x, dict):
            return {k: conv(y) for k, y in x.items()}
        if isinstance(x, list):
            return [conv(y) for y in x]
        if isinstance(x, Num):
            return '#' + x.s
        if isinstance(x, Tok):
            return repr(x)
        return x
    s = json.dumps(conv(v), ensure_ascii=False)
    s = re.sub(r'"#([^"]*)"', r'\1', s)
    return s if len(s) <= limit else s[:limit] + '…(+%d)' % (len(s) - limit)


def jtype(v):
    if v is None:
        return 'null'
    if isinstance(v, bool):
        return 'boolean'
    if isinstance(v, Num):
        return 'number'
    if isinstance(v, str) or isinstance(v, Tok):
        return 'string'
    if isinstance(v, list):
        return 'array'
    if isinstance(v, dict):
        return 'object'
    return type(v).__name__


class Diff:
    def __init__(self, kind, path, nest, spring):
        self.kind, self.path, self.nest, self.spring = kind, path, nest, spring


def cmp_val(a, b, path, out):
    ta, tb = jtype(a), jtype(b)
    if ta != tb:
        out.append(Diff('type', path, show(a, 80), show(b, 80)))
        return
    if ta == 'object':
        for k in sorted(set(a) | set(b)):
            if k not in b:
                out.append(Diff('key-missing-in-spring', path + '.' + k, show(a[k], 80), '(absent)'))
            elif k not in a:
                out.append(Diff('key-extra-in-spring', path + '.' + k, '(absent)', show(b[k], 80)))
            else:
                cmp_val(a[k], b[k], path + '.' + k, out)
    elif ta == 'array':
        if len(a) != len(b):
            out.append(Diff('array-length', path, 'len=%d' % len(a), 'len=%d' % len(b)))
        for i in range(min(len(a), len(b))):
            cmp_val(a[i], b[i], '%s[%d]' % (path, i), out)
    elif ta == 'number':
        if a.s != b.s:
            try:
                same = float(a.s) == float(b.s)
            except ValueError:
                same = False
            out.append(Diff('number-format' if same else 'value', path, a.s, b.s))
    elif isinstance(a, Tok) or isinstance(b, Tok):
        if not (isinstance(a, Tok) and isinstance(b, Tok)) or a.kind != b.kind:
            out.append(Diff('value', path, show(a, 90), show(b, 90)))
        elif a.kind == 'ts':
            sa, sb = re.sub(r'\d', '9', a.val), re.sub(r'\d', '9', b.val)
            if sa != sb:
                out.append(Diff('timestamp-format', path, a.val, b.val))
            else:
                da, db = parse_ts(a.val), parse_ts(b.val)
                if abs((da - db).total_seconds()) > TS_TOLERANCE_S:
                    out.append(Diff('value', path, a.val, b.val))
        elif a.val != b.val:
            out.append(Diff('value', path, show(a, 120), show(b, 120)))
    else:
        if a != b:
            out.append(Diff('value', path, show(a, 120), show(b, 120)))


# ── header comparison ────────────────────────────────────────────────────────────────────────────
HDR_ALWAYS = ['content-type']
HDR_SOMETIMES = ['location', 'set-cookie', 'access-control-allow-origin', 'access-control-allow-credentials',
                 'access-control-allow-methods', 'access-control-allow-headers', 'access-control-max-age',
                 'vary', 'www-authenticate', 'allow', 'content-disposition']


def norm_header(name, vals, base):
    out = []
    for v in vals:
        if name == 'content-type':
            v = re.sub(r'\s*;\s*charset=utf-8', '', v.lower())  # json charset suffix is irrelevant to fetch().json()
        elif name == 'access-control-allow-headers':
            v = ','.join(x.strip().lower() for x in v.split(','))
        elif name == 'location':
            u = urllib.parse.urlparse(v.replace(base, '<BASE>'))
            q = sorted((k, '<x>' if k in ('state', 'nonce', 'code_challenge') else val)
                       for k, val in urllib.parse.parse_qsl(u.query, keep_blank_values=True))
            v = '%s://%s%s?%s' % (u.scheme, u.netloc, u.path, urllib.parse.urlencode(q))
        elif name == 'set-cookie':
            # keep attributes, mask value and expiry
            parts = [p.strip() for p in v.split(';')]
            nv = parts[0].split('=', 1)
            attrs = []
            for p in parts[1:]:
                k = p.split('=', 1)[0].lower()
                if k == 'expires':
                    continue
                attrs.append(p if k != 'max-age' else p)
            v = nv[0] + '=<v>; ' + '; '.join(sorted(a.lower() if '=' not in a else a for a in attrs))
        out.append(v)
    if name == 'vary':
        return ['origin'] if any('origin' in x.lower() for x in vals) else []
    return sorted(out)


def cmp_headers(ra, rb, na, nb, c):
    diffs = []
    names = list(HDR_ALWAYS) + HDR_SOMETIMES
    names += sorted({h for h in list(ra['headers']) + list(rb['headers']) if h.startswith('x-api-')})
    for n in names:
        va = norm_header(n, ra['headers'].get(n, []), na) if n in ra['headers'] else None
        vb = norm_header(n, rb['headers'].get(n, []), nb) if n in rb['headers'] else None
        if n == 'content-type' and c.no_ct:
            continue
        if (n.startswith('access-control-') or n == 'vary') and 'Origin' not in c.headers:
            continue  # NestJS always sets ACAO/Vary, Spring only when the request has an Origin: browser-equivalent
        if n in ('x-api-daily-reset',) and va and vb:
            # same instant (next local midnight) — compare as timestamps
            if va == vb:
                continue
        if va != vb:
            # response bodies of empty replies: Nest sends no content-type, Spring none either; ignore if both absent
            diffs.append(Diff('header:' + n, n, '; '.join(va) if va else '(absent)', '; '.join(vb) if vb else '(absent)'))
    return diffs


# ── running ──────────────────────────────────────────────────────────────────────────────────────
HDR_SKIP = {'date', 'connection', 'keep-alive', 'content-length', 'transfer-encoding', 'x-powered-by'}
HDR_NAMES = {'nest': {}, 'spring': {}}


class Result:
    def __init__(self, c):
        self.unmatched = []
        self.c = c
        self.resp = {}
        self.norm = {}
        self.diffs = []
        self.request = ''


def is_accepted(c, d):
    if not c.accept:
        return False
    if c.accept_diffs is None:
        return True
    return any(d.kind.startswith(k) and (d.path + '').startswith(p) for k, p in c.accept_diffs)


def exec_case(env, c):
    r = Result(c)
    for name in ('nest', 'spring'):
        x = Ctx(env, name)
        if c.pre:
            c.pre(x)
        path, headers, body = build_request(env, c, x)
        if name == 'nest':
            r.request = '%s %s%s' % (c.method, path, (' ' + body.decode()[:90]) if body else '')
        resp = send(x.base, c.method, path, headers, body)
        r.resp[name] = resp
        for h in resp['headers']:
            HDR_NAMES[name][h] = HDR_NAMES[name].get(h, 0) + 1
        parsed, is_json = parse_json(resp['text'])
        if is_json and c.mask:
            parsed = c.mask(parsed)
        resp['parsed'], resp['is_json'] = parsed, is_json
        r.norm[name] = normalize(parsed) if is_json else (parsed if parsed != '' else None)
        if c.save:
            c.save(x, resp)
    na, nb = env.servers['nest'], env.servers['spring']
    a, b = r.resp['nest'], r.resp['spring']
    if a['status'] != b['status']:
        r.diffs.append(Diff('status', 'status', str(a['status']), str(b['status'])))
    r.diffs += cmp_headers(a, b, na, nb, c)
    if a['is_json'] != b['is_json'] or (not a['is_json'] and a['text'] != b['text']):
        r.diffs.append(Diff('body-format', 'body', 'json' if a['is_json'] else repr(a['text'][:80]),
                            'json' if b['is_json'] else repr(b['text'][:80])))
    if a['is_json'] and b['is_json']:
        cmp_val(r.norm['nest'], r.norm['spring'], '$', r.diffs)
    r.unmatched = [d for d in r.diffs if not is_accepted(c, d)]
    return r


def run_all(env, cases, only=None, verbose=False):
    results = []
    for c in cases:
        if only and only not in c.id:
            continue
        r = exec_case(env, c)
        results.append(r)
        mark = 'ok  ' if not r.diffs else 'DIFF'
        if c.accept and r.diffs and not r.unmatched:
            mark = 'acc '
        print('%s %-46s %s -> %s/%s' % (mark, c.id, r.request[:70], r.resp['nest']['status'], r.resp['spring']['status']),
              flush=True)
        if verbose and r.diffs:
            for d in r.diffs:
                print('       %-22s %-28s nest=%s | spring=%s' % (d.kind, d.path, d.nest, d.spring))
    return results


def md(s):
    return str(s).replace('|', '\\|').replace('\n', ' ')


DB_TABLES = ['User', 'RefreshToken', 'OAuthLoginCode', 'PasswordResetToken', 'Plan', 'PlanItem', 'PlanMemo', 'Category',
             'Subscription', 'Payment', 'Workspace', 'WorkspaceMember', 'WorkspaceInvite', 'Notification', 'ApiUsage']
VOLATILE_COLS = {'password', 'timestamp', 'userAgent'}


def db_rows(container, table):
    out = subprocess.run(['docker', 'exec', container, 'psql', '-U', 'postgres', '-d', 'app', '-At', '-c',
                          'SELECT row_to_json(t) FROM "%s" t' % table], capture_output=True, text=True, timeout=60)
    rows = []
    for line in out.stdout.splitlines():
        if not line.strip():
            continue
        o = json.loads(line, parse_float=Num, parse_int=Num)
        for k in list(o):
            if k in ('password',) and o[k]:
                o[k] = '<bcrypt>'
            if k == 'ipAddress' and isinstance(o[k], str):
                o[k] = re.sub(r'^::ffff:', '', o[k])  # Node reports IPv4-mapped peers, Tomcat plain IPv4
        norm = normalize(o)

        def flat(v):
            if isinstance(v, dict):
                return {k: flat(x) for k, x in v.items()}
            if isinstance(v, list):
                return [flat(x) for x in v]
            if isinstance(v, str):
                # DB timestamps have no trailing Z: mask them, they are server-clock values
                v = re.sub(r'\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}(\.\d+)?', '<ts>', v)
                return v
            if isinstance(v, Tok):
                return '<%s>' % v.kind if v.kind != 'jwt' else '<jwt>'
            if isinstance(v, Num):
                return '#' + v.s
            return v
        rows.append(json.dumps(flat(norm), ensure_ascii=False, sort_keys=True))
    return rows


def bcrypt_crosscheck(pg_spring, backend_dir):
    """A password hash written by Spring (registered user reg1) must verify with NestJS's `bcrypt` package."""
    out = subprocess.run(['docker', 'exec', pg_spring, 'psql', '-U', 'postgres', '-d', 'app', '-At', '-c',
                          "SELECT password FROM \"User\" WHERE email = 'reg1@example.test'"],
                         capture_output=True, text=True, timeout=30).stdout.strip()
    if not out:
        return 'skipped (reg1 not registered in this run, e.g. no-Redis mode)'
    res = subprocess.run(['node', '-e', "console.log(require('bcrypt').compareSync('Passw0rd!y', process.argv[1]))", out],
                         cwd=backend_dir, capture_output=True, text=True, timeout=30)
    return '%s (prefix %s)' % ('OK' if res.stdout.strip() == 'true' else 'FAILED', out[:4])


def db_parity(pg_nest, pg_spring):
    """Compare persisted state (ids/timestamps masked) after the whole run: catches writes that differ even when
    the HTTP responses were identical (notification payloads, renumbered items, rawResponse, ApiUsage...)."""
    result = []
    for t in DB_TABLES:
        a = sorted(db_rows(pg_nest, t))
        b = sorted(db_rows(pg_spring, t))
        only_a = [x for x in a if x not in b]
        only_b = [x for x in b if x not in a]
        # multiset difference
        from collections import Counter
        ca, cb = Counter(a), Counter(b)
        only_a = list((ca - cb).elements())
        only_b = list((cb - ca).elements())
        result.append((t, len(a), len(b), only_a, only_b))
    return result


def report(env, cases, results, out_dir, db=None, bcrypt_result=None):
    lines = []
    def fmt_only(r):
        return bool(r.diffs) and all(d.kind == 'number-format' for d in r.diffs)
    def fmt_only_unmatched(r):
        return bool(r.unmatched) and all(d.kind == 'number-format' for d in r.unmatched)
    fmt = [r for r in results if r.diffs and fmt_only_unmatched(r)]
    bad = [r for r in results if r.unmatched and not fmt_only_unmatched(r)]
    acc = [r for r in results if r.diffs and not r.unmatched]
    ok = [r for r in results if not r.diffs]
    routes = sorted({r.c.route for r in results if r.c.cover})
    lines.append('# NestJS vs Spring contract diff')
    lines.append('')
    lines.append('requests compared: %d | identical: %d | number-format-only (JS-equivalent): %d | accepted/explained: %d | UNRESOLVED: %d' %
                 (len(results), len(ok), len(fmt), len(acc), len(bad)))
    lines.append('distinct endpoints (method + route template) exercised: %d' % len(routes))
    lines.append('')
    for title, rs in (('Unresolved differences', bad), ('Accepted / explained differences', acc)):
        lines.append('## ' + title)
        lines.append('')
        if not rs:
            lines.append('(none)')
            lines.append('')
            continue
        lines.append('| case | request | NestJS | Spring | difference (kind @ path: nest => spring) |')
        lines.append('|---|---|---|---|---|')
        for r in rs:
            na = r.resp['nest']
            sp = r.resp['spring']
            nb = show(r.norm['nest'], 110) if na['is_json'] else repr(na['text'][:60])
            sb = show(r.norm['spring'], 110) if sp['is_json'] else repr(sp['text'][:60])
            dd = '<br>'.join('%s @ %s: %s => %s' % (d.kind, d.path, md(d.nest), md(d.spring)) for d in r.diffs[:8])
            if len(r.diffs) > 8:
                dd += '<br>…+%d more' % (len(r.diffs) - 8)
            reason = ('<br>**accepted**: ' + r.c.accept) if r.c.accept else ''
            lines.append('| %s | `%s` | %s %s | %s %s | %s%s |' % (
                r.c.id, md(r.request), na['status'], md(nb), sp['status'], md(sb), dd, reason))
        lines.append('')
    lines.append('## Number-format-only differences (JSON.parse-equivalent, e.g. 127 vs 127.0, 1e-7 vs 1.0E-7)')
    lines.append('')
    paths = {}
    for r in fmt:
        for d in r.diffs:
            paths.setdefault(re.sub(r'\[\d+\]', '[]', d.path), []).append((d.nest, d.spring))
    for p, vals in sorted(paths.items()):
        ex = vals[0]
        lines.append('- `%s` (%d occurrences, e.g. NestJS `%s` vs Spring `%s`)' % (p, len(vals), ex[0], ex[1]))
    lines.append('')
    only_n = sorted(h for h in HDR_NAMES['nest'] if h not in HDR_NAMES['spring'] and h not in HDR_SKIP)
    only_s = sorted(h for h in HDR_NAMES['spring'] if h not in HDR_NAMES['nest'] and h not in HDR_SKIP)
    lines.append('## Response header names seen on only one side (informational, not compared)')
    lines.append('')
    lines.append('- NestJS only: %s' % (', '.join('`%s`' % h for h in only_n) or '(none)'))
    lines.append('- Spring only: %s' % (', '.join('`%s`' % h for h in only_s) or '(none)'))
    lines.append('')
    lines.append('Spring-written bcrypt hash verified by the NestJS bcrypt package: %s' % bcrypt_result)
    lines.append('')
    lines.append('## Persisted-state parity after the run (ids/timestamps masked)')
    lines.append('')
    lines.append('| table | rows NestJS | rows Spring | rows only in NestJS | rows only in Spring |')
    lines.append('|---|---|---|---|---|')
    for t, na_, nb_, oa, ob in (db or []):
        lines.append('| %s | %d | %d | %d | %d |' % (t, na_, nb_, len(oa), len(ob)))
        for x in oa[:3]:
            lines.append('| | | | `%s` | |' % md(x[:260]))
        for x in ob[:3]:
            lines.append('| | | | | `%s` |' % md(x[:260]))
    lines.append('')
    lines.append('## Endpoints exercised')
    lines.append('')
    lines.append(', '.join('`%s`' % r for r in routes))
    text = '\n'.join(lines)
    with open(out_dir + '/report.md', 'w') as f:
        f.write(text)
    dump = []
    for r in results:
        dump.append({'id': r.c.id, 'request': r.request,
                     'nest': {'status': r.resp['nest']['status'], 'body': r.resp['nest']['text'][:1500]},
                     'spring': {'status': r.resp['spring']['status'], 'body': r.resp['spring']['text'][:1500]},
                     'diffs': [[d.kind, d.path, d.nest, d.spring] for d in r.diffs],
                     'accepted': r.c.accept})
    with open(out_dir + '/results.json', 'w') as f:
        json.dump(dump, f, ensure_ascii=False, indent=1)
    print()
    print('requests=%d identical=%d number-format-only=%d accepted=%d UNRESOLVED=%d endpoints=%d' %
          (len(results), len(ok), len(fmt), len(acc), len(bad), len(routes)))
    print('report: %s/report.md' % out_dir)
    print('bcrypt cross-check (Spring hash verified by node bcrypt): %s' % bcrypt_result)
    db_bad = [x for x in (db or []) if x[3] or x[4]]
    print('db parity: %d/%d tables identical' % (len(db or []) - len(db_bad), len(db or [])))
    for t, na_, nb_, oa, ob in db_bad:
        print('  DB DIFF %s rows nest=%d spring=%d' % (t, na_, nb_))
        for x in oa[:3]:
            print('      only nest  :', x[:240])
        for x in ob[:3]:
            print('      only spring:', x[:240])
    for r in bad:
        print('  DIFF %-40s %s' % (r.c.id, r.request[:80]))
        for d in r.diffs[:6]:
            print('       %-24s %-26s nest=%s | spring=%s' % (d.kind, d.path, d.nest[:70], d.spring[:70]))
    return 1 if (bad or db_bad) else 0
