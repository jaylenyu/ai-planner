package us.dateplanner.admin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import us.dateplanner.common.GlobalExceptionHandler;
import us.dateplanner.config.AppProperties;
import us.dateplanner.config.WebConfig;
import us.dateplanner.entity.Role;
import us.dateplanner.entity.User;
import us.dateplanner.repository.UserRepository;
import us.dateplanner.security.JwtService;
import us.dateplanner.security.SecurityConfig;

/**
 * The public demo account (read-only ADMIN) must never receive raw personal data from /api/admin/**, while a
 * regular admin keeps getting the original values.
 */
@WebMvcTest(controllers = AdminController.class)
@Import({SecurityConfig.class, WebConfig.class, GlobalExceptionHandler.class, JwtService.class,
    DemoMasker.class, AdminDemoResponseAdvice.class})
@EnableConfigurationProperties(AppProperties.class)
@TestPropertySource(properties = {
    "app.jwt.secret=test-secret-test-secret-test-secret-123456",
    "app.jwt.expires-in=15m",
    "app.cors-origin=http://localhost:3000",
})
class AdminDemoMaskingTest {

    static final String EMAIL = "real.person@gmail.com";
    static final String PAYMENT_KEY = "tgen_20261201abcdefghijklmnopqrstuvwxyz0123";
    static final String RAW_USER_ID = "cmabc123realuserid00001";
    static final String ORDER_ID = "sub_cmabc123real_1764000000000";
    static final Pattern ANY_AT = Pattern.compile("([^\\s\"@]*)@");

    /** Keys that must not appear anywhere in a demo response. */
    static final Set<String> FORBIDDEN_KEYS = Set.of("paymentKey", "rawResponse", "ipAddress", "customerKey", "password");

    @Autowired MockMvc mvc;
    @Autowired JwtService jwt;
    @Autowired ObjectMapper mapper;
    @MockitoBean UserRepository users;
    @MockitoBean JdbcTemplate jdbc;
    @MockitoBean AdminService adminService;
    @MockitoBean OpsService opsService;
    @MockitoBean Ga4Service ga4Service;

    private void stubUser(String id, boolean readOnly) {
        User u = new User();
        u.setId(id);
        u.setEmail(id + "@x.com");
        u.setNickname(id);
        u.setRole(Role.ADMIN);
        u.setAdminReadOnly(readOnly);
        u.setIsSuspended(false);
        when(users.findById(id)).thenReturn(Optional.of(u));
    }

    private static Map<String, Object> userBrief() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", RAW_USER_ID);
        m.put("email", EMAIL);
        m.put("nickname", "지민이");
        m.put("role", "USER");
        m.put("adminReadOnly", false);
        return m;
    }

    private static Map<String, Object> payment() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", "pay1");
        m.put("userId", RAW_USER_ID);
        m.put("orderId", ORDER_ID);
        m.put("paymentKey", PAYMENT_KEY);
        m.put("amount", 3900);
        m.put("method", "TOSSPAY");
        m.put("status", "FAILED");
        m.put("failReason", "limit exceeded for " + EMAIL + " from 203.0.113.45");
        m.put("rawResponse", Map.of("card", Map.of("number", "1234-56**"), "paymentKey", PAYMENT_KEY));
        m.put("createdAt", Instant.parse("2026-12-01T00:00:00Z"));
        m.put("user", userBrief());
        return m;
    }

    private Map<String, Object> userDetail() {
        Map<String, Object> m = new LinkedHashMap<>(userBrief());
        m.put("googleId", "1048576000000000001");
        m.put("kakaoId", null);
        m.put("payments", List.of(payment()));
        Map<String, Object> ws = new LinkedHashMap<>();
        ws.put("id", "ws1");
        ws.put("name", "지민과 민수의 비밀 일정");
        ws.put("ownerId", RAW_USER_ID);
        ws.put("invites", List.of(Map.of("id", "inv1", "email", "partner@naver.com", "status", "pending")));
        m.put("ownedWorkspaces", List.of(ws));
        m.put("plans", List.of(Map.of("id", "p1", "rawInput", "서울 홍대에서 여자친구 생일 데이트 코스 추천해줘 제발",
                "userId", RAW_USER_ID)));
        return m;
    }

    @BeforeEach
    void stubs() {
        stubUser("admin", false);
        stubUser("demo", true);

        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("kpis", Map.of("totalUsers", 35, "monthlyAwsCost", 1.23));
        summary.put("recentFailures", List.of(payment()));
        summary.put("recentUsers", List.of(userBrief()));
        when(adminService.getSummary()).thenReturn(summary);
        when(adminService.listUsers(any())).thenReturn(Map.of("items", List.of(userDetail()), "total", 1, "page", 1,
                "limit", 20, "totalPages", 1));
        when(adminService.allUserIds()).thenReturn(List.of("other", RAW_USER_ID));
        when(adminService.getUser(RAW_USER_ID)).thenReturn(userDetail());
        when(adminService.getBillingOverview()).thenReturn(Map.of("statusCounts", Map.of("active", 3),
                "subscriptions", List.of(Map.of("id", "s1", "userId", RAW_USER_ID, "user", userBrief())),
                "payments", List.of(payment()), "failedPayments", List.of(payment())));
        when(adminService.getPlansOverview()).thenReturn(Map.of("timeline", Map.of("daily", 1),
                "suspiciousUsers", List.of(Map.of("userId", RAW_USER_ID, "count", 101, "user", userBrief())),
                "workspaces", List.of(), "plans", List.of()));
        when(adminService.listPlans(anyInt(), anyInt())).thenReturn(Map.of("items", List.of(
                Map.of("id", "p1", "user", userBrief(), "rawInput", "x"))));
        when(adminService.listWorkspaces(anyInt(), anyInt())).thenReturn(Map.of("items", List.of(
                Map.of("id", "ws1", "name", "우리집", "ownerId", RAW_USER_ID, "owner", userBrief()))));
        when(opsService.getOpsLogs(any(), any())).thenReturn(new OpsResponses.Logs(true, true, "cloudwatch", "backend",
                "", null, List.of(
                new OpsResponses.LogLine("2026-12-01T00:00:00Z", "INFO",
                        "login ok " + EMAIL + " ip=203.0.113.45 Authorization: Bearer abcdefghijklmnop token=zzzz1234 "
                                + "jwt eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiJ1MSJ9.c2lnbmF0dXJl order " + ORDER_ID, null),
                new OpsResponses.LogLine("2026-12-01T00:00:01Z", "WARN", "[/api/plan/generate] Mozilla/5.0",
                        Map.of("ipAddress", "203.0.113.45", "userId", RAW_USER_ID, "endpoint", "/api/plan/generate")))));
        when(opsService.getOpsCost(false)).thenReturn(new OpsResponses.Cost(true, true, "aws", "USD", 10, 5, 0.1,
                Map.of("Amazon EC2", 3.0), List.of(new OpsResponses.CostPoint("2026-12-01", 1.0)), null));
        when(opsService.getOpsSentry()).thenReturn(new OpsResponses.Sentry(true, true, null, 1, List.of(
                new OpsResponses.SentryIssue("123456", "NPE for " + EMAIL, 3, "a", "b", "https://sentry.io/x/123456"))));
        when(opsService.getApiUsageOverview()).thenReturn(Map.of("totalsByDay", Map.of("2026-12-01",
                Map.of("count", 3, "cost", 0.2)), "topUsers", List.of(Map.of("userId", RAW_USER_ID,
                "_count", Map.of("_all", 3))), "openrouter", new OpsResponses.OpenRouter(false, null, null)));
        when(ga4Service.getOverview()).thenReturn(new OpsResponses.Ga4(true, true, null,
                new OpsResponses.Ga4Summary(1, 2, 0.5), List.of(), List.of(new OpsResponses.Ga4TopPage("/", 5)),
                List.of()));
    }

    static final List<String> GET_PATHS = List.of(
            "/api/admin/summary", "/api/admin/users", "/api/admin/users/" + RAW_USER_ID, "/api/admin/billing",
            "/api/admin/plans", "/api/admin/plans/list", "/api/admin/plans/workspaces", "/api/admin/ops/logs",
            "/api/admin/ops/cost", "/api/admin/ops/sentry", "/api/admin/ops/api-usage", "/api/admin/ops/ga4");

    private String call(String user, String path) throws Exception {
        MvcResult r = mvc.perform(get(path).header("Authorization", "Bearer "
                        + jwt.issueAccessToken(Map.of("role", "ADMIN"), user)))
                .andExpect(status().isOk()).andReturn();
        return r.getResponse().getContentAsString();
    }

    /** Recursively collects violations: forbidden keys, unmasked emails and known raw values. */
    static List<String> violations(JsonNode node, String path) {
        List<String> out = new ArrayList<>();
        if (node.isObject()) {
            node.fields().forEachRemaining(e -> {
                if (FORBIDDEN_KEYS.contains(e.getKey())) {
                    out.add(path + "." + e.getKey() + " is a forbidden key");
                }
                out.addAll(violations(e.getValue(), path + "." + e.getKey()));
            });
        } else if (node.isArray()) {
            for (int i = 0; i < node.size(); i++) {
                out.addAll(violations(node.get(i), path + "[" + i + "]"));
            }
        } else if (node.isTextual()) {
            String s = node.asText();
            Matcher m = ANY_AT.matcher(s);
            while (m.find()) {
                if (!m.group(1).matches(".\\*\\*\\*")) {
                    out.add(path + " exposes email local part '" + m.group(1) + "'");
                }
            }
            for (String secret : List.of(PAYMENT_KEY, RAW_USER_ID, ORDER_ID, "203.0.113.45", "abcdefghijklmnop",
                    "zzzz1234", "eyJhbGciOiJIUzI1NiJ9", "1048576000000000001")) {
                if (s.contains(secret)) {
                    out.add(path + " contains raw value " + secret);
                }
            }
        }
        return out;
    }

    @Test
    void 검사_유틸이_원문을_실제로_잡아낸다() throws Exception {
        assertThat(violations(mapper.readTree("{\"a\":[{\"paymentKey\":\"x\"}],\"b\":\"jane@x.com\"}"), "$")).hasSize(2);
    }

    @Test
    void 공개_데모_토큰은_모든_admin_GET_응답에서_원문_개인정보가_없다() throws Exception {
        for (String path : GET_PATHS) {
            String body = call("demo", path);
            assertThat(violations(mapper.readTree(body), "$")).as(path + " -> " + body).isEmpty();
        }
    }

    @Test
    void 마스킹_결과는_UI에_필요한_형태를_유지한다() throws Exception {
        JsonNode detail = mapper.readTree(call("demo", "/api/admin/users/" + RAW_USER_ID));
        assertThat(detail.get("email").asText()).isEqualTo("r***@g***.com");
        assertThat(detail.get("nickname").asText()).isEqualTo("지***");
        assertThat(detail.get("id").asText()).startsWith("d_");
        assertThat(detail.get("googleId").asText()).isEqualTo("[masked]");
        assertThat(detail.get("kakaoId").isNull()).isTrue();
        assertThat(detail.get("ownedWorkspaces").get(0).get("name").asText()).isEqualTo("지***");
        assertThat(detail.get("ownedWorkspaces").get(0).get("invites").get(0).get("email").asText())
                .isEqualTo("p***@n***.com");
        assertThat(detail.get("plans").get(0).get("rawInput").asText()).hasSizeLessThanOrEqualTo(13);
        JsonNode pay = detail.get("payments").get(0);
        assertThat(pay.get("orderId").asText()).startsWith("d_");
        assertThat(pay.get("amount").asInt()).isEqualTo(3900);
        assertThat(pay.get("method").asText()).isEqualTo("TOSSPAY");

        // the same id masks to the same pseudonym everywhere, so rows can still be correlated
        assertThat(pay.get("userId").asText()).isEqualTo(detail.get("id").asText());

        JsonNode logs = mapper.readTree(call("demo", "/api/admin/ops/logs"));
        assertThat(logs.get("lines").get(0).get("message").asText())
                .contains("r***@g***.com", "203.0.x.x", "token=[masked]").doesNotContain("abcdefghijklmnop");

        // non-personal aggregates survive
        assertThat(mapper.readTree(call("demo", "/api/admin/summary")).at("/kpis/monthlyAwsCost").asDouble())
                .isEqualTo(1.23);
        assertThat(mapper.readTree(call("demo", "/api/admin/ops/cost")).get("byService").get("Amazon EC2").asDouble())
                .isEqualTo(3.0);
        assertThat(mapper.readTree(call("demo", "/api/admin/ops/sentry")).at("/issues/0/id").asText())
                .isEqualTo("123456");
    }

    @Test
    void 일반_ADMIN은_기존과_동일한_원문_응답을_받는다() throws Exception {
        JsonNode detail = mapper.readTree(call("admin", "/api/admin/users/" + RAW_USER_ID));
        assertThat(detail.get("email").asText()).isEqualTo(EMAIL);
        assertThat(detail.get("id").asText()).isEqualTo(RAW_USER_ID);
        assertThat(detail.get("nickname").asText()).isEqualTo("지민이");
        assertThat(detail.get("googleId").asText()).isEqualTo("1048576000000000001");
        JsonNode pay = detail.get("payments").get(0);
        assertThat(pay.get("orderId").asText()).isEqualTo(ORDER_ID);
        assertThat(pay.get("paymentKey").asText()).isEqualTo(PAYMENT_KEY);
        assertThat(pay.has("rawResponse")).isTrue();
        assertThat(mapper.readTree(call("admin", "/api/admin/ops/logs")).get("lines").get(0).get("message").asText())
                .contains(EMAIL, "203.0.113.45");
        assertThat(call("admin", "/api/admin/billing")).contains(EMAIL).contains(PAYMENT_KEY);
    }

    @Test
    void 데모_계정은_가명_ID로_사용자_상세를_조회하고_검색_파라미터는_무시된다() throws Exception {
        String pseudonym = mapper.readTree(call("demo", "/api/admin/users/" + RAW_USER_ID)).get("id").asText();
        // the UI only knows the pseudonym: the controller maps it back to the real row
        assertThat(mapper.readTree(call("demo", "/api/admin/users/" + pseudonym)).get("email").asText())
                .isEqualTo("r***@g***.com");

        call("demo", "/api/admin/users?search=real.person");
        ArgumentCaptor<AdminService.UserListFilters> cap = ArgumentCaptor.forClass(AdminService.UserListFilters.class);
        verify(adminService).listUsers(cap.capture());
        assertThat(cap.getValue().search()).isNull();
    }

    @Test
    void DemoMasker_문자열_규칙() {
        assertThat(DemoMasker.maskEmail("a@b.co")).isEqualTo("a***@b***.co");
        assertThat(DemoMasker.maskString("mail me: john.doe+tag@sub.example.co.kr!")).isEqualTo("mail me: j***@s***.kr!");
        assertThat(DemoMasker.maskString("password=hunter2&x=1")).isEqualTo("password=[masked]&x=1");
        assertThat(DemoMasker.maskString("정상 문장 plan 12 건")).isEqualTo("정상 문장 plan 12 건");
    }
}
