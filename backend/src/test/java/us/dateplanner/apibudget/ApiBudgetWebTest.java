package us.dateplanner.apibudget;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.matchesPattern;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;
import us.dateplanner.common.GlobalExceptionHandler;
import us.dateplanner.config.AppProperties;
import us.dateplanner.config.WebConfig;
import us.dateplanner.entity.ApiUsage;
import us.dateplanner.entity.Role;
import us.dateplanner.entity.User;
import us.dateplanner.health.HealthController;
import us.dateplanner.repository.ApiUsageRepository;
import us.dateplanner.repository.UserRepository;
import us.dateplanner.security.JwtService;
import us.dateplanner.security.SecurityConfig;

/** Interceptor behaviour + /api/budget/* contract, against a stand-in for the plan controller. */
@WebMvcTest(controllers = {ApiBudgetController.class, HealthController.class, ApiBudgetWebTest.PlanStandIn.class})
@Import({SecurityConfig.class, WebConfig.class, GlobalExceptionHandler.class, JwtService.class,
        ApiBudgetService.class, ApiBudgetWebConfig.class,
        ApiBudgetWebTest.PlanStandIn.class})
@EnableConfigurationProperties(AppProperties.class)
@TestPropertySource(properties = {
    "app.jwt.secret=test-secret-test-secret-test-secret-123456",
    "app.jwt.expires-in=15m",
    "app.cors-origin=http://localhost:3000",
    "app.daily-api-limit=3",
    "app.monthly-api-budget=1.5",
})
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
class ApiBudgetWebTest {

    @RestController
    static class PlanStandIn {
        @PostMapping("/plan/generate")
        Map<String, Object> generate() {
            return Map.of("ok", true);
        }

        @PostMapping("/plan/preview")
        Map<String, Object> preview() {
            return Map.of("ok", true);
        }

        @PostMapping("/plan/save")
        Map<String, Object> save() {
            return Map.of("ok", true);
        }

        @GetMapping("/plan/generate")
        Map<String, Object> generateGet() {
            return Map.of("ok", true);
        }
    }

    @Autowired MockMvc mvc;
    @Autowired JwtService jwt;
    @MockitoSpyBean ApiBudgetService spyBudget;
    @MockitoBean ApiUsageRepository usageRepo;
    @MockitoBean UserRepository users;
    @MockitoBean JdbcTemplate jdbc;

    @BeforeEach
    void stubUser() {
        User u = new User();
        u.setId("u1");
        u.setEmail("a@b.c");
        u.setNickname("nick");
        u.setRole(Role.USER);
        u.setIsSuspended(false);
        when(users.findById(anyString())).thenReturn(Optional.empty());
        when(users.findById("u1")).thenReturn(Optional.of(u));
        User u2 = new User();
        u2.setId("u2");
        u2.setEmail("b@b.c");
        u2.setNickname("nick2");
        u2.setRole(Role.USER);
        u2.setIsSuspended(false);
        when(users.findById("u2")).thenReturn(Optional.of(u2));
        User admin = new User();
        admin.setId("adm");
        admin.setEmail("adm@b.c");
        admin.setNickname("adm");
        admin.setRole(Role.ADMIN);
        admin.setIsSuspended(false);
        when(users.findById("adm")).thenReturn(Optional.of(admin));
    }

    String adminBearer() {
        return "Bearer " + jwt.issueAccessToken(Map.of("email", "adm@b.c", "role", "ADMIN"), "adm");
    }

    String bearer() {
        return bearer("u1");
    }

    String bearer(String userId) {
        return "Bearer " + jwt.issueAccessToken(Map.of("email", "a@b.c", "role", "USER"), userId);
    }

    static RequestPostProcessor from(String ip) {
        return r -> {
            r.setRemoteAddr(ip);
            return r;
        };
    }

    @Test
    void 허용된_요청에는_X_API_헤더가_붙는다() throws Exception {
        mvc.perform(post("/api/plan/generate").with(from("10.0.0.1")).header("Authorization", bearer()))
                .andExpect(status().isOk())
                .andExpect(header().string("X-API-Daily-Limit", "3"))
                .andExpect(header().string("X-API-Daily-Used", "0"))
                .andExpect(header().string("X-API-Daily-Reset",
                        matchesPattern("\\d{4}-\\d{2}-\\d{2}T00:00:00\\.000Z|\\d{4}-\\d{2}-\\d{2}T\\d{2}:00:00\\.000Z")))
                .andExpect(header().string("X-API-Monthly-Budget", "1.50"))
                .andExpect(header().string("X-API-Monthly-Used", "0.00"))
                .andExpect(header().string("X-API-Monthly-Remaining", "1.50"));

        // second call sees the first one counted (header reports the pre-increment value)
        mvc.perform(post("/api/plan/generate").with(from("10.0.0.1")).header("Authorization", bearer()))
                .andExpect(header().string("X-API-Daily-Used", "1"));
    }

    @Test
    void preview에도_적용되고_다른_경로_메서드에는_적용되지_않는다() throws Exception {
        mvc.perform(post("/api/plan/preview").with(from("10.0.0.2")).header("Authorization", bearer()))
                .andExpect(status().isOk())
                .andExpect(header().exists("X-API-Daily-Limit"));
        mvc.perform(post("/api/plan/save").with(from("10.0.0.2")).header("Authorization", bearer()))
                .andExpect(status().isOk())
                .andExpect(header().doesNotExist("X-API-Daily-Limit"));
        mvc.perform(get("/api/plan/generate").with(from("10.0.0.2")).header("Authorization", bearer()))
                .andExpect(status().isOk())
                .andExpect(header().doesNotExist("X-API-Daily-Limit"));
    }

    @Test
    void 일일_한도를_넘기면_429_원시_객체_본문() throws Exception {
        for (int i = 0; i < 3; i++) {
            mvc.perform(post("/api/plan/generate").with(from("10.0.0.3")).header("Authorization", bearer()))
                    .andExpect(status().isOk());
        }

        mvc.perform(post("/api/plan/generate").with(from("10.0.0.3")).header("Authorization", bearer()))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.message").value("Daily AI request limit reached"))
                .andExpect(jsonPath("$.limit").value(3))
                .andExpect(jsonPath("$.used").value(3))
                .andExpect(jsonPath("$.resetTime", matchesPattern("\\d{4}-\\d{2}-\\d{2}T.*\\.000Z")))
                .andExpect(jsonPath("$.statusCode").doesNotExist())
                .andExpect(jsonPath("$.error").doesNotExist())
                .andExpect(header().doesNotExist("X-API-Daily-Limit"));

        // the limit follows the user, not the IP: u1 is still blocked from another address ...
        mvc.perform(post("/api/plan/generate").with(from("10.0.0.4")).header("Authorization", bearer()))
                .andExpect(status().isTooManyRequests());
        // ... while another user, even on the exhausted IP, has an independent allowance
        mvc.perform(post("/api/plan/generate").with(from("10.0.0.3")).header("Authorization", bearer("u2")))
                .andExpect(status().isOk())
                .andExpect(header().string("X-API-Daily-Used", "0"));
    }

    @Test
    void 월_예산을_소진하면_503_원시_객체_본문() throws Exception {
        spyBudget.trackRequest("u1", "ip", "UA", 1.6);

        mvc.perform(post("/api/plan/generate").with(from("10.0.0.5")).header("Authorization", bearer()))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.message").value("Monthly API budget exhausted. Service will resume next month."))
                .andExpect(jsonPath("$.budget").value(1.5))
                .andExpect(jsonPath("$.used").value(1.6))
                .andExpect(jsonPath("$.remaining").value(0.0))
                .andExpect(jsonPath("$.statusCode").doesNotExist());
    }

    @Test
    void 예산_서비스가_예외를_던지면_fail_open으로_요청을_통과시킨다() throws Exception {
        doThrow(new IllegalStateException("boom")).when(spyBudget).checkMonthlyBudget();

        mvc.perform(post("/api/plan/generate").with(from("10.0.0.6")).header("Authorization", bearer()))
                .andExpect(status().isOk())
                .andExpect(header().doesNotExist("X-API-Monthly-Budget"));
    }

    @Test
    void DB가_죽어도_통과한다() throws Exception {
        when(usageRepo.countByEndpointAndTimestampGreaterThanEqual(anyString(), any()))
                .thenThrow(new org.springframework.dao.DataAccessResourceFailureException("down"));
        when(usageRepo.save(any())).thenThrow(new org.springframework.dao.DataAccessResourceFailureException("down"));

        mvc.perform(post("/api/plan/generate").with(from("10.0.0.7")).header("Authorization", bearer()))
                .andExpect(status().isOk())
                .andExpect(header().string("X-API-Daily-Used", "0"));
    }

    @Test
    void 로그인한_사용자는_userId로_기록된다() throws Exception {
        mvc.perform(post("/api/plan/generate").with(from("10.0.0.8")).header("Authorization", bearer())
                        .header("User-Agent", "jest"))
                .andExpect(status().isOk());

        ArgumentCaptor<ApiUsage> saved = ArgumentCaptor.forClass(ApiUsage.class);
        verify(usageRepo).save(saved.capture());
        assertThat(saved.getValue().getUserId()).isEqualTo("u1");
        assertThat(saved.getValue().getIpAddress()).isEqualTo("10.0.0.8");
        assertThat(saved.getValue().getUserAgent()).isEqualTo("jest");
        assertThat(saved.getValue().getEndpoint()).isEqualTo("daily-limit");
    }

    @Test
    void 인증_실패_요청은_예산을_소모하지_않는다() throws Exception {
        // Behaviour difference vs Nest (middleware ran before the guard): Spring Security answers first.
        mvc.perform(post("/api/plan/generate").with(from("10.0.0.9")))
                .andExpect(status().isUnauthorized());
        verify(usageRepo, never()).save(any());
    }

    @Test
    void budget_limits는_공개이고_daily는_500_고정() throws Exception {
        mvc.perform(get("/api/budget/limits"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.limits.daily").value(500))
                .andExpect(jsonPath("$.limits.monthlyBudget").value(1.5))
                .andExpect(jsonPath("$.message")
                        .value("Free tier: 500 AI requests per day, shared $1.50 monthly budget"));
    }

    @Test
    void budget_usage는_admin_전용이고_전체_통계를_준다() throws Exception {
        mvc.perform(get("/api/budget/usage")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/budget/usage").header("Authorization", bearer())).andExpect(status().isForbidden());

        when(usageRepo.countByEndpointAndTimestampGreaterThanEqual(anyString(), any())).thenReturn(5L);
        when(usageRepo.countByEndpoint("daily-limit")).thenReturn(50L);
        spyBudget.trackRequest("u1", "ip", "UA", 0.25);

        mvc.perform(get("/api/budget/usage").header("Authorization", adminBearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.daily.used").value(5))
                .andExpect(jsonPath("$.daily.limit").value(3))
                .andExpect(jsonPath("$.monthly.used").value(0.25))
                .andExpect(jsonPath("$.monthly.budget").value(1.5))
                .andExpect(jsonPath("$.monthly.remaining").value(1.25))
                .andExpect(jsonPath("$.totalRequests").value(50));
        verify(usageRepo, never()).countByUserIdAndEndpoint(anyString(), anyString());
    }

    @Test
    void health는_공개_응답에_예산_정보를_싣지_않는다() throws Exception {
        mvc.perform(get("/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.services.apiBudget").doesNotExist())
                .andExpect(jsonPath("$.apiBudget").doesNotExist());
    }
}
