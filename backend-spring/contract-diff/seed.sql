-- Contract-diff seed: applied byte-for-byte identically to the NestJS DB and the Spring DB.
--   psql -v now="2026-11-30 10:20:30.123" -f seed.sql
-- Plain SQL literals only (no enum casts) so it works on both Prisma- and Flyway-created schemas.
-- Fixed ids look like 00000000-0000-4000-8000-0000000000NN (the harness keeps them unmasked).

\set ON_ERROR_STOP on

-- bcrypt('Passw0rd!x', cost 10), generated with the NestJS `bcrypt` package.
\set pw '$2b$10$9xI.oIkp3keKDIk2aAzAneV3Lf4bhkIE81oPKVdKt5tTGjDJFsXVC'

-- ── Users ────────────────────────────────────────────────────────────────
INSERT INTO "User" (id, email, nickname, password, role, "adminReadOnly", "isSuspended", "lastLoginAt", "googleId", "kakaoId", "naverId", "emailVerified", "deletedAt", "inAppNotificationsEnabled", "emailNotificationsEnabled", "createdAt") VALUES
('00000000-0000-4000-8000-000000000001','alice@example.test','alice',:'pw','USER',false,false,:'now'::timestamp - interval '1 day','g-alice',NULL,NULL,true,NULL,true,true,:'now'::timestamp - interval '30 days'),
('00000000-0000-4000-8000-000000000002','bob@example.test','밥',:'pw','USER',false,false,NULL,NULL,NULL,NULL,true,NULL,true,false,:'now'::timestamp - interval '29 days'),
('00000000-0000-4000-8000-000000000003','admin@example.test','관리자',:'pw','ADMIN',false,false,:'now'::timestamp - interval '2 hours',NULL,NULL,NULL,true,NULL,true,true,:'now'::timestamp - interval '60 days'),
('00000000-0000-4000-8000-000000000004','viewer@example.test','viewer',:'pw','ADMIN',true,false,:'now'::timestamp - interval '3 hours',NULL,NULL,NULL,true,NULL,true,true,:'now'::timestamp - interval '59 days'),
('00000000-0000-4000-8000-000000000005','social@example.test','소셜유저',NULL,'USER',false,false,:'now'::timestamp - interval '5 days','g-social','k-social',NULL,true,NULL,true,true,:'now'::timestamp - interval '20 days'),
('00000000-0000-4000-8000-000000000006',NULL,'naveronly',NULL,'USER',false,false,NULL,NULL,NULL,'n-only',false,NULL,true,true,:'now'::timestamp - interval '19 days'),
('00000000-0000-4000-8000-000000000007','suspended@example.test','suspended',:'pw','USER',false,true,NULL,NULL,NULL,NULL,true,NULL,true,true,:'now'::timestamp - interval '18 days'),
('00000000-0000-4000-8000-000000000008','deleted@example.test','deleted',:'pw','USER',false,false,NULL,NULL,NULL,NULL,true,:'now'::timestamp - interval '2 days',true,true,:'now'::timestamp - interval '17 days'),
('00000000-0000-4000-8000-000000000009','carol@example.test','carol',:'pw','USER',false,false,NULL,NULL,NULL,NULL,false,NULL,true,true,:'now'::timestamp - interval '16 days'),
('00000000-0000-4000-8000-000000000010','grace@example.test','grace',:'pw','USER',false,false,NULL,NULL,NULL,NULL,true,NULL,true,true,:'now'::timestamp - interval '15 days'),
('00000000-0000-4000-8000-000000000011','expired@example.test','expired',:'pw','USER',false,false,NULL,NULL,NULL,NULL,true,NULL,true,true,:'now'::timestamp - interval '14 days'),
('00000000-0000-4000-8000-000000000012','frank@example.test','frank',:'pw','USER',false,false,NULL,NULL,NULL,NULL,true,NULL,false,true,:'now'::timestamp - interval '13 days');

-- ── Subscriptions / payments ─────────────────────────────────────────────
INSERT INTO "Subscription" (id, "userId", "planCode", status, "currentPeriodEnd", "graceEndsAt", "cancelledAt", "createdAt", "updatedAt") VALUES
('00000000-0000-4000-8000-0000000000a1','00000000-0000-4000-8000-000000000001','couple_monthly','active',:'now'::timestamp + interval '20 days',NULL,NULL,:'now'::timestamp - interval '10 days',:'now'::timestamp - interval '10 days'),
('00000000-0000-4000-8000-0000000000a5','00000000-0000-4000-8000-000000000005','couple_monthly','active',:'now'::timestamp - interval '1 day',NULL,NULL,:'now'::timestamp - interval '40 days',:'now'::timestamp - interval '31 days'),
('00000000-0000-4000-8000-0000000000aa','00000000-0000-4000-8000-000000000010','couple_monthly','grace',:'now'::timestamp - interval '1 day',:'now'::timestamp + interval '2 days',NULL,:'now'::timestamp - interval '31 days',:'now'::timestamp - interval '1 day'),
('00000000-0000-4000-8000-0000000000ab','00000000-0000-4000-8000-000000000011','couple_monthly','expired',:'now'::timestamp - interval '10 days',:'now'::timestamp - interval '7 days',:'now'::timestamp - interval '12 days',:'now'::timestamp - interval '41 days',:'now'::timestamp - interval '7 days'),
('00000000-0000-4000-8000-0000000000ac','00000000-0000-4000-8000-000000000012','couple_monthly','active',:'now'::timestamp + interval '9 days',NULL,:'now'::timestamp - interval '2 days',:'now'::timestamp - interval '21 days',:'now'::timestamp - interval '2 days');

INSERT INTO "Payment" (id, "userId", "subscriptionId", "orderId", "paymentKey", amount, method, status, "requestedAt", "confirmedAt", "failReason", "rawResponse", "createdAt", "updatedAt") VALUES
('00000000-0000-4000-8000-0000000000b1','00000000-0000-4000-8000-000000000001','00000000-0000-4000-8000-0000000000a1','order-done-u1','pk_done_u1',9900,'TOSSPAY','DONE',:'now'::timestamp - interval '10 days',:'now'::timestamp - interval '10 days',NULL,'{"status":"DONE","totalAmount":9900}',:'now'::timestamp - interval '10 days',:'now'::timestamp - interval '10 days'),
('00000000-0000-4000-8000-0000000000b2','00000000-0000-4000-8000-000000000001','00000000-0000-4000-8000-0000000000a1','order-ready-u1',NULL,9900,'TOSSPAY','READY',:'now'::timestamp - interval '9 days',NULL,NULL,NULL,:'now'::timestamp - interval '9 days',:'now'::timestamp - interval '9 days'),
('00000000-0000-4000-8000-0000000000b3','00000000-0000-4000-8000-000000000010','00000000-0000-4000-8000-0000000000aa','order-failed-u10',NULL,9900,'CARD','FAILED',:'now'::timestamp - interval '2 days',NULL,'limit exceeded',NULL,:'now'::timestamp - interval '2 days',:'now'::timestamp - interval '2 days');

-- ── Categories ───────────────────────────────────────────────────────────
INSERT INTO "Category" (id, "userId", name, color, "createdAt", "updatedAt") VALUES
('00000000-0000-4000-8000-0000000000c1','00000000-0000-4000-8000-000000000001','데이트','#ff0000',:'now'::timestamp - interval '20 days',:'now'::timestamp - interval '20 days'),
('00000000-0000-4000-8000-0000000000c2','00000000-0000-4000-8000-000000000001','여행','#00ff00',:'now'::timestamp - interval '19 days',:'now'::timestamp - interval '19 days'),
('00000000-0000-4000-8000-0000000000c3','00000000-0000-4000-8000-000000000002','맛집','#6366f1',:'now'::timestamp - interval '18 days',:'now'::timestamp - interval '18 days');

-- ── Workspaces ───────────────────────────────────────────────────────────
INSERT INTO "Workspace" (id, name, "ownerId", "createdAt", "updatedAt") VALUES
('00000000-0000-4000-8000-0000000000d1','우리 일정','00000000-0000-4000-8000-000000000001',:'now'::timestamp - interval '8 days',:'now'::timestamp - interval '8 days'),
('00000000-0000-4000-8000-0000000000d2','grace ws','00000000-0000-4000-8000-000000000010',:'now'::timestamp - interval '7 days',:'now'::timestamp - interval '7 days');
INSERT INTO "WorkspaceMember" (id, "workspaceId", "userId", role, "joinedAt") VALUES
('00000000-0000-4000-8000-0000000000e1','00000000-0000-4000-8000-0000000000d1','00000000-0000-4000-8000-000000000001','owner',:'now'::timestamp - interval '8 days'),
('00000000-0000-4000-8000-0000000000e2','00000000-0000-4000-8000-0000000000d1','00000000-0000-4000-8000-000000000002','member',:'now'::timestamp - interval '7 days'),
('00000000-0000-4000-8000-0000000000e3','00000000-0000-4000-8000-0000000000d2','00000000-0000-4000-8000-000000000010','owner',:'now'::timestamp - interval '7 days');
INSERT INTO "WorkspaceInvite" (id, "workspaceId", "inviterId", email, token, status, "expiresAt", "acceptedAt", "createdAt") VALUES
('00000000-0000-4000-8000-0000000000f1','00000000-0000-4000-8000-0000000000d1','00000000-0000-4000-8000-000000000001','carol@example.test','invite-token-w1-valid','pending',:'now'::timestamp + interval '5 days',NULL,:'now'::timestamp - interval '2 days'),
('00000000-0000-4000-8000-0000000000f2','00000000-0000-4000-8000-0000000000d1','00000000-0000-4000-8000-000000000001','dave@example.test','invite-token-w1-expired','pending',:'now'::timestamp - interval '1 day',NULL,:'now'::timestamp - interval '9 days'),
('00000000-0000-4000-8000-0000000000f3','00000000-0000-4000-8000-0000000000d1','00000000-0000-4000-8000-000000000001','bob@example.test','invite-token-w1-accepted','accepted',:'now'::timestamp + interval '1 day',:'now'::timestamp - interval '7 days',:'now'::timestamp - interval '8 days'),
('00000000-0000-4000-8000-0000000000f4','00000000-0000-4000-8000-0000000000d2','00000000-0000-4000-8000-000000000010','carol@example.test','invite-token-w2-valid','pending',:'now'::timestamp + interval '6 days',NULL,:'now'::timestamp - interval '1 day');

-- ── Plans / items / memos ────────────────────────────────────────────────
INSERT INTO "Plan" (id, "userId", "workspaceId", "categoryId", "rawInput", mode, summary, "updatedAt", "createdAt") VALUES
('00000000-0000-4000-8000-000000000101','00000000-0000-4000-8000-000000000001',NULL,'00000000-0000-4000-8000-0000000000c1','연남동에서 피자 먹고 싶어','date','연남동 데이트',:'now'::timestamp - interval '5 days',:'now'::timestamp - interval '5 days'),
('00000000-0000-4000-8000-000000000102','00000000-0000-4000-8000-000000000001','00000000-0000-4000-8000-0000000000d1',NULL,'성수 카페 투어','date','성수 카페',:'now'::timestamp - interval '4 days',:'now'::timestamp - interval '4 days'),
('00000000-0000-4000-8000-000000000103','00000000-0000-4000-8000-000000000002',NULL,NULL,'밥의 비밀 계획','date','secret',:'now'::timestamp - interval '3 days',:'now'::timestamp - interval '3 days'),
('00000000-0000-4000-8000-000000000104','00000000-0000-4000-8000-000000000001',NULL,NULL,'제주 2박3일','trip',NULL,date_trunc('second', :'now'::timestamp - interval '2 days'),:'now'::timestamp - interval '2 days'),
('00000000-0000-4000-8000-000000000105','00000000-0000-4000-8000-000000000002','00000000-0000-4000-8000-0000000000d1',NULL,'한강 피크닉','date','둘이서',:'now'::timestamp - interval '1 day',:'now'::timestamp - interval '1 day');

INSERT INTO "PlanItem" (id, "planId", "order", name, lat, lng, type, "time", address, link, source, "distanceFromPrev") VALUES
('00000000-0000-4000-8000-000000001011','00000000-0000-4000-8000-000000000101',1,'피자집',37.5665,126.978,'restaurant','12:00','서울 마포구 연남동 1','https://example.test/p1','naver',NULL),
('00000000-0000-4000-8000-000000001012','00000000-0000-4000-8000-000000000101',2,'카페',37.5,127,'cafe','14:00','서울 마포구 연남동 2',NULL,'kakao',350),
('00000000-0000-4000-8000-000000001013','00000000-0000-4000-8000-000000000101',3,'공원',37.56789012345,126.9,'park','16:00','',NULL,NULL,0),
('00000000-0000-4000-8000-000000001021','00000000-0000-4000-8000-000000000102',1,'성수 카페',37.54,127.05,'cafe','11:00','서울 성동구 1','https://example.test/p2','naver',12.5),
('00000000-0000-4000-8000-000000001022','00000000-0000-4000-8000-000000000102',2,'성수 맛집',37.55,127.06,'restaurant','13:00','서울 성동구 2',NULL,'naver',1200.75),
('00000000-0000-4000-8000-000000001031','00000000-0000-4000-8000-000000000103',1,'비밀장소',37.1,127.1,'etc','10:00','x',NULL,NULL,NULL),
('00000000-0000-4000-8000-000000001041','00000000-0000-4000-8000-000000000104',1,'제주공항',33.5,126.5,'etc','09:00','제주 공항',NULL,NULL,NULL),
('00000000-0000-4000-8000-000000001042','00000000-0000-4000-8000-000000000104',2,'해변',33.45,126.55,'park','11:00','제주 해변',NULL,NULL,1e-7),
('00000000-0000-4000-8000-000000001051','00000000-0000-4000-8000-000000000105',1,'한강',37.52,126.93,'park','15:00','한강공원','https://example.test/p5','kakao',100000000);

INSERT INTO "PlanMemo" (id, "planId", "authorId", content, "createdAt") VALUES
('00000000-0000-4000-8000-000000002011','00000000-0000-4000-8000-000000000102','00000000-0000-4000-8000-000000000001','첫 메모',:'now'::timestamp - interval '3 days'),
('00000000-0000-4000-8000-000000002012','00000000-0000-4000-8000-000000000102','00000000-0000-4000-8000-000000000002','두번째 메모 ㅎㅎ',:'now'::timestamp - interval '2 days'),
('00000000-0000-4000-8000-000000002013','00000000-0000-4000-8000-000000000105','00000000-0000-4000-8000-000000000002','밥의 메모',:'now'::timestamp - interval '12 hours');

-- ── Notifications ────────────────────────────────────────────────────────
INSERT INTO "Notification" (id, "userId", type, payload, read, "createdAt") VALUES
('00000000-0000-4000-8000-000000003001','00000000-0000-4000-8000-000000000001','plan_shared','{"planId":"00000000-0000-4000-8000-000000000102","summary":null,"workspaceName":"우리 일정"}',false,:'now'::timestamp - interval '3 hours'),
('00000000-0000-4000-8000-000000003002','00000000-0000-4000-8000-000000000001','memo_added','{"count":1.0,"nested":{"a":[1,2.5,"x"],"b":true},"big":12345678901}',false,:'now'::timestamp - interval '2 hours'),
('00000000-0000-4000-8000-000000003003','00000000-0000-4000-8000-000000000001','invite_received','{}',false,:'now'::timestamp - interval '1 hour'),
('00000000-0000-4000-8000-000000003004','00000000-0000-4000-8000-000000000001','plan_edited','{"planId":"x"}',true,:'now'::timestamp - interval '5 hours');
INSERT INTO "Notification" (id, "userId", type, payload, read, "createdAt")
SELECT '00000000-0000-4000-8000-00000001' || lpad(g::text, 4, '0'), '00000000-0000-4000-8000-000000000002', 'plan_created', ('{"n":' || g || '}')::jsonb, false, :'now'::timestamp - (g || ' minutes')::interval
FROM generate_series(1, 52) g;

-- ── ApiUsage ─────────────────────────────────────────────────────────────
INSERT INTO "ApiUsage" (id, "userId", "ipAddress", "userAgent", endpoint, cost, "timestamp") VALUES
('00000000-0000-4000-8000-000000004001','00000000-0000-4000-8000-000000000001','10.0.0.1','ua-1','daily-limit',0,:'now'::timestamp - interval '1 hour'),
('00000000-0000-4000-8000-000000004002','anonymous','10.0.0.2','ua-2','daily-limit',0,:'now'::timestamp - interval '30 minutes'),
('00000000-0000-4000-8000-000000004003','00000000-0000-4000-8000-000000000001','10.0.0.1','ua-1','ai-pipeline',0.0123,:'now'::timestamp - interval '59 minutes'),
('00000000-0000-4000-8000-000000004004','00000000-0000-4000-8000-000000000002','10.0.0.3','ua-3','ai-pipeline',0.0001,:'now'::timestamp - interval '2 hours'),
('00000000-0000-4000-8000-000000004005','00000000-0000-4000-8000-000000000001','10.0.0.1','ua-1','daily-limit',0,:'now'::timestamp - interval '2 days'),
('00000000-0000-4000-8000-000000004006','00000000-0000-4000-8000-000000000001','10.0.0.1','ua-1','ai-pipeline',0.0045,:'now'::timestamp - interval '2 days'),
('00000000-0000-4000-8000-000000004007','anonymous','10.0.0.9','ua-9','ai-pipeline',0.5,:'now'::timestamp - interval '40 days');

-- ── Tokens (stored as sha256 hex, like both backends do) ─────────────────
INSERT INTO "RefreshToken" (id, token, "userId", "expiresAt", "createdAt")
SELECT '00000000-0000-4000-8000-0000000050' || lpad((row_number() OVER ())::text, 2, '0'), encode(sha256(convert_to(raw, 'UTF8')), 'hex'), uid, exp, :'now'::timestamp - interval '1 day'
FROM (VALUES
 ('refresh-u1-A','00000000-0000-4000-8000-000000000001',:'now'::timestamp + interval '29 days'),
 ('refresh-u1-B','00000000-0000-4000-8000-000000000001',:'now'::timestamp + interval '29 days'),
 ('refresh-u1-C','00000000-0000-4000-8000-000000000001',:'now'::timestamp + interval '29 days'),
 ('refresh-u1-D','00000000-0000-4000-8000-000000000001',:'now'::timestamp + interval '29 days'),
 ('refresh-u1-expired','00000000-0000-4000-8000-000000000001',:'now'::timestamp - interval '1 hour'),
 ('refresh-u7','00000000-0000-4000-8000-000000000007',:'now'::timestamp + interval '29 days'),
 ('refresh-u8','00000000-0000-4000-8000-000000000008',:'now'::timestamp + interval '29 days'),
 ('refresh-u2-A','00000000-0000-4000-8000-000000000002',:'now'::timestamp + interval '29 days'),
 ('refresh-u9-A','00000000-0000-4000-8000-000000000009',:'now'::timestamp + interval '29 days')
) AS t(raw, uid, exp);

INSERT INTO "OAuthLoginCode" (id, code, "userId", "expiresAt", "createdAt")
SELECT '00000000-0000-4000-8000-0000000060' || lpad((row_number() OVER ())::text, 2, '0'), encode(sha256(convert_to(raw, 'UTF8')), 'hex'), uid, exp, :'now'::timestamp
FROM (VALUES
 ('oauth-code-valid','00000000-0000-4000-8000-000000000005',:'now'::timestamp + interval '1 hour'),
 ('oauth-code-expired','00000000-0000-4000-8000-000000000005',:'now'::timestamp - interval '1 hour'),
 ('oauth-code-suspended','00000000-0000-4000-8000-000000000007',:'now'::timestamp + interval '1 hour')
) AS t(raw, uid, exp);

INSERT INTO "PasswordResetToken" (id, token, "userId", "expiresAt", used, "createdAt")
SELECT '00000000-0000-4000-8000-0000000070' || lpad((row_number() OVER ())::text, 2, '0'), encode(sha256(convert_to(raw, 'UTF8')), 'hex'), uid, exp, used, :'now'::timestamp
FROM (VALUES
 ('reset-valid','00000000-0000-4000-8000-000000000009',:'now'::timestamp + interval '1 hour',false),
 ('reset-used','00000000-0000-4000-8000-000000000009',:'now'::timestamp + interval '1 hour',true),
 ('reset-expired','00000000-0000-4000-8000-000000000009',:'now'::timestamp - interval '1 hour',false)
) AS t(raw, uid, exp, used);
