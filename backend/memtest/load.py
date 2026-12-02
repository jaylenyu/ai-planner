#!/usr/bin/env python3
"""Threaded HTTP load generator for the memory harness (stdlib only, keep-alive connections).

  load.py --base http://127.0.0.1:4100 --secret S --profile normal --concurrency 30 --duration 180

Profiles:
  normal : realistic mix (plan get/list for light users, me, notifications, memos, light admin pages, login)
  heavy  : the big-response paths (plan/list of a 1000-plan user - or a 5000-plan user with --huge - plus admin
           aggregates/lists)
  admin  : admin ops endpoints only (CloudWatch / Cost Explorer / GA4 / Sentry / OpenRouter fall-backs)
"""
import argparse
import base64
import hashlib
import hmac
import http.client
import json
import random
import threading
import time
import urllib.parse

ADMIN = '00000000-0000-4000-8000-000000000003'
ALICE = '00000000-0000-4000-8000-000000000001'
BOB = '00000000-0000-4000-8000-000000000002'
HEAVY = '00000000-0000-4000-8000-000000000fff'
MID = '00000000-0000-4000-8000-000000000ffe'


def b64(b):
    return base64.urlsafe_b64encode(b).rstrip(b'=').decode()


def token(secret, sub, role='USER', email=None):
    now = int(time.time())
    claims = {'sub': sub, 'nickname': 'x', 'role': role, 'adminReadOnly': False, 'iat': now, 'exp': now + 36000}
    if email:
        claims['email'] = email
    h = b64(json.dumps({'alg': 'HS256', 'typ': 'JWT'}, separators=(',', ':')).encode())
    p = b64(json.dumps(claims, separators=(',', ':')).encode())
    sig = hmac.new(secret.encode(), f'{h}.{p}'.encode(), hashlib.sha256).digest()
    return f'{h}.{p}.{b64(sig)}'


def build(profile, secret, heavy_plans, huge=False):
    t_alice = token(secret, ALICE, email='alice@example.test')
    t_bob = token(secret, BOB, email='bob@example.test')
    t_admin = token(secret, ADMIN, 'ADMIN', 'admin@example.test')
    t_heavy = token(secret, HEAVY, email='heavy@example.test')
    t_huge = t_heavy
    t_mid = token(secret, MID, email='mid@example.test')
    hp = lambda: '10000000-0000-4000-8000-%012x' % random.randint(1, heavy_plans)

    def G(path, tok=None):
        return ('GET', path, tok, None)

    def memo():
        return ('POST', f'/api/plan/{hp()}/memos', t_heavy, {'content': 'memo ' + str(random.random())})

    def login():
        return ('POST', '/api/auth/login', None, {'email': 'alice@example.test', 'password': 'Passw0rd!x'})

    if profile == 'normal':
        return [
            (20, lambda: G(f'/api/plan/{hp()}', t_heavy)),
            (6, lambda: G('/api/plan/list', t_alice)),
            (6, lambda: G('/api/plan/list', t_bob)),
            (10, lambda: G('/api/auth/me', t_alice)),
            (8, lambda: G('/api/notification/unread', t_alice)),
            (5, lambda: G('/api/category/list', t_alice)),
            (5, lambda: G('/api/subscription/status', t_alice)),
            (4, lambda: G('/api/workspace/mine', t_alice)),
            (4, lambda: G('/api/budget/limits')),
            (6, lambda: G('/health')),
            (4, lambda: G(f'/api/plan/{hp()}/memos', t_heavy)),
            (3, memo),
            (2, login),
            (2, lambda: G('/api/admin/summary', t_admin)),
            (2, lambda: G('/api/admin/users?limit=20', t_admin)),
            (2, lambda: G('/api/admin/plans/list?limit=20', t_admin)),
        ]
    if profile == 'heavy':
        return [
            (30, lambda: G('/api/plan/list', t_huge if huge else t_mid)),
            (15, lambda: G('/api/admin/plans', t_admin)),
            (15, lambda: G('/api/admin/plans/list?limit=100&page=%d' % random.randint(1, 30), t_admin)),
            (10, lambda: G('/api/admin/plans/workspaces?limit=100', t_admin)),
            (10, lambda: G('/api/admin/users?limit=100&page=%d' % random.randint(1, 3), t_admin)),
            (10, lambda: G('/api/admin/summary', t_admin)),
            (10, lambda: G('/api/admin/billing', t_admin)),
            (5, lambda: G('/api/admin/ops/api-usage', t_admin)),
        ]
    if profile == 'admin':
        return [
            (1, lambda: G('/api/admin/ops/logs?container=backend', t_admin)),
            (1, lambda: G('/api/admin/ops/logs?container=frontend&search=error', t_admin)),
            (1, lambda: G('/api/admin/ops/cost?refresh=1', t_admin)),
            (1, lambda: G('/api/admin/ops/sentry', t_admin)),
            (1, lambda: G('/api/admin/ops/api-usage', t_admin)),
            (1, lambda: G('/api/admin/ops/ga4', t_admin)),
        ]
    raise SystemExit('unknown profile ' + profile)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument('--base', required=True)
    ap.add_argument('--secret', required=True)
    ap.add_argument('--profile', default='normal')
    ap.add_argument('--concurrency', type=int, default=30)
    ap.add_argument('--duration', type=int, default=60)
    ap.add_argument('--heavy-plans', type=int, default=5000)
    ap.add_argument('--huge', action='store_true', help='heavy profile lists the 5000-plan user (15 MB per response)')
    ap.add_argument('--think-ms', type=int, default=0, help='sleep between requests per worker')
    a = ap.parse_args()
    u = urllib.parse.urlparse(a.base)
    mix = build(a.profile, a.secret, a.heavy_plans, a.huge)
    weights = [w for w, _ in mix]
    lock = threading.Lock()
    stat = {'n': 0, 'err': 0, 'bytes': 0, 'lat': [], 'codes': {}, 'maxbytes': 0}
    end = time.time() + a.duration

    def worker():
        conn = None
        while time.time() < end:
            _, fn = random.choices(mix, weights)[0]
            method, path, tok, body = fn()
            hdr = {'Content-Type': 'application/json'}
            if tok:
                hdr['Authorization'] = 'Bearer ' + tok
            t0 = time.time()
            try:
                if conn is None:
                    conn = http.client.HTTPConnection(u.hostname, u.port, timeout=120)
                conn.request(method, path, json.dumps(body) if body is not None else None, hdr)
                r = conn.getresponse()
                data = r.read()
                code = r.status
            except Exception:
                code, data = 0, b''
                try:
                    conn.close()
                except Exception:
                    pass
                conn = None
            dt = (time.time() - t0) * 1000
            with lock:
                stat['n'] += 1
                stat['bytes'] += len(data)
                stat['maxbytes'] = max(stat['maxbytes'], len(data))
                stat['lat'].append(dt)
                stat['codes'][code] = stat['codes'].get(code, 0) + 1
                if code == 0 or code >= 500:
                    stat['err'] += 1
            if a.think_ms:
                time.sleep(a.think_ms / 1000)

    ts = [threading.Thread(target=worker, daemon=True) for _ in range(a.concurrency)]
    t0 = time.time()
    for t in ts:
        t.start()
    for t in ts:
        t.join()
    el = time.time() - t0
    lat = sorted(stat['lat'])

    def pct(p):
        return lat[min(len(lat) - 1, int(len(lat) * p))] if lat else 0

    print(json.dumps({'profile': a.profile, 'concurrency': a.concurrency, 'seconds': round(el, 1),
                      'requests': stat['n'], 'rps': round(stat['n'] / el, 1), 'errors_5xx_or_conn': stat['err'],
                      'codes': stat['codes'], 'p50_ms': round(pct(.5)), 'p95_ms': round(pct(.95)),
                      'p99_ms': round(pct(.99)), 'MB_received': round(stat['bytes'] / 1e6, 1),
                      'max_response_KB': round(stat['maxbytes'] / 1e3)}))


if __name__ == '__main__':
    main()
