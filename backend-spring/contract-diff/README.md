# NestJS vs Spring contract diff

Sends the same HTTP request to the NestJS backend (`backend/`) and the Spring backend (`backend-spring/`), each booted
on its own **empty** PostgreSQL that is then loaded with the **same seed SQL**, and reports every difference in status
code, response headers that matter, and JSON body (key set, types, null-ness, array order, exact values, number
*format*). After the run it also diffs the rows both servers persisted.

```
./run.sh            # everything: build, boot, seed, compare, tear down   (exit code 1 if anything is unresolved)
./run.sh up         # build + boot only and leave it running (state: out/state.env)
./run.sh diff       # rebuild Spring, reset both DBs to the seed, restart both servers, run the comparison
./run.sh diff --only plan.item --verbose   # case-id substring filter, print every difference as it is found
./run.sh down       # stop servers and remove the containers
CD_REDIS_HOST= ./run.sh diff               # run both servers with a blank REDIS_HOST (no-Redis behaviour)
```

Requirements: Docker (images `postgres:16-alpine`, `redis:7-alpine`), Node (the backend's `node_modules` are installed
with `npm ci` if missing), JDK 21, Python 3.9+ (stdlib only). Output goes to `out/` (git-ignored): `report.md`
(tables), `results.json` (raw bodies), `schema-*.sql`, per-server logs.

## What it does

1. Starts two Postgres and two Redis containers on free `127.0.0.1` ports.
2. NestJS: `prisma migrate deploy` on an empty DB. Spring: first boot on an empty DB (Flyway `V1__baseline.sql` +
   `ddl-auto=validate`). `out/schema-nest.sql` / `out/schema-spring.sql` are the two `pg_dump --schema-only` outputs
   (the only differences are the bookkeeping tables `_prisma_migrations` / `flyway_schema_history`).
3. Truncates, loads `seed.sql` into both (users incl. admin / read-only admin / OAuth-only / suspended / deleted,
   plans + items + memos, categories, workspaces + members + invites, subscriptions in every state, payments,
   notifications, ApiUsage, refresh / oauth-login / password-reset tokens stored as SHA-256) and boots both servers
   with the same `JWT_SECRET`.
4. Runs `cases.py` (about 430 requests, 79 endpoints). Access tokens are forged by the harness with the shared secret in
   the NestJS claim format; tokens issued by one server are replayed on both (cross-compatibility), and HMAC link /
   signup tokens are also built by the harness.
5. Normalises volatile values (non-seed UUIDs, server-generated timestamps within 30 s, JWTs -> alg + claims + TTL,
   hex tokens, ms epoch numbers) and compares. Numbers are compared as raw JSON text: `127` vs `127.0` is reported as
   `number-format` (a separate, JS-equivalent bucket), everything else as a real difference.
6. Prints/writes: unresolved differences, accepted (triaged) differences with the reason, number-format-only cases, a
   header-name census, persisted-state parity per table, and a Spring-written bcrypt hash verified by node `bcrypt`.

`ACCEPT` at the bottom of `cases.py` lists every tolerated difference with its reason; only the listed
`(kind, path)` pairs are tolerated, anything else in the same case is still an unresolved difference.

## Safety

* All external integrations are blanked in the child environment (`env -i` plus the list in `run.sh`): OpenRouter,
  Naver, Kakao, Toss, Turnstile, SMTP, AWS (plus `AWS_EC2_METADATA_DISABLED`, `/dev/null` credential files), GA4,
  Sentry. `HOME` is the `out/` directory and the servers run with `cwd=out/`, so no `.env` or `~/.aws` is read.
* NestJS refuses to boot without `OPENROUTER_API_KEY`, so a **dummy** value is set. The catalogue therefore never
  sends a *valid* `plan/generate` / `plan/preview` body (only bodies that fail validation, which is also how the daily
  limit / 429 headers are exercised), never sends an OAuth callback with a `code`, and `payment/confirm` relies on the
  "no `TOSS_SECRET_KEY` + non-production" fake-DONE path of NestJS (no HTTP call).
* Containers publish on `127.0.0.1` only, with random ports; nothing touches a deployed server and nothing is pushed.

## Not verified (needs a real external service or a browser)

* `POST /api/plan/generate`, `/preview` and `/save` with a valid body (OpenRouter, Naver, Kakao calls; draft cache),
  and the 503 "monthly budget exhausted" branch (needs cost data produced by the pipeline).
* OAuth callbacks with a `code` (`GET /api/auth/{google,kakao,naver}/callback`): token exchange and profile fetch are
  provider calls. Only the start redirect and the provider-denied callback are compared.
* `POST /api/payment/confirm` against real Toss, e-mail delivery (verification code, reset, receipt, invites), the
  Turnstile verification, and the real CloudWatch / Cost Explorer / GA4 / Sentry / OpenRouter-usage admin data (the
  unconfigured fall-back responses are compared and match).
* Browser-level behaviour (cookie handling across the OAuth round trip, CORS with the real frontend origin list).
