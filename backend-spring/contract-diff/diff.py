#!/usr/bin/env python3
"""NestJS vs Spring contract diff.

Sends the same request to both servers (already booted on identical seeded DBs by run.sh),
normalises volatile values, and reports every difference in status code, whitelisted headers
and JSON body (key set, types, null-ness, array order, exact values, number *format*).

Python 3.9 stdlib only.  Never contacts anything but the two 127.0.0.1 servers and the two
local Docker Redis containers (docker exec redis-cli).
"""
import argparse
import os
import sys

from cases import build_cases  # noqa: E402  (cases.py lives next to this file)
import lib  # noqa: E402


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument('--nest', required=True)
    ap.add_argument('--spring', required=True)
    ap.add_argument('--secret', required=True)
    ap.add_argument('--redis-nest', required=True)
    ap.add_argument('--redis-spring', required=True)
    ap.add_argument('--pg-nest', required=True)
    ap.add_argument('--pg-spring', required=True)
    ap.add_argument('--seed-now', required=True)
    ap.add_argument('--daily-limit', type=int, default=3)
    ap.add_argument('--out', required=True)
    ap.add_argument('--only', default=None, help='substring filter on case id')
    ap.add_argument('--verbose', action='store_true')
    a = ap.parse_args()

    env = lib.Env(a)
    cases = build_cases(env)
    results = lib.run_all(env, cases, only=a.only, verbose=a.verbose)
    db = lib.db_parity(a.pg_nest, a.pg_spring)
    bc = lib.bcrypt_crosscheck(a.pg_spring, os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', '..', 'backend'))
    return lib.report(env, cases, results, a.out, db, bc)


if __name__ == '__main__':
    sys.exit(main())
