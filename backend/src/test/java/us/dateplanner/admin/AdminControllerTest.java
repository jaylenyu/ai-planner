package us.dateplanner.admin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import us.dateplanner.common.ApiException;
import us.dateplanner.common.GlobalExceptionHandler;
import us.dateplanner.config.AppProperties;
import us.dateplanner.config.WebConfig;
import us.dateplanner.entity.Role;
import us.dateplanner.entity.User;
import us.dateplanner.repository.UserRepository;
import us.dateplanner.security.AuthenticatedUser;
import us.dateplanner.security.JwtService;
import us.dateplanner.security.SecurityConfig;

/** HTTP contract of /api/admin/*: paths, 401/403, status codes, body keys, validation messages. */
@WebMvcTest(controllers = AdminController.class)
@Import({SecurityConfig.class, WebConfig.class, GlobalExceptionHandler.class, JwtService.class,
    DemoMasker.class, AdminDemoResponseAdvice.class})
@EnableConfigurationProperties(AppProperties.class)
@TestPropertySource(properties = {
    "app.jwt.secret=test-secret-test-secret-test-secret-123456",
    "app.jwt.expires-in=15m",
    "app.cors-origin=http://localhost:3000",
    "spring.jackson.deserialization.fail-on-unknown-properties=true",
})
class AdminControllerTest {

    @Autowired MockMvc mvc;
    @Autowired JwtService jwt;
    @MockitoBean UserRepository users;
    @MockitoBean JdbcTemplate jdbc;
    @MockitoBean AdminService adminService;
    @MockitoBean OpsService opsService;
    @MockitoBean Ga4Service ga4Service;

    private void stubUser(String id, Role role, boolean readOnly) {
        User u = new User();
        u.setId(id);
        u.setEmail(id + "@x.com");
        u.setNickname(id);
        u.setRole(role);
        u.setAdminReadOnly(readOnly);
        u.setIsSuspended(false);
        when(users.findById(id)).thenReturn(Optional.of(u));
    }

    @BeforeEach
    void stubUsers() {
        stubUser("admin", Role.ADMIN, false);
        stubUser("viewer", Role.ADMIN, true);
        stubUser("user", Role.USER, false);
    }

    private MockHttpServletRequestBuilder as(String id, String role, MockHttpServletRequestBuilder b) {
        return b.header("Authorization", "Bearer " + jwt.issueAccessToken(Map.of("email", id + "@x.com", "role", role), id))
                .contentType(MediaType.APPLICATION_JSON);
    }

    private MockHttpServletRequestBuilder admin(MockHttpServletRequestBuilder b) {
        return as("admin", "ADMIN", b);
    }

    private static final List<String> GET_PATHS = List.of(
            "/api/admin/summary", "/api/admin/users", "/api/admin/users/u1", "/api/admin/billing",
            "/api/admin/plans", "/api/admin/plans/list", "/api/admin/plans/workspaces", "/api/admin/ops/logs",
            "/api/admin/ops/cost", "/api/admin/ops/sentry", "/api/admin/ops/api-usage", "/api/admin/ops/ga4");

    @Test
    void 토큰이_없으면_모든_admin_GET은_401() throws Exception {
        for (String path : GET_PATHS) {
            mvc.perform(get(path)).andExpect(status().isUnauthorized()).andExpect(jsonPath("$.statusCode").value(401));
        }
        mvc.perform(patch("/api/admin/users/u1/role").contentType(MediaType.APPLICATION_JSON).content("{\"role\":\"ADMIN\"}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void 일반_사용자는_모든_admin_라우트가_403_관리자_권한_메시지() throws Exception {
        for (String path : GET_PATHS) {
            mvc.perform(as("user", "USER", get(path)))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.statusCode").value(403))
                    .andExpect(jsonPath("$.message").value("관리자 권한이 필요합니다."))
                    .andExpect(jsonPath("$.error").value("Forbidden"));
        }
        mvc.perform(as("user", "USER", patch("/api/admin/users/u1/suspend").content("{\"suspended\":true}")))
                .andExpect(status().isForbidden());
        verify(adminService, never()).suspendUser(any(), org.mockito.ArgumentMatchers.anyBoolean(), any());
    }

    @Test
    void summary와_ops_엔드포인트는_서비스_결과를_그대로_반환() throws Exception {
        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("kpis", Map.of("totalUsers", 1));
        summary.put("recentFailures", List.of());
        summary.put("recentUsers", List.of());
        when(adminService.getSummary()).thenReturn(summary);
        mvc.perform(admin(get("/api/admin/summary")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.kpis.totalUsers").value(1))
                .andExpect(jsonPath("$.recentFailures").isArray())
                .andExpect(jsonPath("$.recentUsers").isArray());

        when(opsService.getOpsSentry()).thenReturn(new OpsResponses.Sentry(false, false, "Sentry가 설정되지 않았습니다.", 0, List.of()));
        mvc.perform(admin(get("/api/admin/ops/sentry")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.configured").value(false))
                .andExpect(jsonPath("$.totalCount").value(0))
                .andExpect(jsonPath("$.issues").isArray());

        when(ga4Service.getOverview()).thenReturn(new OpsResponses.Ga4(true, true, null, new OpsResponses.Ga4Summary(1, 2, 0.5),
                List.of(), List.of(), List.of()));
        mvc.perform(admin(get("/api/admin/ops/ga4")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.summary.todayActiveUsers").value(1.0))
                .andExpect(jsonPath("$.error").doesNotExist())
                .andExpect(jsonPath("$.acquisition").isArray());

        when(opsService.getApiUsageOverview()).thenReturn(Map.of("totalsByDay", Map.of(), "topUsers", List.of(),
                "openrouter", new OpsResponses.OpenRouter(false, null, null)));
        mvc.perform(admin(get("/api/admin/ops/api-usage")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.openrouter.configured").value(false))
                .andExpect(jsonPath("$.openrouter.usage").value((Object) null));
    }

    @Test
    void ops_logs_cost_파라미터_전달() throws Exception {
        when(opsService.getOpsLogs(any(), any())).thenReturn(new OpsResponses.Logs(false, false, "fallback", "backend", "",
                "CloudWatch 로그가 설정되지 않았습니다.", List.of()));
        mvc.perform(admin(get("/api/admin/ops/logs"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.source").value("fallback")).andExpect(jsonPath("$.lines").isArray());
        verify(opsService).getOpsLogs("backend", null);
        mvc.perform(admin(get("/api/admin/ops/logs?container=frontend&search=err"))).andExpect(status().isOk());
        verify(opsService).getOpsLogs("frontend", "err");

        when(opsService.getOpsCost(false)).thenReturn(new OpsResponses.Cost(false, false, "fallback", "USD", 0, 0, 0,
                Map.of(), List.of(), "x"));
        mvc.perform(admin(get("/api/admin/ops/cost"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.byService").isMap()).andExpect(jsonPath("$.points").isArray());
        mvc.perform(admin(get("/api/admin/ops/cost?refresh=1"))).andExpect(status().isOk());
        mvc.perform(admin(get("/api/admin/ops/cost?refresh=true"))).andExpect(status().isOk());
        verify(opsService, org.mockito.Mockito.times(2)).getOpsCost(true);
    }

    @Test
    void users_쿼리_파싱은_NestJS_컨트롤러와_동일() throws Exception {
        when(adminService.listUsers(any())).thenReturn(Map.of("items", List.of(), "total", 0, "page", 1, "limit", 20, "totalPages", 1));
        mvc.perform(admin(get("/api/admin/users?search=kim&provider=google&emailVerified=true&subscriptionStatus=active&page=2&limit=5")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items").isArray())
                .andExpect(jsonPath("$.totalPages").value(1));
        mvc.perform(admin(get("/api/admin/users?page=abc&limit=0&emailVerified=yes"))).andExpect(status().isOk());

        ArgumentCaptor<AdminService.UserListFilters> cap = ArgumentCaptor.forClass(AdminService.UserListFilters.class);
        verify(adminService, org.mockito.Mockito.times(2)).listUsers(cap.capture());
        assertThat(cap.getAllValues().get(0)).isEqualTo(new AdminService.UserListFilters("kim", "google", true, "active", 2, 5));
        assertThat(cap.getAllValues().get(1)).isEqualTo(new AdminService.UserListFilters(null, null, false, null, null, null));
    }

    @Test
    void plans_list_page_limit_보정() throws Exception {
        when(adminService.listPlans(org.mockito.ArgumentMatchers.anyInt(), org.mockito.ArgumentMatchers.anyInt())).thenReturn(Map.of("items", List.of()));
        when(adminService.listWorkspaces(org.mockito.ArgumentMatchers.anyInt(), org.mockito.ArgumentMatchers.anyInt())).thenReturn(Map.of("items", List.of()));
        mvc.perform(admin(get("/api/admin/plans/list"))).andExpect(status().isOk());
        verify(adminService).listPlans(1, 10);
        mvc.perform(admin(get("/api/admin/plans/list?page=3&limit=500"))).andExpect(status().isOk());
        verify(adminService).listPlans(3, 100);
        mvc.perform(admin(get("/api/admin/plans/workspaces?page=-4&limit=0"))).andExpect(status().isOk());
        verify(adminService).listWorkspaces(1, 1);
        mvc.perform(admin(get("/api/admin/plans"))).andExpect(status().isOk());
        mvc.perform(admin(get("/api/admin/billing"))).andExpect(status().isOk());
    }

    @Test
    void 사용자_상세_404는_Nest_형식() throws Exception {
        when(adminService.getUser("nope")).thenThrow(ApiException.notFound("사용자를 찾을 수 없습니다."));
        mvc.perform(admin(get("/api/admin/users/nope")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.statusCode").value(404))
                .andExpect(jsonPath("$.message").value("사용자를 찾을 수 없습니다."))
                .andExpect(jsonPath("$.error").value("Not Found"));
    }

    @Test
    void role_변경은_200_현재_사용자_전달_검증실패는_400() throws Exception {
        when(adminService.updateUserRole(eq("u1"), eq("USER"), any(AuthenticatedUser.class)))
                .thenReturn(Map.of("id", "u1", "email", "e", "role", "USER", "adminReadOnly", false, "isSuspended", false));
        mvc.perform(admin(patch("/api/admin/users/u1/role").content("{\"role\":\"USER\"}")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.role").value("USER"))
                .andExpect(jsonPath("$.isSuspended").value(false));
        ArgumentCaptor<AuthenticatedUser> cap = ArgumentCaptor.forClass(AuthenticatedUser.class);
        verify(adminService).updateUserRole(eq("u1"), eq("USER"), cap.capture());
        assertThat(cap.getValue().userId()).isEqualTo("admin");

        mvc.perform(admin(patch("/api/admin/users/u1/role").content("{\"role\":\"ROOT\"}")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message[0]").value("role must be one of the following values: USER, ADMIN"))
                .andExpect(jsonPath("$.error").value("Bad Request"));
        mvc.perform(admin(patch("/api/admin/users/u1/role").content("{}")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message[0]").value("role must be one of the following values: USER, ADMIN"));
        mvc.perform(admin(patch("/api/admin/users/u1/role").content("{\"role\":\"USER\",\"x\":1}")))
                .andExpect(status().isBadRequest());
    }

    @Test
    void suspend는_본문_검증_및_서비스_예외_매핑() throws Exception {
        when(adminService.suspendUser(eq("u1"), eq(true), any(AuthenticatedUser.class))).thenReturn(Map.of("isSuspended", true));
        mvc.perform(admin(patch("/api/admin/users/u1/suspend").content("{\"suspended\":true}")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.isSuspended").value(true));
        mvc.perform(admin(patch("/api/admin/users/u1/suspend").content("{}")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message[0]").value("suspended must be a boolean value"));

        when(adminService.suspendUser(eq("u2"), eq(false), any(AuthenticatedUser.class)))
                .thenThrow(ApiException.forbidden("읽기 전용 관리자 계정은 변경 작업을 수행할 수 없습니다."));
        mvc.perform(as("viewer", "ADMIN", patch("/api/admin/users/u2/suspend").content("{\"suspended\":false}")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value("읽기 전용 관리자 계정은 변경 작업을 수행할 수 없습니다."))
                .andExpect(jsonPath("$.error").value("Forbidden"));
        ArgumentCaptor<AuthenticatedUser> cap = ArgumentCaptor.forClass(AuthenticatedUser.class);
        verify(adminService).suspendUser(eq("u2"), eq(false), cap.capture());
        assertThat(cap.getValue().adminReadOnly()).isTrue();
    }
}
