-- Large-data seed for the memory harness (applied after contract-diff/seed.sql).
--   psql -v heavy_plans=5000 -v other_users=300 -v other_plans=3000 -f seed-big.sql
-- One "heavy" user (id ...0fff) owns :heavy_plans plans x 6 items, so GET /api/plan/list returns thousands of
-- rows. other_users x other_plans give the admin aggregate/list queries a realistic table size.
\set ON_ERROR_STOP on
\if :{?heavy_plans}
\else
\set heavy_plans 5000
\endif
\if :{?other_users}
\else
\set other_users 300
\endif
\if :{?other_plans}
\else
\set other_plans 3000
\endif

INSERT INTO "User" (id, email, nickname, password, role, "emailVerified", "createdAt")
SELECT '00000000-0000-4000-8000-' || lpad(to_hex(4096 + g), 12, '0'),
       'bulk' || g || '@example.test', 'bulk' || g, NULL, 'USER', true, now() - (g || ' hours')::interval
FROM generate_series(1, :other_users) g;

INSERT INTO "User" (id, email, nickname, password, role, "emailVerified", "createdAt")
VALUES ('00000000-0000-4000-8000-000000000fff', 'heavy@example.test', 'heavy', NULL, 'USER', true, now());

INSERT INTO "Plan" (id, "userId", "workspaceId", "categoryId", "rawInput", mode, summary, "updatedAt", "createdAt")
SELECT '10000000-0000-4000-8000-' || lpad(to_hex(g), 12, '0'),
       '00000000-0000-4000-8000-000000000fff', NULL, NULL,
       repeat('연남동에서 파스타 먹고 카페 갔다가 산책하고 싶어요 ', 4) || g,
       'date', '더미 데이트 플랜 ' || g, now() - (g || ' minutes')::interval, now() - (g || ' minutes')::interval
FROM generate_series(1, :heavy_plans) g;

INSERT INTO "Plan" (id, "userId", "workspaceId", "categoryId", "rawInput", mode, summary, "updatedAt", "createdAt")
SELECT '20000000-0000-4000-8000-' || lpad(to_hex(g), 12, '0'),
       '00000000-0000-4000-8000-' || lpad(to_hex(4096 + 1 + (g % :other_users)), 12, '0'), NULL, NULL,
       '성수 카페 투어 ' || g, 'date', '벌크 플랜 ' || g, now() - (g || ' minutes')::interval, now() - (g || ' minutes')::interval
FROM generate_series(1, :other_plans) g;

INSERT INTO "PlanItem" (id, "planId", "order", name, lat, lng, type, "time", address, link, source, "distanceFromPrev")
SELECT '30000000-' || substr(md5(p.id || o), 1, 4) || '-4000-8000-' || substr(md5(p.id || o), 5, 12),
       p.id, o, '장소 ' || o, 37.5 + random() / 10, 126.9 + random() / 10,
       (ARRAY['restaurant','cafe','park','bar','culture','shopping'])[o], lpad((9 + o * 2)::text, 2, '0') || ':00',
       '서울 마포구 연남동 ' || o || '번지 ' || repeat('가', 20), 'https://example.test/place/' || o, 'naver', 100 * o
FROM "Plan" p, generate_series(1, 6) o
WHERE p.id LIKE '10000000-%' OR p.id LIKE '20000000-%';

INSERT INTO "ApiUsage" (id, "userId", "ipAddress", "userAgent", endpoint, cost, "timestamp")
SELECT gen_random_uuid()::text, '00000000-0000-4000-8000-000000000fff', '10.1.0.' || (g % 250), 'ua', 'ai-pipeline', 0.002, now() - (g || ' minutes')::interval
FROM generate_series(1, 5000) g;

-- "mid" user: a big-but-plausible account (1000 plans, ~3 MB list response) used by the heavy profile.
INSERT INTO "User" (id, email, nickname, password, role, "emailVerified", "createdAt")
VALUES ('00000000-0000-4000-8000-000000000ffe', 'mid@example.test', 'mid', NULL, 'USER', true, now());
INSERT INTO "Plan" (id, "userId", "workspaceId", "categoryId", "rawInput", mode, summary, "updatedAt", "createdAt")
SELECT '50000000-0000-4000-8000-' || lpad(to_hex(g), 12, '0'), '00000000-0000-4000-8000-000000000ffe', NULL, NULL,
       repeat('연남동에서 파스타 먹고 카페 갔다가 산책하고 싶어요 ', 4) || g, 'date', '더미 데이트 플랜 ' || g,
       now() - (g || ' minutes')::interval, now() - (g || ' minutes')::interval
FROM generate_series(1, 1000) g;
INSERT INTO "PlanItem" (id, "planId", "order", name, lat, lng, type, "time", address, link, source, "distanceFromPrev")
SELECT '60000000-' || substr(md5(p.id || o), 1, 4) || '-4000-8000-' || substr(md5(p.id || o), 5, 12),
       p.id, o, '장소 ' || o, 37.5 + random() / 10, 126.9 + random() / 10,
       (ARRAY['restaurant','cafe','park','bar','culture','shopping'])[o], lpad((9 + o * 2)::text, 2, '0') || ':00',
       '서울 마포구 연남동 ' || o || '번지 ' || repeat('가', 20), 'https://example.test/place/' || o, 'naver', 100 * o
FROM "Plan" p, generate_series(1, 6) o WHERE p.id LIKE '50000000-%';

ANALYZE;
