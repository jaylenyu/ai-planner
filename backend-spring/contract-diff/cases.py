"""Request catalogue for the contract diff.

Rules:
  * Every request goes to BOTH servers, in the same order, so both DBs stay equivalent.
  * Never send a *valid* plan/generate or plan/preview body (that would reach the AI pipeline and
    its outbound HTTP).  Only bodies that fail validation (400) are used for those routes.
  * No OAuth callback with a `code` (would hit the provider token endpoint).
"""
import json

from lib import Case, uid, jwt_sign, USERS

SEED = '00000000-0000-4000-8000-'
P101, P102, P103, P104, P105 = [SEED + '000000000%d' % n for n in (101, 102, 103, 104, 105)]
I1011, I1012, I1013 = SEED + '000000001011', SEED + '000000001012', SEED + '000000001013'
I1021, I1041 = SEED + '000000001021', SEED + '000000001041'
C1, C2, C3 = SEED + '0000000000c1', SEED + '0000000000c2', SEED + '0000000000c3'
W1, W2 = SEED + '0000000000d1', SEED + '0000000000d2'
M2011, M2012, M2013 = SEED + '000000002011', SEED + '000000002012', SEED + '000000002013'
N3001, N3004 = SEED + '000000003001', SEED + '000000003004'
GHOST = SEED + '0000000fffff'
PW = 'Passw0rd!x'


def build_cases(env):
    cs = []

    def C(id, method, route, path, **kw):
        cs.append(Case(id, method, route, path, **kw))

    def save_tokens(x, resp):
        try:
            b = json.loads(resp['text'])
            x.st['access'] = b.get('access_token')
            x.st['refresh'] = b.get('refresh_token')
            x.env.shared[x.name + '_access'] = b.get('access_token')
        except Exception:
            pass

    def redis_set(key, val, ttl=600):
        return lambda x: x.env.redis_cmd(x.name, 'SET', key, val, 'EX', ttl)

    def both(*fns):
        def f(x):
            for fn in fns:
                fn(x)
        return f

    # ═══ health / version / generic ═══════════════════════════════════════════════════════════
    def mask_health(b):
        if isinstance(b, dict):
            b = dict(b)
            b['memory'] = {k: ('<N>MB' if isinstance(v, str) and v.endswith('MB') else v) for k, v in b.get('memory', {}).items()}
            if 'uptime' in b:
                b['uptime'] = '<uptime>'
        return b

    C('health.get', 'GET', 'GET /health', '/health', mask=mask_health)
    C('health.api-prefix-absent', 'GET', 'GET /api/health', '/api/health', cover=False)
    C('version.get', 'GET', 'GET /api/version', '/api/version',
      mask=lambda b: {k: '<runtime>' if k in ('node', 'platform') else v for k, v in b.items()} if isinstance(b, dict) else b,
      note='node/platform are runtime strings (node vX / OS vs java / OS)')
    C('budget.limits', 'GET', 'GET /api/budget/limits', '/api/budget/limits')

    # ═══ public auth: email ═══════════════════════════════════════════════════════════════════
    C('auth.email.check.free', 'POST', 'POST /api/auth/email/check', '/api/auth/email/check', body={'email': 'Fresh.User@Example.Test'})
    C('auth.email.check.taken', 'POST', 'POST /api/auth/email/check', '/api/auth/email/check', body={'email': ' ALICE@example.test '})
    C('auth.email.check.invalid', 'POST', 'POST /api/auth/email/check', '/api/auth/email/check', body={'email': 'nope'})
    C('auth.email.check.empty-body', 'POST', 'POST /api/auth/email/check', '/api/auth/email/check', body={})
    C('auth.email.check.unknown-field', 'POST', 'POST /api/auth/email/check', '/api/auth/email/check', body={'email': 'a@b.co', 'x': 1})
    C('auth.email.check.wrong-type', 'POST', 'POST /api/auth/email/check', '/api/auth/email/check', body={'email': 123})
    C('auth.email.request-code.taken', 'POST', 'POST /api/auth/email/request-code', '/api/auth/email/request-code', body={'email': 'alice@example.test'})
    C('auth.email.request-code.no-smtp', 'POST', 'POST /api/auth/email/request-code', '/api/auth/email/request-code', body={'email': 'new1@example.test', 'captchaToken': 'x'})
    C('auth.email.request-code.invalid', 'POST', 'POST /api/auth/email/request-code', '/api/auth/email/request-code', body={'email': 'bad'})
    C('auth.email.verify-code.expired', 'POST', 'POST /api/auth/email/verify-code', '/api/auth/email/verify-code', body={'email': 'reg1@example.test', 'code': '123456'})
    C('auth.email.verify-code.short', 'POST', 'POST /api/auth/email/verify-code', '/api/auth/email/verify-code', body={'email': 'reg1@example.test', 'code': '12'})
    C('auth.email.verify-code.wrong', 'POST', 'POST /api/auth/email/verify-code', '/api/auth/email/verify-code', body={'email': 'reg1@example.test', 'code': '000000'},
      pre=redis_set('email_verify:code:reg1@example.test', '123456', 180))
    C('auth.email.verify-code.ok', 'POST', 'POST /api/auth/email/verify-code', '/api/auth/email/verify-code', body={'email': 'Reg1@Example.test', 'code': '123456'})

    # ═══ register ═════════════════════════════════════════════════════════════════════════════
    reg = {'email': 'reg1@example.test', 'nickname': '새유저', 'password': 'Passw0rd!y', 'agreedTerms': True, 'agreedPrivacy': True}
    C('auth.register.no-agree', 'POST', 'POST /api/auth/register', '/api/auth/register', body=dict(reg, agreedTerms=False, agreedPrivacy=False))
    C('auth.register.short-pw', 'POST', 'POST /api/auth/register', '/api/auth/register', body=dict(reg, password='short', nickname='a'))
    C('auth.register.bad-nickname', 'POST', 'POST /api/auth/register', '/api/auth/register', body=dict(reg, nickname='!!bad!!'))
    C('auth.register.digits-nickname', 'POST', 'POST /api/auth/register', '/api/auth/register', body=dict(reg, nickname='12345'))
    C('auth.register.ok', 'POST', 'POST /api/auth/register', '/api/auth/register', body=reg, save=save_tokens)
    C('auth.register.need-verification', 'POST', 'POST /api/auth/register', '/api/auth/register', body=dict(reg, email='reg2@example.test'))
    C('auth.register.conflict', 'POST', 'POST /api/auth/register', '/api/auth/register', body=dict(reg, email='alice@example.test'),
      pre=redis_set('email_verify:passed:alice@example.test', '1'))
    C('auth.register.unknown-field', 'POST', 'POST /api/auth/register', '/api/auth/register', body=dict(reg, role='ADMIN'))
    C('auth.login.registered', 'POST', 'POST /api/auth/login', '/api/auth/login', body={'email': 'reg1@example.test', 'password': 'Passw0rd!y'}, save=save_tokens)
    C('auth.me.registered', 'GET', 'GET /api/auth/me', '/api/auth/me', auth=lambda x: x.st['access'])

    # ═══ login / admin login ══════════════════════════════════════════════════════════════════
    C('auth.login.ok', 'POST', 'POST /api/auth/login', '/api/auth/login', body={'email': 'Alice@Example.test', 'password': PW}, save=save_tokens)
    C('auth.login.cross-nest-token-me', 'GET', 'GET /api/auth/me', '/api/auth/me', auth=lambda x: x.env.shared['nest_access'],
      note='token issued by NestJS must be accepted by both')
    C('auth.login.cross-spring-token-me', 'GET', 'GET /api/auth/me', '/api/auth/me', auth=lambda x: x.env.shared['spring_access'],
      note='token issued by Spring must be accepted by both')
    C('auth.login.cross-nest-token-plan', 'GET', 'GET /api/plan/list', '/api/plan/list', auth=lambda x: x.env.shared['nest_access'])
    C('auth.login.cross-spring-token-plan', 'GET', 'GET /api/plan/list', '/api/plan/list', auth=lambda x: x.env.shared['spring_access'])
    C('auth.login.wrong-pw', 'POST', 'POST /api/auth/login', '/api/auth/login', body={'email': 'alice@example.test', 'password': 'wrong'})
    C('auth.login.unknown-email', 'POST', 'POST /api/auth/login', '/api/auth/login', body={'email': 'nobody@example.test', 'password': PW})
    C('auth.login.oauth-only', 'POST', 'POST /api/auth/login', '/api/auth/login', body={'email': 'social@example.test', 'password': PW})
    C('auth.login.suspended', 'POST', 'POST /api/auth/login', '/api/auth/login', body={'email': 'suspended@example.test', 'password': PW})
    C('auth.login.deleted', 'POST', 'POST /api/auth/login', '/api/auth/login', body={'email': 'deleted@example.test', 'password': PW})
    C('auth.login.invalid-email', 'POST', 'POST /api/auth/login', '/api/auth/login', body={'email': 'x', 'password': PW})
    C('auth.login.empty-body', 'POST', 'POST /api/auth/login', '/api/auth/login', body={})
    C('auth.login.no-body', 'POST', 'POST /api/auth/login', '/api/auth/login')
    C('auth.login.unknown-field', 'POST', 'POST /api/auth/login', '/api/auth/login', body={'email': 'alice@example.test', 'password': PW, 'remember': True})
    C('auth.login.lockout-1', 'POST', 'POST /api/auth/login', '/api/auth/login', body={'email': 'expired@example.test', 'password': 'bad1'})
    for i in (2, 3, 4):
        C('auth.login.lockout-%d' % i, 'POST', 'POST /api/auth/login', '/api/auth/login', body={'email': 'expired@example.test', 'password': 'bad%d' % i})
    C('auth.login.lockout-5', 'POST', 'POST /api/auth/login', '/api/auth/login', body={'email': 'expired@example.test', 'password': 'bad5'})
    C('auth.login.locked-correct-pw', 'POST', 'POST /api/auth/login', '/api/auth/login', body={'email': 'expired@example.test', 'password': PW})
    C('auth.admin-login.ok', 'POST', 'POST /api/auth/admin/login', '/api/auth/admin/login', body={'email': 'admin@example.test', 'password': PW}, save=save_tokens)
    C('auth.admin-login.viewer', 'POST', 'POST /api/auth/admin/login', '/api/auth/admin/login', body={'email': 'viewer@example.test', 'password': PW})
    C('auth.admin-login.non-admin', 'POST', 'POST /api/auth/admin/login', '/api/auth/admin/login', body={'email': 'bob@example.test', 'password': PW})

    # ═══ refresh / logout / oauth exchange ════════════════════════════════════════════════════
    C('auth.refresh.ok', 'POST', 'POST /api/auth/refresh', '/api/auth/refresh', body={'refresh_token': 'refresh-u1-A'}, save=save_tokens)
    C('auth.refresh.reuse', 'POST', 'POST /api/auth/refresh', '/api/auth/refresh', body={'refresh_token': 'refresh-u1-A'})
    C('auth.refresh.new-token-works', 'POST', 'POST /api/auth/refresh', '/api/auth/refresh', body=lambda x: {'refresh_token': x.st['refresh']})
    C('auth.refresh.expired', 'POST', 'POST /api/auth/refresh', '/api/auth/refresh', body={'refresh_token': 'refresh-u1-expired'})
    C('auth.refresh.suspended', 'POST', 'POST /api/auth/refresh', '/api/auth/refresh', body={'refresh_token': 'refresh-u7'})
    C('auth.refresh.deleted', 'POST', 'POST /api/auth/refresh', '/api/auth/refresh', body={'refresh_token': 'refresh-u8'})
    C('auth.refresh.garbage', 'POST', 'POST /api/auth/refresh', '/api/auth/refresh', body={'refresh_token': 'zzz'})
    C('auth.refresh.missing', 'POST', 'POST /api/auth/refresh', '/api/auth/refresh', body={})
    C('auth.refresh.camelcase-key', 'POST', 'POST /api/auth/refresh', '/api/auth/refresh', body={'refreshToken': 'x'})
    C('auth.logout.ok', 'POST', 'POST /api/auth/logout', '/api/auth/logout', body={'refresh_token': 'refresh-u1-C'})
    C('auth.logout.again', 'POST', 'POST /api/auth/logout', '/api/auth/logout', body={'refresh_token': 'refresh-u1-C'})
    C('auth.logout.then-refresh', 'POST', 'POST /api/auth/refresh', '/api/auth/refresh', body={'refresh_token': 'refresh-u1-C'})
    C('auth.logout.missing', 'POST', 'POST /api/auth/logout', '/api/auth/logout', body={})
    C('auth.logout.no-body', 'POST', 'POST /api/auth/logout', '/api/auth/logout')
    C('auth.oauth-exchange.ok', 'POST', 'POST /api/auth/oauth/exchange', '/api/auth/oauth/exchange', body={'code': 'oauth-code-valid'})
    C('auth.oauth-exchange.reuse', 'POST', 'POST /api/auth/oauth/exchange', '/api/auth/oauth/exchange', body={'code': 'oauth-code-valid'})
    C('auth.oauth-exchange.expired', 'POST', 'POST /api/auth/oauth/exchange', '/api/auth/oauth/exchange', body={'code': 'oauth-code-expired'})
    C('auth.oauth-exchange.suspended', 'POST', 'POST /api/auth/oauth/exchange', '/api/auth/oauth/exchange', body={'code': 'oauth-code-suspended'})
    C('auth.oauth-exchange.missing', 'POST', 'POST /api/auth/oauth/exchange', '/api/auth/oauth/exchange', body={})

    # ═══ forgot / reset password ══════════════════════════════════════════════════════════════
    C('auth.forgot.unknown', 'POST', 'POST /api/auth/forgot-password', '/api/auth/forgot-password', body={'email': 'nobody@example.test'})
    C('auth.forgot.known-no-smtp', 'POST', 'POST /api/auth/forgot-password', '/api/auth/forgot-password', body={'email': 'carol@example.test'})
    C('auth.forgot.oauth-account', 'POST', 'POST /api/auth/forgot-password', '/api/auth/forgot-password', body={'email': 'social@example.test'})
    C('auth.forgot.invalid', 'POST', 'POST /api/auth/forgot-password', '/api/auth/forgot-password', body={'email': 'bad'})
    C('auth.reset.expired', 'POST', 'POST /api/auth/reset-password', '/api/auth/reset-password', body={'token': 'reset-expired', 'password': 'NewPass123'})
    C('auth.reset.used', 'POST', 'POST /api/auth/reset-password', '/api/auth/reset-password', body={'token': 'reset-used', 'password': 'NewPass123'})
    C('auth.reset.short-pw', 'POST', 'POST /api/auth/reset-password', '/api/auth/reset-password', body={'token': 'reset-valid', 'password': 'abc'})
    C('auth.reset.ok', 'POST', 'POST /api/auth/reset-password', '/api/auth/reset-password', body={'token': 'reset-valid', 'password': 'NewPass123'})
    C('auth.reset.reuse', 'POST', 'POST /api/auth/reset-password', '/api/auth/reset-password', body={'token': 'reset-valid', 'password': 'NewPass123'})
    C('auth.reset.login-new-pw', 'POST', 'POST /api/auth/login', '/api/auth/login', body={'email': 'carol@example.test', 'password': 'NewPass123'})

    # ═══ oauth signup completion (HMAC token built by the harness => cross-compat) ═════════════
    def signup_tok(env, **over):
        import base64
        import time
        now = int(time.time())
        p = {'intent': 'oauth_signup', 'provider': 'google', 'providerId': 'g-new-1', 'providerEmail': 'oauthnew@example.test',
             'iat': now, 'exp': now + 600}
        p.update(over)
        obj = env.link_token_sign(p)
        return base64.urlsafe_b64encode(obj.encode()).rstrip(b'=').decode()

    C('auth.oauth-complete.bad-token', 'POST', 'POST /api/auth/oauth/complete', '/api/auth/oauth/complete', body={'token': 'zzz', 'nickname': '닉네임'})
    C('auth.oauth-complete.expired', 'POST', 'POST /api/auth/oauth/complete', '/api/auth/oauth/complete',
      body=lambda x: {'token': signup_tok(x.env, exp=1), 'nickname': '닉네임'})
    C('auth.oauth-complete.ok', 'POST', 'POST /api/auth/oauth/complete', '/api/auth/oauth/complete',
      body=lambda x: {'token': signup_tok(x.env), 'nickname': '구글신규'}, save=save_tokens)
    C('auth.oauth-complete.me', 'GET', 'GET /api/auth/me', '/api/auth/me', auth=lambda x: x.st['access'])
    C('auth.oauth-complete.again', 'POST', 'POST /api/auth/oauth/complete', '/api/auth/oauth/complete',
      body=lambda x: {'token': signup_tok(x.env), 'nickname': '구글신규'})
    C('auth.oauth-complete.bad-nick', 'POST', 'POST /api/auth/oauth/complete', '/api/auth/oauth/complete',
      body=lambda x: {'token': signup_tok(x.env, providerId='g-new-2'), 'nickname': '!!'})

    # ═══ oauth start redirects (302 only; callbacks with ?code are never sent) ═════════════════
    for p in ('google', 'kakao', 'naver'):
        C('auth.oauth-start.' + p, 'GET', 'GET /api/auth/%s' % p, '/api/auth/' + p, note='302 to provider; no outbound call')
    for p in ('kakao', 'naver'):
        C('auth.oauth-callback-denied.' + p, 'GET', 'GET /api/auth/%s/callback' % p, '/api/auth/%s/callback?error=access_denied' % p)
    C('auth.oauth-callback-denied.google', 'GET', 'GET /api/auth/google/callback', '/api/auth/google/callback?error=access_denied')

    # ═══ authenticated: me / settings / nickname / password / email ═══════════════════════════
    for who in ('alice', 'bob', 'social', 'naveronly', 'admin'):
        C('auth.me.' + who, 'GET', 'GET /api/auth/me', '/api/auth/me', auth=who)
    C('auth.me.no-token', 'GET', 'GET /api/auth/me', '/api/auth/me')
    C('auth.me.suspended-token', 'GET', 'GET /api/auth/me', '/api/auth/me', auth='suspended')
    C('auth.me.deleted-token', 'GET', 'GET /api/auth/me', '/api/auth/me', auth='deleted')

    C('auth.settings.empty', 'PATCH', 'PATCH /api/auth/settings', '/api/auth/settings', auth='bob', body={})
    C('auth.settings.wrong-type', 'PATCH', 'PATCH /api/auth/settings', '/api/auth/settings', auth='bob', body={'inAppNotificationsEnabled': 'yes'})
    C('auth.settings.ok', 'PATCH', 'PATCH /api/auth/settings', '/api/auth/settings', auth='frank', body={'inAppNotificationsEnabled': True, 'emailNotificationsEnabled': False})
    C('auth.settings.me-after', 'GET', 'GET /api/auth/me', '/api/auth/me', auth='frank')
    C('auth.nickname.same', 'PATCH', 'PATCH /api/auth/nickname', '/api/auth/nickname', auth='carol', body={'nickname': 'carol'})
    C('auth.nickname.short', 'PATCH', 'PATCH /api/auth/nickname', '/api/auth/nickname', auth='carol', body={'nickname': 'a'})
    C('auth.nickname.bad-chars', 'PATCH', 'PATCH /api/auth/nickname', '/api/auth/nickname', auth='carol', body={'nickname': '-bad-'})
    C('auth.nickname.no-letter', 'PATCH', 'PATCH /api/auth/nickname', '/api/auth/nickname', auth='carol', body={'nickname': '12 34'})
    C('auth.nickname.ok', 'PATCH', 'PATCH /api/auth/nickname', '/api/auth/nickname', auth='carol', body={'nickname': '  캐럴  님 '}, save=save_tokens)
    C('auth.nickname.me-after', 'GET', 'GET /api/auth/me', '/api/auth/me', auth=lambda x: x.st['access'])

    C('auth.password.missing-current', 'PATCH', 'PATCH /api/auth/password', '/api/auth/password', auth='carol', body={'newPassword': 'NewPass456'})
    C('auth.password.wrong-current', 'PATCH', 'PATCH /api/auth/password', '/api/auth/password', auth='carol', body={'currentPassword': 'nope', 'newPassword': 'NewPass456'})
    C('auth.password.short-new', 'PATCH', 'PATCH /api/auth/password', '/api/auth/password', auth='carol', body={'currentPassword': 'NewPass123', 'newPassword': 'x'})
    C('auth.password.ok', 'PATCH', 'PATCH /api/auth/password', '/api/auth/password', auth='carol', body={'currentPassword': 'NewPass123', 'newPassword': 'NewPass456'}, save=save_tokens)
    C('auth.password.oauth-no-token', 'PATCH', 'PATCH /api/auth/password', '/api/auth/password', auth='social', body={'newPassword': 'NewPass456'})
    C('auth.password.oauth-bad-token', 'PATCH', 'PATCH /api/auth/password', '/api/auth/password', auth='social', body={'newPassword': 'NewPass456', 'verifyToken': 'zzz'})
    C('auth.password.oauth-wrong-user-token', 'PATCH', 'PATCH /api/auth/password', '/api/auth/password', auth='social',
      body={'newPassword': 'NewPass456', 'verifyToken': env.token('alice', purpose='password_setup')})
    C('auth.password.oauth-wrong-purpose', 'PATCH', 'PATCH /api/auth/password', '/api/auth/password', auth='social',
      body={'newPassword': 'NewPass456', 'verifyToken': env.token('social', purpose='other')})
    C('auth.password.oauth-ok', 'PATCH', 'PATCH /api/auth/password', '/api/auth/password', auth='social',
      body={'newPassword': 'NewPass456', 'verifyToken': env.token('social', ttl=300, purpose='password_setup')}, save=save_tokens)
    C('auth.password.setup-request.has-password', 'POST', 'POST /api/auth/password/setup-request', '/api/auth/password/setup-request', auth='alice')
    C('auth.password.setup-request.no-email', 'POST', 'POST /api/auth/password/setup-request', '/api/auth/password/setup-request', auth='naveronly')
    C('auth.password.setup-verify.has-password', 'POST', 'POST /api/auth/password/setup-verify', '/api/auth/password/setup-verify', auth='alice', body={'code': '123456'})
    C('auth.password.setup-verify.short', 'POST', 'POST /api/auth/password/setup-verify', '/api/auth/password/setup-verify', auth='naveronly', body={'code': '1'})
    C('auth.password.setup-verify.no-email', 'POST', 'POST /api/auth/password/setup-verify', '/api/auth/password/setup-verify', auth='naveronly', body={'code': '123456'})

    # email change (needs the Redis "passed" marker)
    C('auth.email.update.unverified', 'PATCH', 'PATCH /api/auth/email', '/api/auth/email', auth='frank', body={'email': 'frank2@example.test'})
    C('auth.email.update.taken', 'PATCH', 'PATCH /api/auth/email', '/api/auth/email', auth='frank', body={'email': 'alice@example.test'},
      pre=redis_set('email_verify:passed:alice@example.test', '1'))
    C('auth.email.update.ok', 'PATCH', 'PATCH /api/auth/email', '/api/auth/email', auth='frank', body={'email': 'Frank2@Example.test'},
      pre=redis_set('email_verify:passed:frank2@example.test', '1'), save=save_tokens)
    C('auth.email.update.me-after', 'GET', 'GET /api/auth/me', '/api/auth/me', auth='frank')

    # link token cookie / unlink
    C('auth.link-token.google', 'POST', 'POST /api/auth/oauth/:provider/link-token', '/api/auth/oauth/google/link-token', auth='alice')
    C('auth.link-token.invalid-provider', 'POST', 'POST /api/auth/oauth/:provider/link-token', '/api/auth/oauth/github/link-token', auth='alice')
    C('auth.unlink.last-method', 'DELETE', 'DELETE /api/auth/oauth/:provider', '/api/auth/oauth/naver', auth='naveronly')
    C('auth.unlink.invalid-provider', 'DELETE', 'DELETE /api/auth/oauth/:provider', '/api/auth/oauth/github', auth='alice')
    C('auth.unlink.ok', 'DELETE', 'DELETE /api/auth/oauth/:provider', '/api/auth/oauth/google', auth='alice')
    C('auth.unlink.not-linked', 'DELETE', 'DELETE /api/auth/oauth/:provider', '/api/auth/oauth/kakao', auth='alice')
    C('auth.unlink.me-after', 'GET', 'GET /api/auth/me', '/api/auth/me', auth='alice')
    # account deletion (DELETE with a JSON body)
    C('auth.delete-me.register', 'POST', 'POST /api/auth/register', '/api/auth/register',
      body={'email': 'del1@example.test', 'nickname': '지울사람', 'password': 'Passw0rd!z', 'agreedTerms': True, 'agreedPrivacy': True},
      pre=redis_set('email_verify:passed:del1@example.test', '1'),
      save=lambda x, r: x.st.__setitem__('del_access', json.loads(r['text']).get('access_token')))
    C('auth.delete-me.no-password', 'DELETE', 'DELETE /api/auth/me', '/api/auth/me', auth=lambda x: x.st['del_access'], body={})
    C('auth.delete-me.wrong-password', 'DELETE', 'DELETE /api/auth/me', '/api/auth/me', auth=lambda x: x.st['del_access'], body={'password': 'nope'})
    C('auth.delete-me.unknown-field', 'DELETE', 'DELETE /api/auth/me', '/api/auth/me', auth=lambda x: x.st['del_access'], body={'password': 'x', 'reason': 'y'})
    C('auth.delete-me.no-body', 'DELETE', 'DELETE /api/auth/me', '/api/auth/me', auth=lambda x: x.st['del_access'])
    C('auth.delete-me.ok', 'DELETE', 'DELETE /api/auth/me', '/api/auth/me', auth=lambda x: x.st['del_access'], body={'password': 'Passw0rd!z'})
    C('auth.delete-me.token-after', 'GET', 'GET /api/auth/me', '/api/auth/me', auth=lambda x: x.st['del_access'])
    C('auth.delete-me.login-after', 'POST', 'POST /api/auth/login', '/api/auth/login', body={'email': 'del1@example.test', 'password': 'Passw0rd!z'})
    C('auth.delete-me.oauth-no-verify', 'DELETE', 'DELETE /api/auth/me', '/api/auth/me', auth='naveronly', body={})
    C('auth.delete-me.oauth-bad-verify', 'DELETE', 'DELETE /api/auth/me', '/api/auth/me', auth='naveronly', body={'verifyToken': 'zzz'})
    C('auth.delete-me.oauth-ok', 'DELETE', 'DELETE /api/auth/me', '/api/auth/me', auth='naveronly',
      body={'verifyToken': env.token('naveronly', ttl=300, purpose='password_setup')})
    C('auth.logout-all', 'POST', 'POST /api/auth/logout-all', '/api/auth/logout-all', auth='bob')
    C('auth.logout-all.then-refresh', 'POST', 'POST /api/auth/refresh', '/api/auth/refresh', body={'refresh_token': 'refresh-u2-A'})

    # ═══ category ═════════════════════════════════════════════════════════════════════════════
    C('category.list', 'GET', 'GET /api/category/list', '/api/category/list', auth='alice')
    C('category.list.empty', 'GET', 'GET /api/category/list', '/api/category/list', auth='carol')
    C('category.list.no-token', 'GET', 'GET /api/category/list', '/api/category/list')
    C('category.create.ok', 'POST', 'POST /api/category', '/api/category', auth='alice', body={'name': '  새 카테고리  ', 'color': ' #123456 '})
    C('category.create.default-color', 'POST', 'POST /api/category', '/api/category', auth='alice', body={'name': '기본색'})
    C('category.create.dup', 'POST', 'POST /api/category', '/api/category', auth='alice', body={'name': '데이트'})
    C('category.create.missing-name', 'POST', 'POST /api/category', '/api/category', auth='alice', body={})
    C('category.create.too-long', 'POST', 'POST /api/category', '/api/category', auth='alice', body={'name': 'x' * 31})
    C('category.create.unknown-field', 'POST', 'POST /api/category', '/api/category', auth='alice', body={'name': 'zz', 'icon': 'x'})
    C('category.create.wrong-type', 'POST', 'POST /api/category', '/api/category', auth='alice', body={'name': 5, 'color': 7})
    C('category.update.ok', 'PATCH', 'PATCH /api/category/:id', '/api/category/' + C2, auth='alice', body={'color': '#abcdef'})
    C('category.update.rename-dup', 'PATCH', 'PATCH /api/category/:id', '/api/category/' + C2, auth='alice', body={'name': '데이트'})
    C('category.update.empty', 'PATCH', 'PATCH /api/category/:id', '/api/category/' + C2, auth='alice', body={})
    C('category.update.other-user', 'PATCH', 'PATCH /api/category/:id', '/api/category/' + C3, auth='alice', body={'name': 'zz'})
    C('category.update.not-found', 'PATCH', 'PATCH /api/category/:id', '/api/category/' + GHOST, auth='alice', body={'name': 'zz'})
    C('category.delete.other-user', 'DELETE', 'DELETE /api/category/:id', '/api/category/' + C3, auth='alice')
    C('category.delete.ok', 'DELETE', 'DELETE /api/category/:id', '/api/category/' + C2, auth='alice')
    C('category.delete.again', 'DELETE', 'DELETE /api/category/:id', '/api/category/' + C2, auth='alice')
    C('category.list.after', 'GET', 'GET /api/category/list', '/api/category/list', auth='alice')

    # ═══ plan: reads ══════════════════════════════════════════════════════════════════════════
    C('plan.list.alice', 'GET', 'GET /api/plan/list', '/api/plan/list', auth='alice')
    C('plan.list.bob', 'GET', 'GET /api/plan/list', '/api/plan/list', auth='bob')
    C('plan.list.carol-empty', 'GET', 'GET /api/plan/list', '/api/plan/list', auth='carol')
    C('plan.list.personal', 'GET', 'GET /api/plan/list', '/api/plan/list?scope=personal', auth='alice')
    C('plan.list.shared', 'GET', 'GET /api/plan/list', '/api/plan/list?scope=shared', auth='alice')
    C('plan.list.category', 'GET', 'GET /api/plan/list', '/api/plan/list?categoryId=' + C1, auth='alice')
    C('plan.list.category+shared', 'GET', 'GET /api/plan/list', '/api/plan/list?scope=shared&categoryId=' + C1, auth='alice')
    C('plan.list.bad-scope', 'GET', 'GET /api/plan/list', '/api/plan/list?scope=bogus', auth='alice')
    C('plan.list.empty-category', 'GET', 'GET /api/plan/list', '/api/plan/list?categoryId=', auth='alice')
    C('plan.list.no-token', 'GET', 'GET /api/plan/list', '/api/plan/list')
    C('plan.get.personal', 'GET', 'GET /api/plan/:id', '/api/plan/' + P101, auth='alice')
    C('plan.get.shared-member', 'GET', 'GET /api/plan/:id', '/api/plan/' + P102, auth='alice')
    C('plan.get.shared-bob', 'GET', 'GET /api/plan/:id', '/api/plan/' + P105, auth='bob')
    C('plan.get.null-summary', 'GET', 'GET /api/plan/:id', '/api/plan/' + P104, auth='alice')
    C('plan.get.others', 'GET', 'GET /api/plan/:id', '/api/plan/' + P103, auth='alice')
    C('plan.get.not-found', 'GET', 'GET /api/plan/:id', '/api/plan/' + GHOST, auth='alice')
    C('plan.get.not-a-uuid', 'GET', 'GET /api/plan/:id', '/api/plan/abc', auth='alice')
    C('plan.get.no-token', 'GET', 'GET /api/plan/:id', '/api/plan/' + P101)
    C('plan.memos.list-shared', 'GET', 'GET /api/plan/:id/memos', '/api/plan/%s/memos' % P102, auth='alice')
    C('plan.memos.list-personal', 'GET', 'GET /api/plan/:id/memos', '/api/plan/%s/memos' % P101, auth='alice')
    C('plan.memos.list-others', 'GET', 'GET /api/plan/:id/memos', '/api/plan/%s/memos' % P103, auth='alice')

    # ═══ plan: validation-only generate/preview/save (no AI pipeline reached) ═════════════════
    C('plan.generate.short', 'POST', 'POST /api/plan/generate', '/api/plan/generate', auth='alice', body={'rawInput': 'ab', 'mode': 'date'})
    C('plan.generate.long', 'POST', 'POST /api/plan/generate', '/api/plan/generate', auth='alice', body={'rawInput': 'x' * 501, 'mode': 'date'})
    C('plan.generate.bad-mode', 'POST', 'POST /api/plan/generate', '/api/plan/generate', auth='alice', body={'rawInput': '연남동 피자 먹고 싶어', 'mode': 'x'})
    C('plan.generate.missing', 'POST', 'POST /api/plan/generate', '/api/plan/generate', auth='alice', body={})
    C('plan.generate.unknown-field', 'POST', 'POST /api/plan/generate', '/api/plan/generate', auth='alice', body={'rawInput': 'a', 'mode': 'date', 'foo': 1})
    C('plan.preview.short', 'POST', 'POST /api/plan/preview', '/api/plan/preview', auth='alice', body={'rawInput': 'ab', 'mode': 'date'})
    C('plan.preview.bad-mode', 'POST', 'POST /api/plan/preview', '/api/plan/preview', auth='alice', body={'rawInput': '연남동', 'mode': 'x'})
    C('plan.save.unknown-draft', 'POST', 'POST /api/plan/save', '/api/plan/save', auth='alice', body={'draftId': 'nope', 'scope': 'personal'})
    C('plan.save.bad-scope', 'POST', 'POST /api/plan/save', '/api/plan/save', auth='alice', body={'draftId': 'nope', 'scope': 'x'})
    C('plan.save.missing', 'POST', 'POST /api/plan/save', '/api/plan/save', auth='alice', body={})

    # ═══ plan: writes (optimistic lock via updatedAt) ═════════════════════════════════════════
    STALE = '2020-01-01T00:00:00.000Z'
    C('plan.update.missing-updatedAt', 'PATCH', 'PATCH /api/plan/:id', '/api/plan/' + P101, auth='alice', body={'summary': 'x'})
    C('plan.update.unknown-field', 'PATCH', 'PATCH /api/plan/:id', '/api/plan/' + P101, auth='alice', body={'updatedAt': STALE, 'rawInput': 'x'})
    C('plan.update.stale-409', 'PATCH', 'PATCH /api/plan/:id', '/api/plan/' + P101, auth='alice', body={'updatedAt': STALE, 'summary': 'x'})
    C('plan.update.garbage-updatedAt', 'PATCH', 'PATCH /api/plan/:id', '/api/plan/' + P101, auth='alice', body={'updatedAt': 'garbage', 'summary': 'x'})
    C('plan.update.summary', 'PATCH', 'PATCH /api/plan/:id', '/api/plan/' + P101, auth='alice', body=lambda x: {'updatedAt': x.upd(P101), 'summary': '새 요약'})
    C('plan.update.category-set', 'PATCH', 'PATCH /api/plan/:id', '/api/plan/' + P101, auth='alice', body=lambda x: {'updatedAt': x.upd(P101), 'categoryId': C1})
    C('plan.update.category-null', 'PATCH', 'PATCH /api/plan/:id', '/api/plan/' + P101, auth='alice', body=lambda x: {'updatedAt': x.upd(P101), 'categoryId': None, 'summary': None})
    C('plan.update.category-others', 'PATCH', 'PATCH /api/plan/:id', '/api/plan/' + P101, auth='alice', body=lambda x: {'updatedAt': x.upd(P101), 'categoryId': C3})
    C('plan.update.not-mine', 'PATCH', 'PATCH /api/plan/:id', '/api/plan/' + P103, auth='alice', body={'updatedAt': STALE, 'summary': 'x'})
    C('plan.update.shared-by-member', 'PATCH', 'PATCH /api/plan/:id', '/api/plan/' + P105, auth='alice', body=lambda x: {'updatedAt': x.upd(P105, 'alice'), 'summary': '공유 수정'})

    C('plan.item.add.invalid', 'POST', 'POST /api/plan/:id/items', '/api/plan/%s/items' % P104, auth='alice', body={'updatedAt': STALE, 'name': 5, 'lat': 'x'})
    C('plan.item.add.stale', 'POST', 'POST /api/plan/:id/items', '/api/plan/%s/items' % P104, auth='alice',
      body={'updatedAt': STALE, 'name': '새 장소', 'type': 'cafe', 'time': '18:00', 'address': '서울', 'lat': 37.5, 'lng': 127})
    new_item = lambda x, **o: dict({'updatedAt': x.upd(P104), 'name': '새 장소', 'type': 'cafe', 'time': '18:00', 'address': '서울 어딘가', 'lat': 37.5, 'lng': 127, 'link': 'https://e.test', 'source': 'naver', 'distanceFromPrev': 120.5}, **o)
    C('plan.item.add.ok', 'POST', 'POST /api/plan/:id/items', '/api/plan/%s/items' % P104, auth='alice', body=new_item)
    C('plan.item.add.neg-distance', 'POST', 'POST /api/plan/:id/items', '/api/plan/%s/items' % P104, auth='alice', body=lambda x: new_item(x, distanceFromPrev=-1))
    C('plan.item.add.minimal', 'POST', 'POST /api/plan/:id/items', '/api/plan/%s/items' % P104, auth='alice',
      body=lambda x: {'updatedAt': x.upd(P104), 'name': 'm', 'type': 't', 'time': '1', 'address': '', 'lat': 0, 'lng': 0})
    C('plan.item.add.too-long-name', 'POST', 'POST /api/plan/:id/items', '/api/plan/%s/items' % P104, auth='alice', body=lambda x: new_item(x, name='x' * 121))
    C('plan.item.add.shared', 'POST', 'POST /api/plan/:id/items', '/api/plan/%s/items' % P102, auth='alice',
      body=lambda x: dict(new_item(x), updatedAt=x.upd(P102)))
    C('plan.item.add.not-found', 'POST', 'POST /api/plan/:id/items', '/api/plan/%s/items' % GHOST, auth='alice', body=new_item)
    C('plan.item.update.ok', 'PATCH', 'PATCH /api/plan/:id/items/:itemId', '/api/plan/%s/items/%s' % (P101, I1011), auth='alice',
      body=lambda x: {'updatedAt': x.upd(P101), 'name': '수정된 피자집', 'lat': 37.6})
    C('plan.item.update.null-fields', 'PATCH', 'PATCH /api/plan/:id/items/:itemId', '/api/plan/%s/items/%s' % (P101, I1011), auth='alice',
      body=lambda x: {'updatedAt': x.upd(P101), 'link': None, 'source': None, 'distanceFromPrev': None})
    C('plan.item.update.distance', 'PATCH', 'PATCH /api/plan/:id/items/:itemId', '/api/plan/%s/items/%s' % (P101, I1012), auth='alice',
      body=lambda x: {'updatedAt': x.upd(P101), 'distanceFromPrev': 0})
    C('plan.item.update.stale', 'PATCH', 'PATCH /api/plan/:id/items/:itemId', '/api/plan/%s/items/%s' % (P101, I1011), auth='alice', body={'updatedAt': STALE, 'name': 'x'})
    C('plan.item.update.no-item', 'PATCH', 'PATCH /api/plan/:id/items/:itemId', '/api/plan/%s/items/%s' % (P101, GHOST), auth='alice',
      body=lambda x: {'updatedAt': x.upd(P101), 'name': 'x'})
    C('plan.item.update.too-long', 'PATCH', 'PATCH /api/plan/:id/items/:itemId', '/api/plan/%s/items/%s' % (P101, I1011), auth='alice',
      body=lambda x: {'updatedAt': x.upd(P101), 'type': 'x' * 41})
    C('plan.item.delete.no-body', 'DELETE', 'DELETE /api/plan/:id/items/:itemId', '/api/plan/%s/items/%s' % (P101, I1012), auth='alice')
    C('plan.item.delete.stale', 'DELETE', 'DELETE /api/plan/:id/items/:itemId', '/api/plan/%s/items/%s' % (P101, I1012), auth='alice', body={'updatedAt': STALE})
    C('plan.item.delete.ok-renumber', 'DELETE', 'DELETE /api/plan/:id/items/:itemId', '/api/plan/%s/items/%s' % (P101, I1011), auth='alice',
      body=lambda x: {'updatedAt': x.upd(P101)})
    C('plan.item.delete.no-item', 'DELETE', 'DELETE /api/plan/:id/items/:itemId', '/api/plan/%s/items/%s' % (P101, I1011), auth='alice',
      body=lambda x: {'updatedAt': x.upd(P101)})
    C('plan.item.delete.unknown-field', 'DELETE', 'DELETE /api/plan/:id/items/:itemId', '/api/plan/%s/items/%s' % (P101, I1012), auth='alice',
      body=lambda x: {'updatedAt': x.upd(P101), 'force': True})

    C('plan.memo.create.personal', 'POST', 'POST /api/plan/:id/memos', '/api/plan/%s/memos' % P101, auth='alice', body={'content': 'hi'})
    C('plan.memo.create.empty', 'POST', 'POST /api/plan/:id/memos', '/api/plan/%s/memos' % P102, auth='alice', body={'content': ''})
    C('plan.memo.create.too-long', 'POST', 'POST /api/plan/:id/memos', '/api/plan/%s/memos' % P102, auth='alice', body={'content': 'x' * 501})
    C('plan.memo.create.ok', 'POST', 'POST /api/plan/:id/memos', '/api/plan/%s/memos' % P102, auth='alice', body={'content': '  공백 포함 메모  '},
      save=lambda x, r: x.st.__setitem__('memo', json.loads(r['text']).get('id') if r['status'] == 201 else None))
    C('plan.memo.create.by-bob', 'POST', 'POST /api/plan/:id/memos', '/api/plan/%s/memos' % P102, auth='bob', body={'content': 'bob says hi'})
    C('plan.memo.list.after', 'GET', 'GET /api/plan/:id/memos', '/api/plan/%s/memos' % P102, auth='alice')
    C('plan.memo.delete.others', 'DELETE', 'DELETE /api/plan/:id/memos/:memoId', '/api/plan/%s/memos/%s' % (P102, M2012), auth='alice')
    C('plan.memo.delete.own', 'DELETE', 'DELETE /api/plan/:id/memos/:memoId', '/api/plan/%s/memos/%s' % (P102, M2011), auth='alice')
    C('plan.memo.delete.personal-plan', 'DELETE', 'DELETE /api/plan/:id/memos/:memoId', '/api/plan/%s/memos/%s' % (P101, M2011), auth='alice')
    C('plan.memo.delete.created', 'DELETE', 'DELETE /api/plan/:id/memos/:memoId', lambda x: '/api/plan/%s/memos/%s' % (P102, x.st['memo']), auth='alice')

    C('plan.share.no-membership', 'POST', 'POST /api/plan/:id/share', '/api/plan/%s/share' % P104, auth='alice', body={'updatedAt': STALE},
      note='alice is in W1 so this is a stale-409')
    C('plan.share.stale', 'POST', 'POST /api/plan/:id/share', '/api/plan/%s/share' % P104, auth='alice', body={'updatedAt': STALE})
    C('plan.share.already-shared', 'POST', 'POST /api/plan/:id/share', '/api/plan/%s/share' % P102, auth='alice', body={'updatedAt': STALE})
    C('plan.share.not-mine', 'POST', 'POST /api/plan/:id/share', '/api/plan/%s/share' % P103, auth='alice', body={'updatedAt': STALE})
    C('plan.share.ok', 'POST', 'POST /api/plan/:id/share', '/api/plan/%s/share' % P104, auth='alice', body=lambda x: {'updatedAt': x.upd(P104)})
    C('plan.share.missing-updatedAt', 'POST', 'POST /api/plan/:id/share', '/api/plan/%s/share' % P101, auth='alice', body={})
    C('plan.list.after-writes', 'GET', 'GET /api/plan/list', '/api/plan/list', auth='alice')
    C('plan.list.bob-after', 'GET', 'GET /api/plan/list', '/api/plan/list', auth='bob')

    C('plan.delete.others', 'DELETE', 'DELETE /api/plan/:id', '/api/plan/' + P103, auth='alice')
    C('plan.delete.ok', 'DELETE', 'DELETE /api/plan/:id', '/api/plan/' + P101, auth='alice')
    C('plan.delete.again', 'DELETE', 'DELETE /api/plan/:id', '/api/plan/' + P101, auth='alice')
    C('plan.delete.shared', 'DELETE', 'DELETE /api/plan/:id', '/api/plan/' + P104, auth='alice')
    C('plan.delete.with-body', 'DELETE', 'DELETE /api/plan/:id', '/api/plan/' + P105, auth='bob', body={'x': 1})

    # ═══ notification ═════════════════════════════════════════════════════════════════════════
    C('notification.unread.alice', 'GET', 'GET /api/notification/unread', '/api/notification/unread', auth='alice')
    C('notification.unread.bob', 'GET', 'GET /api/notification/unread', '/api/notification/unread', auth='bob')
    C('notification.unread.no-token', 'GET', 'GET /api/notification/unread', '/api/notification/unread')
    C('notification.read.ok', 'PATCH', 'PATCH /api/notification/:id/read', '/api/notification/%s/read' % N3001, auth='alice')
    C('notification.read.again', 'PATCH', 'PATCH /api/notification/:id/read', '/api/notification/%s/read' % N3001, auth='alice')
    C('notification.read.others', 'PATCH', 'PATCH /api/notification/:id/read', '/api/notification/%s/read' % N3001, auth='bob')
    C('notification.read.not-found', 'PATCH', 'PATCH /api/notification/:id/read', '/api/notification/' + GHOST, auth='alice')
    C('notification.read-all', 'PATCH', 'PATCH /api/notification/read-all', '/api/notification/read-all', auth='alice')
    C('notification.unread.after', 'GET', 'GET /api/notification/unread', '/api/notification/unread', auth='alice')

    # ═══ subscription / payment ═══════════════════════════════════════════════════════════════
    for who in ('alice', 'grace', 'expired', 'carol', 'social', 'frank', 'bob'):
        C('subscription.status.' + who, 'GET', 'GET /api/subscription/status', '/api/subscription/status', auth=who)
    C('subscription.status.no-token', 'GET', 'GET /api/subscription/status', '/api/subscription/status')
    C('subscription.cancel.alice', 'DELETE', 'DELETE /api/subscription/cancel', '/api/subscription/cancel', auth='alice')
    C('subscription.status.alice-after-cancel', 'GET', 'GET /api/subscription/status', '/api/subscription/status', auth='alice')
    C('subscription.resubscribe.alice', 'POST', 'POST /api/subscription/resubscribe', '/api/subscription/resubscribe', auth='alice')
    C('subscription.resubscribe.noop', 'POST', 'POST /api/subscription/resubscribe', '/api/subscription/resubscribe', auth='alice')
    C('subscription.cancel.inactive', 'DELETE', 'DELETE /api/subscription/cancel', '/api/subscription/cancel', auth='expired')
    C('subscription.status.alice-final', 'GET', 'GET /api/subscription/status', '/api/subscription/status', auth='alice')
    C('payment.prepare.no-token', 'POST', 'POST /api/payment/prepare', '/api/payment/prepare')
    C('payment.prepare.ok', 'POST', 'POST /api/payment/prepare', '/api/payment/prepare', auth='carol',
      save=lambda x, r: x.st.update(order=json.loads(r['text']).get('orderId'), amount=json.loads(r['text']).get('payment', {}).get('amount')))
    C('payment.confirm.validation', 'POST', 'POST /api/payment/confirm', '/api/payment/confirm', auth='carol', body={'paymentKey': 1, 'orderId': 'x', 'amount': 0})
    C('payment.confirm.unknown-order', 'POST', 'POST /api/payment/confirm', '/api/payment/confirm', auth='carol', body={'paymentKey': 'pk', 'orderId': 'nope', 'amount': 9900})
    C('payment.confirm.wrong-amount', 'POST', 'POST /api/payment/confirm', '/api/payment/confirm', auth='carol',
      body=lambda x: {'paymentKey': 'pk_test_1', 'orderId': x.st['order'], 'amount': 1})
    C('payment.confirm.other-user', 'POST', 'POST /api/payment/confirm', '/api/payment/confirm', auth='bob',
      body=lambda x: {'paymentKey': 'pk_test_1', 'orderId': x.st['order'], 'amount': x.st['amount']})
    C('payment.confirm.ok-no-toss-key', 'POST', 'POST /api/payment/confirm', '/api/payment/confirm', auth='carol',
      body=lambda x: {'paymentKey': 'pk_test_1', 'orderId': x.st['order'], 'amount': x.st['amount']},
      note='TOSS_SECRET_KEY empty + non-production => NestJS fakes DONE without any HTTP call')
    C('payment.confirm.idempotent', 'POST', 'POST /api/payment/confirm', '/api/payment/confirm', auth='carol',
      body=lambda x: {'paymentKey': 'pk_test_1', 'orderId': x.st['order'], 'amount': x.st['amount']})
    C('payment.webhook.empty', 'POST', 'POST /api/payment/webhook', '/api/payment/webhook', body={})
    C('payment.webhook.cancel', 'POST', 'POST /api/payment/webhook', '/api/payment/webhook', body={'orderId': 'order-ready-u1', 'status': 'CANCELED'})
    C('payment.webhook.nested-fail', 'POST', 'POST /api/payment/webhook', '/api/payment/webhook', body={'data': {'orderId': 'order-ready-u1'}, 'eventType': 'PAYMENT_FAILED'})
    C('payment.webhook.unknown-order', 'POST', 'POST /api/payment/webhook', '/api/payment/webhook', body={'orderId': 'nope'})
    C('subscription.status.carol-after-confirm', 'GET', 'GET /api/subscription/status', '/api/subscription/status', auth='carol')

    # ═══ workspace ════════════════════════════════════════════════════════════════════════════
    for who in ('alice', 'bob', 'grace', 'carol'):
        C('workspace.mine.' + who, 'GET', 'GET /api/workspace/mine', '/api/workspace/mine', auth=who)
    C('workspace.mine.no-token', 'GET', 'GET /api/workspace/mine', '/api/workspace/mine')
    C('workspace.create.no-sub', 'POST', 'POST /api/workspace', '/api/workspace', auth='expired', body={'name': 'x'})
    C('workspace.create.already-member', 'POST', 'POST /api/workspace', '/api/workspace', auth='alice', body={})
    C('workspace.create.too-long', 'POST', 'POST /api/workspace', '/api/workspace', auth='frank', body={'name': 'x' * 41})
    C('workspace.create.unknown-field', 'POST', 'POST /api/workspace', '/api/workspace', auth='frank', body={'title': 'x'})
    C('workspace.create.ok', 'POST', 'POST /api/workspace', '/api/workspace', auth='frank', body={'name': '  프랭크 플랜 '},
      save=lambda x, r: x.st.__setitem__('ws', json.loads(r['text']).get('workspace', {}).get('id') if r['status'] == 201 else None))
    C('workspace.mine.frank-after', 'GET', 'GET /api/workspace/mine', '/api/workspace/mine', auth='frank')
    C('workspace.invite.invalid-email', 'POST', 'POST /api/workspace/:id/invite', lambda x: '/api/workspace/%s/invite' % x.st['ws'], auth='frank', body={'email': 'x'})
    C('workspace.invite.self', 'POST', 'POST /api/workspace/:id/invite', lambda x: '/api/workspace/%s/invite' % x.st['ws'], auth='frank', body={'email': 'frank2@example.test'})
    C('workspace.invite.new-user', 'POST', 'POST /api/workspace/:id/invite', lambda x: '/api/workspace/%s/invite' % x.st['ws'], auth='frank', body={'email': ' Newbie@Example.test '})
    C('workspace.invite.existing-user', 'POST', 'POST /api/workspace/:id/invite', lambda x: '/api/workspace/%s/invite' % x.st['ws'], auth='frank', body={'email': 'carol@example.test'})
    C('workspace.invite.not-member', 'POST', 'POST /api/workspace/:id/invite', lambda x: '/api/workspace/%s/invite' % x.st['ws'], auth='grace', body={'email': 'zed@example.test'})
    C('workspace.invite.ws-not-found', 'POST', 'POST /api/workspace/:id/invite', '/api/workspace/%s/invite' % GHOST, auth='frank', body={'email': 'zed@example.test'})
    C('workspace.invite.full', 'POST', 'POST /api/workspace/:id/invite', '/api/workspace/%s/invite' % W1, auth='alice', body={'email': 'zed@example.test'})
    C('workspace.invite.non-owner', 'POST', 'POST /api/workspace/:id/invite', '/api/workspace/%s/invite' % W1, auth='bob', body={'email': 'zed@example.test'})
    C('workspace.mine.frank-with-invites', 'GET', 'GET /api/workspace/mine', '/api/workspace/mine', auth='frank')
    C('workspace.join.full', 'POST', 'POST /api/workspace/join/:token', '/api/workspace/join/invite-token-w1-valid', auth='carol')
    C('workspace.join.expired', 'POST', 'POST /api/workspace/join/:token', '/api/workspace/join/invite-token-w1-expired', auth='carol')
    C('workspace.join.accepted', 'POST', 'POST /api/workspace/join/:token', '/api/workspace/join/invite-token-w1-accepted', auth='bob')
    C('workspace.join.not-found', 'POST', 'POST /api/workspace/join/:token', '/api/workspace/join/nope', auth='carol')
    C('workspace.join.wrong-email', 'POST', 'POST /api/workspace/join/:token', '/api/workspace/join/invite-token-w2-valid', auth='bob')
    C('workspace.join.ok', 'POST', 'POST /api/workspace/join/:token', '/api/workspace/join/invite-token-w2-valid', auth='carol')
    C('workspace.join.again', 'POST', 'POST /api/workspace/join/:token', '/api/workspace/join/invite-token-w2-valid', auth='carol')
    C('workspace.mine.carol-after', 'GET', 'GET /api/workspace/mine', '/api/workspace/mine', auth='carol')
    C('workspace.dissolve.non-owner', 'DELETE', 'DELETE /api/workspace/:id', '/api/workspace/' + W2, auth='carol')
    C('workspace.dissolve.not-member', 'DELETE', 'DELETE /api/workspace/:id', '/api/workspace/' + W2, auth='bob')
    C('workspace.dissolve.ok', 'DELETE', 'DELETE /api/workspace/:id', '/api/workspace/' + W1, auth='alice')
    C('workspace.dissolve.again', 'DELETE', 'DELETE /api/workspace/:id', '/api/workspace/' + W1, auth='alice')
    C('workspace.dissolve.plans-alice', 'GET', 'GET /api/plan/list', '/api/plan/list', auth='alice')
    C('workspace.dissolve.plans-bob', 'GET', 'GET /api/plan/list', '/api/plan/list', auth='bob')
    C('workspace.dissolve.notif-bob', 'GET', 'GET /api/notification/unread', '/api/notification/unread', auth='bob')

    # ═══ budget ═══════════════════════════════════════════════════════════════════════════════
    C('budget.usage.alice', 'GET', 'GET /api/budget/usage', '/api/budget/usage', auth='alice')
    C('budget.usage.bob', 'GET', 'GET /api/budget/usage', '/api/budget/usage', auth='bob')
    C('budget.usage.no-token', 'GET', 'GET /api/budget/usage', '/api/budget/usage')

    # ═══ admin ════════════════════════════════════════════════════════════════════════════════
    for p in ('summary', 'users', 'billing', 'plans', 'plans/list', 'plans/workspaces', 'ops/logs', 'ops/cost', 'ops/sentry', 'ops/api-usage', 'ops/ga4'):
        C('admin.' + p.replace('/', '-') + '.admin', 'GET', 'GET /api/admin/' + p, '/api/admin/' + p, auth='admin')
    C('admin.summary.viewer', 'GET', 'GET /api/admin/summary', '/api/admin/summary', auth='viewer')
    C('admin.summary.user-role', 'GET', 'GET /api/admin/summary', '/api/admin/summary', auth='alice')
    C('admin.summary.no-token', 'GET', 'GET /api/admin/summary', '/api/admin/summary')
    C('admin.users.search', 'GET', 'GET /api/admin/users', '/api/admin/users?search=ali', auth='admin')
    C('admin.users.provider-google', 'GET', 'GET /api/admin/users', '/api/admin/users?provider=google', auth='admin')
    C('admin.users.provider-local', 'GET', 'GET /api/admin/users', '/api/admin/users?provider=local', auth='admin')
    C('admin.users.provider-bogus', 'GET', 'GET /api/admin/users', '/api/admin/users?provider=x', auth='admin')
    C('admin.users.email-verified-true', 'GET', 'GET /api/admin/users', '/api/admin/users?emailVerified=true', auth='admin')
    C('admin.users.email-verified-false', 'GET', 'GET /api/admin/users', '/api/admin/users?emailVerified=false', auth='admin')
    C('admin.users.email-verified-junk', 'GET', 'GET /api/admin/users', '/api/admin/users?emailVerified=junk', auth='admin')
    C('admin.users.sub-active', 'GET', 'GET /api/admin/users', '/api/admin/users?subscriptionStatus=active', auth='admin')
    C('admin.users.paging', 'GET', 'GET /api/admin/users', '/api/admin/users?page=2&limit=5', auth='admin')
    C('admin.users.bad-paging', 'GET', 'GET /api/admin/users', '/api/admin/users?page=-1&limit=abc', auth='admin')
    C('admin.users.big-limit', 'GET', 'GET /api/admin/users', '/api/admin/users?limit=1000', auth='admin')
    C('admin.users.get', 'GET', 'GET /api/admin/users/:id', '/api/admin/users/' + uid('alice'), auth='admin')
    C('admin.users.get-social', 'GET', 'GET /api/admin/users/:id', '/api/admin/users/' + uid('social'), auth='admin')
    C('admin.users.get-grace', 'GET', 'GET /api/admin/users/:id', '/api/admin/users/' + uid('grace'), auth='admin')
    C('admin.users.get-not-found', 'GET', 'GET /api/admin/users/:id', '/api/admin/users/' + GHOST, auth='admin')
    C('admin.plans-list.paged', 'GET', 'GET /api/admin/plans/list', '/api/admin/plans/list?page=2&limit=1', auth='admin')
    C('admin.plans-list.clamped', 'GET', 'GET /api/admin/plans/list', '/api/admin/plans/list?page=0&limit=500', auth='admin')
    C('admin.workspaces.paged', 'GET', 'GET /api/admin/plans/workspaces', '/api/admin/plans/workspaces?page=1&limit=1', auth='admin')
    C('admin.ops-logs.frontend', 'GET', 'GET /api/admin/ops/logs', '/api/admin/ops/logs?container=frontend&search=err', auth='admin')
    C('admin.ops-cost.refresh', 'GET', 'GET /api/admin/ops/cost', '/api/admin/ops/cost?refresh=1', auth='admin')
    C('admin.role.invalid', 'PATCH', 'PATCH /api/admin/users/:id/role', '/api/admin/users/%s/role' % uid('bob'), auth='admin', body={'role': 'SUPER'})
    C('admin.role.self', 'PATCH', 'PATCH /api/admin/users/:id/role', '/api/admin/users/%s/role' % uid('admin'), auth='admin', body={'role': 'USER'})
    C('admin.role.viewer', 'PATCH', 'PATCH /api/admin/users/:id/role', '/api/admin/users/%s/role' % uid('bob'), auth='viewer', body={'role': 'ADMIN'})
    C('admin.role.not-admin', 'PATCH', 'PATCH /api/admin/users/:id/role', '/api/admin/users/%s/role' % uid('bob'), auth='alice', body={'role': 'ADMIN'})
    C('admin.role.not-found', 'PATCH', 'PATCH /api/admin/users/:id/role', '/api/admin/users/%s/role' % GHOST, auth='admin', body={'role': 'ADMIN'})
    C('admin.role.promote', 'PATCH', 'PATCH /api/admin/users/:id/role', '/api/admin/users/%s/role' % uid('bob'), auth='admin', body={'role': 'ADMIN'})
    C('admin.role.demote', 'PATCH', 'PATCH /api/admin/users/:id/role', '/api/admin/users/%s/role' % uid('bob'), auth='admin', body={'role': 'USER'})
    C('admin.suspend.invalid', 'PATCH', 'PATCH /api/admin/users/:id/suspend', '/api/admin/users/%s/suspend' % uid('bob'), auth='admin', body={'suspended': 'yes'})
    C('admin.suspend.self', 'PATCH', 'PATCH /api/admin/users/:id/suspend', '/api/admin/users/%s/suspend' % uid('admin'), auth='admin', body={'suspended': True})
    C('admin.suspend.viewer', 'PATCH', 'PATCH /api/admin/users/:id/suspend', '/api/admin/users/%s/suspend' % uid('bob'), auth='viewer', body={'suspended': True})
    C('admin.suspend.not-found', 'PATCH', 'PATCH /api/admin/users/:id/suspend', '/api/admin/users/%s/suspend' % GHOST, auth='admin', body={'suspended': True})
    C('admin.suspend.ok', 'PATCH', 'PATCH /api/admin/users/:id/suspend', '/api/admin/users/%s/suspend' % uid('bob'), auth='admin', body={'suspended': True})
    C('admin.suspend.bob-token-now-401', 'GET', 'GET /api/auth/me', '/api/auth/me', auth='bob')
    C('admin.suspend.unsuspend', 'PATCH', 'PATCH /api/admin/users/:id/suspend', '/api/admin/users/%s/suspend' % uid('bob'), auth='admin', body={'suspended': False})
    C('admin.suspend.other-admin', 'PATCH', 'PATCH /api/admin/users/:id/suspend', '/api/admin/users/%s/suspend' % uid('viewer'), auth='admin', body={'suspended': True})
    C('admin.users.after-mutations', 'GET', 'GET /api/admin/users', '/api/admin/users', auth='admin')
    C('admin.api-usage.after', 'GET', 'GET /api/admin/ops/api-usage', '/api/admin/ops/api-usage', auth='admin')

    # ═══ auth edge cases on a cheap protected route ═══════════════════════════════════════════
    for a in ('expired', 'badsig', 'wrongsecret', 'none_alg', 'malformed', 'hs512', 'subonly', 'noexp', 'ghost', 'nosub', 'suspended', 'deleted',
              'rawbasic', 'rawlower', 'rawnoprefix', 'rawempty'):
        C('jwt.' + a, 'GET', 'GET /api/category/list', '/api/category/list', auth=a)

    # ═══ generic HTTP behaviour ═══════════════════════════════════════════════════════════════
    C('http.unknown-get', 'GET', 'GET /api/<unknown>', '/api/does-not-exist', auth='alice', cover=False)
    C('http.unknown-post', 'POST', 'POST /api/<unknown>', '/api/does-not-exist', auth='alice', body={}, cover=False)
    C('http.root', 'GET', 'GET /', '/', cover=False)
    C('http.wrong-method', 'PUT', 'PUT /api/plan/list', '/api/plan/list', auth='alice', body={}, cover=False)
    C('http.delete-on-get-route', 'DELETE', 'DELETE /api/category/list', '/api/category/list', auth='alice', cover=False)
    C('http.trailing-slash', 'GET', 'GET /api/plan/list/', '/api/plan/list/', auth='alice', cover=False)
    C('http.upper-case-path', 'GET', 'GET /API/plan/list', '/API/plan/list', auth='alice', cover=False)
    C('http.malformed-json', 'POST', 'POST /api/auth/login', '/api/auth/login', raw='{bad json', cover=False)
    C('http.json-array-body', 'POST', 'POST /api/auth/login', '/api/auth/login', raw='[1,2]', cover=False)
    C('http.json-null-body', 'POST', 'POST /api/auth/login', '/api/auth/login', raw='null', cover=False)
    C('http.text-plain-body', 'POST', 'POST /api/auth/login', '/api/auth/login', raw='email=a', ctype='text/plain', cover=False)
    C('http.form-body', 'POST', 'POST /api/auth/login', '/api/auth/login', raw='email=alice%40example.test&password=x', ctype='application/x-www-form-urlencoded', cover=False)
    C('http.big-body', 'POST', 'POST /api/auth/login', '/api/auth/login', raw=json.dumps({'email': 'a@b.co', 'password': 'x' * 200000}), cover=False)
    C('http.charset-body', 'POST', 'POST /api/auth/login', '/api/auth/login', raw=json.dumps({'email': 'a@b.co', 'password': 'x'}), ctype='application/json; charset=utf-8', cover=False)
    C('http.bad-id-chars', 'GET', 'GET /api/plan/:id', '/api/plan/%E3%81%82%20x', auth='alice', cover=False)
    C('http.cors.preflight', 'OPTIONS', 'OPTIONS /api/plan/list', '/api/plan/list', cover=False,
      headers={'Origin': 'http://localhost:3000', 'Access-Control-Request-Method': 'GET', 'Access-Control-Request-Headers': 'authorization,content-type'})
    C('http.cors.preflight-patch', 'OPTIONS', 'OPTIONS /api/plan/:id', '/api/plan/' + P101, cover=False,
      headers={'Origin': 'http://localhost:3000', 'Access-Control-Request-Method': 'PATCH', 'Access-Control-Request-Headers': 'authorization,content-type'})
    C('http.cors.preflight-delete', 'OPTIONS', 'OPTIONS /api/plan/:id', '/api/plan/' + P101, cover=False,
      headers={'Origin': 'http://localhost:3000', 'Access-Control-Request-Method': 'DELETE', 'Access-Control-Request-Headers': 'authorization,content-type'})
    C('http.cors.preflight-foreign-origin', 'OPTIONS', 'OPTIONS /api/plan/list', '/api/plan/list', cover=False,
      headers={'Origin': 'http://evil.example', 'Access-Control-Request-Method': 'GET'})
    C('http.cors.simple-allowed', 'GET', 'GET /api/version', '/api/version', cover=False, headers={'Origin': 'http://localhost:3000'},
      mask=lambda b: {k: '<runtime>' if k in ('node', 'platform') else v for k, v in b.items()} if isinstance(b, dict) else b)
    C('http.cors.simple-foreign', 'GET', 'GET /api/version', '/api/version', cover=False, headers={'Origin': 'http://evil.example'},
      mask=lambda b: {k: '<runtime>' if k in ('node', 'platform') else v for k, v in b.items()} if isinstance(b, dict) else b)
    C('http.cors.401-has-cors', 'GET', 'GET /api/auth/me', '/api/auth/me', cover=False, headers={'Origin': 'http://localhost:3000'})
    C('http.cors.health', 'GET', 'GET /health', '/health', cover=False, headers={'Origin': 'http://localhost:3000'}, mask=mask_health)
    C('http.head-health', 'HEAD', 'HEAD /health', '/health', cover=False)

    # ═══ daily limit (LAST: it writes ApiUsage and fills the in-memory counters) ══════════════
    # Limit is DAILY_API_LIMIT=3.  Bodies fail validation (400) so the AI pipeline is never reached;
    # the budget middleware/interceptor still counts and decorates the response.
    bad = {'rawInput': 'ab', 'mode': 'date'}
    for i in range(1, 17):
        C('limit.preview.%d' % i, 'POST', 'POST /api/plan/preview', '/api/plan/preview', auth='alice', body=bad)
    C('limit.generate.blocked', 'POST', 'POST /api/plan/generate', '/api/plan/generate', auth='bob', body=bad)
    C('limit.generate.unauthenticated', 'POST', 'POST /api/plan/generate', '/api/plan/generate', body=bad)
    C('limit.list-not-limited', 'GET', 'GET /api/plan/list', '/api/plan/list', auth='alice')
    C('limit.budget-usage-after', 'GET', 'GET /api/budget/usage', '/api/budget/usage', auth='alice')
    C('limit.health-after', 'GET', 'GET /health', '/health', mask=mask_health)
    C('limit.admin-api-usage-after', 'GET', 'GET /api/admin/ops/api-usage', '/api/admin/ops/api-usage', auth='admin')

    # ═══ triaged differences ══════════════════════════════════════════════════════════════════
    # id -> (reason, [(diff-kind prefix, path prefix)] or None for "whole case").  Only these exact
    # (kind, path) pairs are tolerated; any other difference in the same case is still reported.
    WRONG_TYPE = ('no frontend impact: a TypeScript client never sends wrong JSON types. Spring now rejects them with 400 and a '
                  'class-validator-style array, but fails fast with ONE message where class-validator lists every failing '
                  'constraint of every property (Jackson stops at the first mismatch)')
    ACCEPT = {
        'health.api-prefix-absent': ('unknown/unrouted paths: Spring answers 401 for anonymous callers (anyRequest().authenticated()), '
                                     'NestJS 404; authenticated callers get the identical 404 (see http.unknown-get). Frontend never calls unknown paths', None),
        'http.root': ('same as health.api-prefix-absent', None),
        'auth.email.check.wrong-type': (WRONG_TYPE, [('value', '$.message')]),
        'auth.refresh.camelcase-key': ('unknown property + missing required field: Jackson reports only the unknown property (fail-fast); '
                                       'Nest lists both. Frontend always sends refresh_token', [('array-length', '$.message')]),
        'category.create.missing-name': ('class-validator also runs @MaxLength on undefined and emits a second message; Bean Validation '
                                         'treats null as valid for @Size. Same HTTP status/shape; frontend validates name before sending', None),
        'category.create.wrong-type': (WRONG_TYPE, None),
        'plan.generate.missing': ('as category.create.missing-name (Min/MaxLength messages on an undefined rawInput)', None),
        'plan.generate.unknown-field': ('as auth.refresh.camelcase-key', [('array-length', '$.message')]),
        'plan.item.add.invalid': (WRONG_TYPE, None),
        'payment.confirm.validation': (WRONG_TYPE, None),
        'plan.update.garbage-updatedAt': ('KNOWN-DEFECT candidate (NestJS): `new Date("garbage")` reaches Prisma and surfaces as a generic 500. '
                                          'Spring answers a clean 400. The frontend only sends server-issued ISO strings, so no impact; Spring left as is', None),
        'jwt.nosub': ('KNOWN-DEFECT candidate (NestJS): a validly signed token without `sub` makes Prisma findUnique throw -> 500; Spring 401. '
                      'Only reachable by forging a token with the secret', None),
        'jwt.hs512': ('Spring accepts only HS256-sized signatures it issues; NestJS (jsonwebtoken) also accepts HS384/HS512. Tokens are always '
                      'issued by the backend as HS256, so no impact', None),
        'http.trailing-slash': ('Express matches `/api/plan/list/`; Spring 6 does not. frontend/src/lib/api.ts never emits a trailing slash '
                                '(grep: no path literal ends with `/`), so no impact', None),
        'http.upper-case-path': ('Express routing is case-insensitive; Spring is case-sensitive. Frontend uses the exact lower-case paths', None),
        'http.malformed-json': ('error text of the JSON parser is runtime specific (V8 message vs "Bad Request"); both are 400 and the frontend only '
                                'shows a message for server-built bodies', None),
        'http.json-array-body': ('top-level array body is nonsensical for every endpoint; both 400', None),
        'http.json-null-body': ('JSON `null` body: both 400, different message text', None),
        'http.form-body': ('Nest parses urlencoded bodies (and then 401s on bad credentials); Spring accepts JSON only and returns the '
                           'empty-body validation 400. Frontend always posts JSON', None),
        'http.big-body': ('KNOWN-DEFECT candidate (NestJS): bodies over 100kb give 413 which the exception filter turns into a bare 500; Spring has '
                          'no JSON size cap (processes the request). Frontend payloads are tiny', None),
        'http.cors.preflight': ('preflight answered 204 by NestJS (cors pkg) and 200 by Spring: both 2xx, browsers accept either', [('status', 'status')]),
        'http.cors.preflight-patch': ('as http.cors.preflight', [('status', 'status')]),
        'http.cors.preflight-delete': ('as http.cors.preflight', [('status', 'status')]),
        'http.cors.preflight-foreign-origin': ('disallowed Origin: Nest replies 204 echoing ACAO=<configured origin> (browser still blocks, origin mismatch); '
                                               'Spring replies 403 "Invalid CORS request". Same outcome in browsers', None),
        'admin.ops-logs.admin': ('ipAddress rendering of the loopback peer: Node reports the dual-stack form `::ffff:127.0.0.1`, Tomcat `127.0.0.1`. '
                                 'Display-only in the admin page; counting of daily limits is per exact string, so rows written by the old '
                                 'backend (`::ffff:a.b.c.d`) are not counted for Spring on the cut-over day only', [('value', '$.lines[')]),
        'limit.generate.unauthenticated': ('NestJS runs the budget middleware BEFORE the JWT guard, so an anonymous request is counted and may get 429 '
                                           'instead of 401 (and X-API-* headers on a 401). Spring authenticates first (401, not counted). Frontend '
                                           'only calls generate with a token and reads limit/used/resetTime from the 429 body, which is identical', None),
        'http.cors.simple-foreign': ('as http.cors.preflight-foreign-origin', None),
    }
    for c in cs:
        if c.id in ACCEPT:
            c.accept, c.accept_diffs = ACCEPT[c.id]
    for p in ('google', 'kakao', 'naver'):
        for c in cs:
            if c.id == 'auth.oauth-start.' + p:
                c.accept = ('NestJS sends no `state` parameter (passport default; login-CSRF gap) and, for Naver, passport-naver-v2 extras '
                            '`property=user&session=false`; Spring adds `state` and stores it in a JSESSIONID session cookie. Both redirect to the '
                            'provider with the same client_id/redirect_uri/response_type/scope')
                c.accept_diffs = [('header:location', 'location'), ('header:set-cookie', 'set-cookie')]

    return cs
