package us.dateplanner.admin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.testcontainers.DockerClientFactory;
import org.testcontainers.containers.PostgreSQLContainer;
import us.dateplanner.common.ApiException;
import us.dateplanner.security.AuthenticatedUser;

/**
 * Runs the real admin SQL (quoted Prisma identifiers, enum cast, jsonb, timestamps) against PostgreSQL.
 * Uses TEST_DATABASE_URL if set, else Testcontainers; skipped when neither is available.
 */
@SpringBootTest(properties = {
    "app.jwt.secret=test-secret-test-secret-test-secret-123456",
    // never reach real external services, whatever the developer's shell exports
    "app.openrouter-api-key=",
    "app.aws.region=",
    "app.sentry.auth-token=",
    "app.ga4.property-id=",
})
@EnabledIf("dbAvailable")
class AdminQueriesIT {

    private static final String EXTERNAL_URL = System.getenv("TEST_DATABASE_URL");

    static boolean dbAvailable() {
        return EXTERNAL_URL != null || DockerClientFactory.instance().isDockerAvailable();
    }

    @DynamicPropertySource
    static void datasource(DynamicPropertyRegistry registry) {
        if (EXTERNAL_URL != null) {
            registry.add("spring.datasource.url", () -> EXTERNAL_URL);
            registry.add("spring.datasource.username", () -> System.getenv().getOrDefault("TEST_DATABASE_USER", "postgres"));
            registry.add("spring.datasource.password", () -> System.getenv().getOrDefault("TEST_DATABASE_PASSWORD", ""));
            return;
        }
        PostgreSQLContainer<?> container = new PostgreSQLContainer<>("postgres:16-alpine");
        container.start();
        registry.add("spring.datasource.url", container::getJdbcUrl);
        registry.add("spring.datasource.username", container::getUsername);
        registry.add("spring.datasource.password", container::getPassword);
    }

    @MockitoBean CloudWatchLogsGateway cloudWatch;
    @MockitoBean CostExplorerGateway costExplorer;
    @MockitoBean SentryClient sentry;
    @MockitoBean OpenRouterUsageClient openRouter;
    @MockitoBean Ga4Gateway ga4;

    @Autowired AdminService admin;
    @Autowired OpsService ops;
    @Autowired AdminRepository repo;
    @Autowired JdbcTemplate jdbc;

    private static String id() {
        return UUID.randomUUID().toString();
    }

    private String user(String tag, String role, boolean suspended, String googleId) {
        String id = id();
        jdbc.update("INSERT INTO \"User\" (\"id\", \"email\", \"password\", \"nickname\", \"role\", \"isSuspended\", \"googleId\")"
                + " VALUES (?, ?, 'secret-hash', ?, CAST(? AS \"Role\"), ?, ?)",
                id, tag + "-" + id + "@example.com", tag, role, suspended, googleId);
        return id;
    }

    private String subscription(String userId, String status) {
        String id = id();
        jdbc.update("INSERT INTO \"Subscription\" (\"id\", \"userId\", \"status\", \"updatedAt\") VALUES (?, ?, ?, now())", id, userId, status);
        return id;
    }

    private void payment(String userId, String subId, String status, String raw) {
        jdbc.update("INSERT INTO \"Payment\" (\"id\", \"userId\", \"subscriptionId\", \"orderId\", \"amount\", \"method\", \"status\", \"failReason\", \"rawResponse\", \"updatedAt\")"
                + " VALUES (?, ?, ?, ?, 3900, 'card', ?, ?, CAST(? AS jsonb), now())",
                id(), userId, subId, "order-" + id(), status, "FAILED".equals(status) ? "limit" : null, raw);
    }

    private String workspace(String ownerId) {
        String id = id();
        jdbc.update("INSERT INTO \"Workspace\" (\"id\", \"ownerId\", \"updatedAt\") VALUES (?, ?, now())", id, ownerId);
        jdbc.update("INSERT INTO \"WorkspaceMember\" (\"id\", \"workspaceId\", \"userId\", \"role\") VALUES (?, ?, ?, 'owner')", id(), id, ownerId);
        return id;
    }

    private String plan(String userId, String workspaceId, String raw) {
        String id = id();
        jdbc.update("INSERT INTO \"Plan\" (\"id\", \"userId\", \"workspaceId\", \"rawInput\", \"mode\", \"updatedAt\") VALUES (?, ?, ?, ?, 'date', now())",
                id, userId, workspaceId, raw);
        jdbc.update("INSERT INTO \"PlanItem\" (\"id\", \"planId\", \"order\", \"name\", \"lat\", \"lng\", \"type\", \"time\") VALUES (?, ?, 1, 'cafe', 37.5, 127.0, 'cafe', '10:00')",
                id(), id);
        return id;
    }

    private static AuthenticatedUser requester(String id) {
        return new AuthenticatedUser(id, id + "@x.com", "n", "ADMIN", false);
    }

    @Test
    @SuppressWarnings("unchecked")
    void 사용자_목록은_필터_페이징_구독_count를_반환하고_password는_노출하지_않는다() {
        String tag = "lst" + UUID.randomUUID().toString().substring(0, 8);
        String u1 = user(tag, "USER", false, "g-" + tag);
        String u2 = user(tag, "USER", false, null);
        subscription(u1, "active");
        String sub2 = subscription(u2, "inactive");
        payment(u1, subscription(user(tag + "x", "USER", false, null), "grace"), "FAILED", "{\"a\":1}");

        Map<String, Object> google = admin.listUsers(new AdminService.UserListFilters(tag.toUpperCase(), "google", null, null, 1, 20));
        List<Map<String, Object>> items = (List<Map<String, Object>>) google.get("items");
        assertThat(items).hasSize(1);
        Map<String, Object> row = items.get(0);
        assertThat(row.get("id")).isEqualTo(u1);
        assertThat(row.get("role")).isEqualTo("USER");
        assertThat((Map<String, Object>) row.get("subscription")).containsEntry("status", "active");
        assertThat((Map<String, Object>) row.get("_count")).containsEntry("plans", 0L).containsEntry("payments", 1L).containsEntry("notifications", 0L);
        assertThat(row).doesNotContainKey("password").doesNotContainKey("plansCount");
        assertThat(row.get("createdAt")).isInstanceOf(Instant.class);
        assertThat(google).containsEntry("total", 1L).containsEntry("totalPages", 1L);

        Map<String, Object> local = admin.listUsers(new AdminService.UserListFilters(tag, "local", false, "inactive", 1, 20));
        assertThat(((List<Map<String, Object>>) local.get("items")).get(0)).containsEntry("id", u2);
        assertThat(sub2).isNotBlank();

        Map<String, Object> paged = admin.listUsers(new AdminService.UserListFilters(tag, null, null, null, 2, 2));
        assertThat(paged).containsEntry("total", 3L).containsEntry("page", 2).containsEntry("limit", 2).containsEntry("totalPages", 2L);
        assertThat((List<?>) paged.get("items")).hasSize(1);
    }

    @Test
    @SuppressWarnings("unchecked")
    void 사용자_상세는_중첩_관계를_포함하고_password를_제거한다() {
        String owner = user("own", "USER", false, null);
        String ws = workspace(owner);
        String subId = subscription(owner, "active");
        payment(owner, subId, "DONE", "{\"k\":[1,2]}");
        jdbc.update("UPDATE \"Payment\" SET \"paymentKey\" = 'tgen_abcdefghijklmnop123456' WHERE \"userId\" = ?", owner);
        plan(owner, ws, "홍대");
        jdbc.update("INSERT INTO \"WorkspaceInvite\" (\"id\", \"workspaceId\", \"inviterId\", \"email\", \"token\", \"expiresAt\") VALUES (?, ?, ?, 'i@x.com', ?, now() + interval '1 day')",
                id(), ws, owner, id());

        Map<String, Object> detail = admin.getUser(owner);

        assertThat(detail).doesNotContainKey("password").containsEntry("role", "USER");
        Map<String, Object> sub = (Map<String, Object>) detail.get("subscription");
        assertThat((List<Map<String, Object>>) sub.get("payments")).hasSize(1);
        List<Map<String, Object>> payments = (List<Map<String, Object>>) detail.get("payments");
        // column whitelist: no rawResponse, paymentKey cut to its last 6 characters
        assertThat(payments.get(0)).doesNotContainKey("rawResponse").containsEntry("paymentKey", "…123456");
        assertThat(((List<Map<String, Object>>) sub.get("payments")).get(0)).doesNotContainKey("rawResponse");
        assertThat(detail).doesNotContainKeys("password", "inAppNotificationsEnabled", "emailNotificationsEnabled");
        List<Map<String, Object>> plans = (List<Map<String, Object>>) detail.get("plans");
        assertThat(plans).hasSize(1);
        assertThat((List<?>) plans.get(0).get("items")).hasSize(1);
        assertThat((Map<String, Object>) plans.get(0).get("workspace")).containsEntry("id", ws);
        List<Map<String, Object>> owned = (List<Map<String, Object>>) detail.get("ownedWorkspaces");
        assertThat(owned).hasSize(1);
        assertThat((List<?>) owned.get(0).get("members")).hasSize(1);
        assertThat(((Map<String, Object>) ((List<Map<String, Object>>) owned.get(0).get("members")).get(0).get("user"))).containsKeys("id", "email", "role", "adminReadOnly");
        assertThat((List<Map<String, Object>>) owned.get(0).get("invites")).singleElement().satisfies(i -> assertThat(i).containsKeys("id", "email", "status", "expiresAt", "createdAt"));
        assertThat((List<?>) owned.get(0).get("plans")).hasSize(1);
        Map<String, Object> membership = (Map<String, Object>) detail.get("workspaceMembership");
        Map<String, Object> w = (Map<String, Object>) membership.get("workspace");
        assertThat((Map<String, Object>) w.get("owner")).containsEntry("id", owner);
        assertThat((List<?>) w.get("members")).hasSize(1);

        assertThatThrownBy(() -> admin.getUser("missing")).isInstanceOf(ApiException.class);
    }

    @Test
    void role_정지_규칙은_실제_DB의_활성_관리자_수로_동작한다() {
        // Other tests in this class never create ADMIN rows, so these are the only admins.
        String a1 = user("adm", "ADMIN", false, null);
        String target = user("adm", "USER", false, null);
        String requesterId = a1;

        assertThat(admin.updateUserRole(target, "ADMIN", requester(requesterId))).containsEntry("role", "ADMIN").containsEntry("isSuspended", false);
        // now 2 active admins: demoting target works, then a1 is last
        assertThat(admin.updateUserRole(target, "USER", requester(requesterId))).containsEntry("role", "USER");
        String onlyOther = user("adm", "USER", false, null);
        jdbc.update("UPDATE \"User\" SET \"role\" = 'ADMIN' WHERE \"id\" = ?", onlyOther);
        jdbc.update("UPDATE \"User\" SET \"isSuspended\" = TRUE WHERE \"id\" = ?", onlyOther);
        // a1 is the only ACTIVE admin besides suspended 'onlyOther': demoting/suspending a1 by someone else is blocked
        String actor = user("act", "USER", false, null);
        assertThatThrownBy(() -> admin.updateUserRole(a1, "USER", requester(actor)))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.getMessage()).isEqualTo("마지막 관리자 계정은 강등할 수 없습니다."));
        assertThatThrownBy(() -> admin.suspendUser(a1, true, requester(actor)))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.getMessage()).isEqualTo("마지막 관리자 계정은 정지할 수 없습니다."));
        // suspended admin can be demoted
        assertThat(admin.updateUserRole(onlyOther, "USER", requester(actor))).containsEntry("role", "USER");
        // normal suspend/unsuspend round trip
        assertThat(admin.suspendUser(target, true, requester(actor))).containsEntry("isSuspended", true);
        assertThat(admin.suspendUser(target, false, requester(actor))).containsEntry("isSuspended", false);
        assertThatThrownBy(() -> admin.suspendUser("missing", true, requester(actor)))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.getMessage()).isEqualTo("사용자를 찾을 수 없습니다."));
        // restore so the DB has no leftover admins that would affect other tests
        jdbc.update("UPDATE \"User\" SET \"role\" = 'USER' WHERE \"id\" = ?", a1);
    }

    @Test
    @SuppressWarnings("unchecked")
    void 빌링_플랜_워크스페이스_개요의_키와_조인() {
        String u = user("bil", "USER", false, null);
        String sub = subscription(u, "active");
        payment(u, sub, "FAILED", "{}");
        String ws = workspace(u);
        plan(u, ws, "신촌");
        plan(u, null, "개인");

        Map<String, Object> billing = admin.getBillingOverview();
        assertThat((Map<String, Long>) billing.get("statusCounts")).containsKey("active");
        assertThat((List<Map<String, Object>>) billing.get("subscriptions")).anySatisfy(s ->
                assertThat((Map<String, Object>) s.get("user")).containsEntry("id", u));
        assertThat((List<Map<String, Object>>) billing.get("failedPayments")).anySatisfy(p -> {
            assertThat(p).containsEntry("status", "FAILED").containsEntry("userId", u);
            assertThat((Map<String, Object>) p.get("user")).containsEntry("id", u);
        });
        assertThat((List<?>) billing.get("payments")).isNotEmpty();

        Map<String, Object> plans = admin.getPlansOverview();
        assertThat((Map<String, Object>) plans.get("timeline")).containsKeys("daily", "weekly", "monthly");
        List<Map<String, Object>> planRows = (List<Map<String, Object>>) plans.get("plans");
        assertThat(planRows).filteredOn(p -> "신촌".equals(p.get("rawInput"))).singleElement().satisfies(p -> {
            assertThat(p).containsKeys("id", "rawInput", "mode", "summary", "createdAt", "updatedAt", "user", "workspace")
                    .doesNotContainKeys("userId", "workspaceId");
            Map<String, Object> w = (Map<String, Object>) p.get("workspace");
            assertThat(w).containsKeys("id", "name", "ownerId", "createdAt", "updatedAt", "owner", "_count");
            assertThat((Map<String, Object>) w.get("_count")).containsOnlyKeys("members").containsEntry("members", 1L);
        });
        assertThat(planRows).filteredOn(p -> "개인".equals(p.get("rawInput"))).singleElement()
                .satisfies(p -> assertThat(p.get("workspace")).isNull());
        assertThat((List<Map<String, Object>>) plans.get("workspaces")).anySatisfy(w ->
                assertThat((Map<String, Object>) w.get("_count")).containsOnlyKeys("members", "plans", "invites").containsEntry("plans", 1L));

        Map<String, Object> list = admin.listPlans(1, 1);
        assertThat((List<?>) list.get("items")).hasSize(1);
        assertThat((Long) list.get("total")).isGreaterThanOrEqualTo(2L);
        Map<String, Object> wsList = admin.listWorkspaces(1, 100);
        assertThat((List<Map<String, Object>>) wsList.get("items")).anySatisfy(w -> assertThat(w).containsEntry("id", ws));
    }

    @Test
    void 의심_사용자는_24시간_100건_초과만_조회() {
        String u = user("sus", "USER", false, null);
        jdbc.update("INSERT INTO \"Plan\" (\"id\", \"userId\", \"rawInput\", \"mode\", \"updatedAt\")"
                + " SELECT gen_random_uuid()::text, ?, 'x', 'date', now() FROM generate_series(1, 101)", u);
        List<AdminRepository.PlanCount> groups = repo.planCountsSince(Instant.now().minus(1, ChronoUnit.DAYS), 100);
        assertThat(groups).anySatisfy(g -> {
            assertThat(g.userId()).isEqualTo(u);
            assertThat(g.count()).isEqualTo(101);
        });
    }

    @Test
    @SuppressWarnings("unchecked")
    void api_usage_집계와_로그_fallback_cost_fallback() {
        String u = "usage-" + id();
        insertUsage(u, "/plan/generate", "UA-find-me", 0.05, LocalDateTime.now(ZoneOffset.UTC).minusDays(1));
        insertUsage(u, "/auth/login", "UA", 0.01, LocalDateTime.now(ZoneOffset.UTC).minusDays(1));
        insertUsage(u, "/plan/old", "UA", 9.0, LocalDateTime.now(ZoneOffset.UTC).minusDays(40));

        Map<String, Object> overview = ops.getApiUsageOverview();
        Map<String, Map<String, Object>> byDay = (Map<String, Map<String, Object>>) overview.get("totalsByDay");
        assertThat(byDay.values().stream().mapToLong(v -> ((Number) v.get("count")).longValue()).sum()).isGreaterThanOrEqualTo(2);
        List<Map<String, Object>> top = (List<Map<String, Object>>) overview.get("topUsers");
        assertThat(top).anySatisfy(t -> {
            assertThat(t).containsEntry("userId", u);
            assertThat((Map<String, Object>) t.get("_count")).containsEntry("_all", 2L);
            assertThat(((Number) ((Map<String, Object>) t.get("_sum")).get("cost")).doubleValue()).isEqualTo(0.06, org.assertj.core.data.Offset.offset(1e-9));
        });
        assertThat(overview.get("openrouter")).isEqualTo(new OpsResponses.OpenRouter(false, null, null));

        OpsResponses.Logs logs = ops.getOpsLogs("backend", "ua-find");
        assertThat(logs.configured()).isFalse();
        assertThat(logs.lines()).singleElement().satisfies(l -> {
            assertThat(l.level()).isEqualTo("WARN");
            assertThat(l.message()).isEqualTo("[/plan/generate] UA-find-me");
            assertThat(((Map<String, Object>) l.raw())).containsKeys("id", "userId", "userAgent", "endpoint", "cost", "timestamp")
                    .doesNotContainKey("ipAddress");
        });

        OpsResponses.Cost cost = ops.getOpsCost(false);
        assertThat(cost.source()).isEqualTo("fallback");
        assertThat(cost.error()).isEqualTo("Cost Explorer가 설정되지 않았습니다.");
        assertThat(repo.sumApiUsageCost(Instant.now().minus(60, ChronoUnit.DAYS), Instant.now())).isGreaterThanOrEqualTo(9.06);
    }

    private void insertUsage(String userId, String endpoint, String ua, double cost, LocalDateTime at) {
        jdbc.update("INSERT INTO \"ApiUsage\" (\"id\", \"userId\", \"ipAddress\", \"userAgent\", \"endpoint\", \"cost\", \"timestamp\") VALUES (?, ?, '1.1.1.1', ?, ?, ?, ?)",
                id(), userId, ua, endpoint, cost, at);
    }

    @Test
    void summary는_실제_DB로_KPI를_계산한다() {
        String u = user("sum", "USER", false, null);
        payment(u, subscription(u, "active"), "FAILED", "{}");
        Map<String, Object> summary = admin.getSummary();
        @SuppressWarnings("unchecked")
        Map<String, Object> kpis = (Map<String, Object>) summary.get("kpis");
        assertThat(((Number) kpis.get("totalUsers")).longValue()).isGreaterThanOrEqualTo(1);
        assertThat(((Number) kpis.get("activeSubscriptions")).longValue()).isGreaterThanOrEqualTo(1);
        assertThat(((Number) kpis.get("mrr")).longValue()).isEqualTo(((Number) kpis.get("activeSubscriptions")).longValue() * 3900);
        assertThat(kpis).containsEntry("unresolvedSentryCount", 0).containsKey("monthlyAwsCost");
        assertThat((List<?>) summary.get("recentFailures")).isNotEmpty();
        assertThat((List<?>) summary.get("recentUsers")).hasSize(5);
    }
}
