package us.dateplanner.admin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.mock.env.MockEnvironment;
import us.dateplanner.common.ApiException;
import us.dateplanner.security.AuthenticatedUser;

class AdminServiceTest {

    static final Instant NOW = Instant.parse("2026-11-15T10:00:00Z");

    AdminRepository repo = mock(AdminRepository.class);
    OpsService ops = mock(OpsService.class);
    MockEnvironment env = new MockEnvironment();
    AdminService service;

    AuthenticatedUser admin = new AuthenticatedUser("admin-1", "a@x.com", "adm", "ADMIN", false);

    @BeforeEach
    void setUp() {
        service = new AdminService(repo, ops, env, Clock.fixed(NOW, ZoneOffset.UTC));
    }

    private static AdminRepository.UserState state(String role, boolean suspended) {
        return new AdminRepository.UserState("u1", role, false, suspended);
    }

    @Test
    void 읽기전용_관리자는_role_변경이_403() {
        AuthenticatedUser ro = new AuthenticatedUser("admin-1", "a@x.com", "adm", "ADMIN", true);
        assertThatThrownBy(() -> service.updateUserRole("u1", "ADMIN", ro))
                .isInstanceOfSatisfying(ApiException.class, e -> {
                    assertThat(e.getStatus()).isEqualTo(HttpStatus.FORBIDDEN);
                    assertThat(e.getMessage()).isEqualTo("읽기 전용 관리자 계정은 변경 작업을 수행할 수 없습니다.");
                });
        verify(repo, never()).updateRole(any(), any());
    }

    @Test
    void 자기_자신은_변경할_수_없다() {
        assertThatThrownBy(() -> service.suspendUser("admin-1", true, admin))
                .isInstanceOfSatisfying(ApiException.class, e -> {
                    assertThat(e.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST);
                    assertThat(e.getMessage()).isEqualTo("자기 자신은 변경할 수 없습니다.");
                });
    }

    @Test
    void 없는_사용자는_404() {
        when(repo.findUserState("zz")).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.updateUserRole("zz", "ADMIN", admin))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.getStatus()).isEqualTo(HttpStatus.NOT_FOUND));
    }

    @Test
    void 마지막_관리자는_강등_불가() {
        when(repo.findUserState("u1")).thenReturn(Optional.of(state("ADMIN", false)));
        when(repo.countActiveAdmins()).thenReturn(1L);
        assertThatThrownBy(() -> service.updateUserRole("u1", "USER", admin))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.getMessage()).isEqualTo("마지막 관리자 계정은 강등할 수 없습니다."));
        verify(repo, never()).updateRole(any(), any());
    }

    @Test
    void 관리자가_둘_이상이면_강등_가능() {
        when(repo.findUserState("u1")).thenReturn(Optional.of(state("ADMIN", false)));
        when(repo.countActiveAdmins()).thenReturn(2L);
        when(repo.updateRole("u1", "USER")).thenReturn(Map.of("id", "u1", "role", "USER"));
        assertThat(service.updateUserRole("u1", "USER", admin)).containsEntry("role", "USER");
    }

    @Test
    void 정지된_관리자는_마지막이어도_role_변경_가능() {
        when(repo.findUserState("u1")).thenReturn(Optional.of(state("ADMIN", true)));
        when(repo.updateRole("u1", "USER")).thenReturn(Map.of("id", "u1"));
        service.updateUserRole("u1", "USER", admin);
        verify(repo, never()).countActiveAdmins();
        verify(repo).updateRole("u1", "USER");
    }

    @Test
    void 일반_사용자를_ADMIN으로_올리면_관리자_수를_세지_않는다() {
        when(repo.findUserState("u1")).thenReturn(Optional.of(state("USER", false)));
        when(repo.updateRole("u1", "ADMIN")).thenReturn(Map.of("id", "u1"));
        service.updateUserRole("u1", "ADMIN", admin);
        verify(repo, never()).countActiveAdmins();
    }

    @Test
    void 마지막_활성_관리자는_정지_불가_해제는_가능() {
        when(repo.findUserState("u1")).thenReturn(Optional.of(state("ADMIN", false)));
        when(repo.countActiveAdmins()).thenReturn(1L);
        assertThatThrownBy(() -> service.suspendUser("u1", true, admin))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.getMessage()).isEqualTo("마지막 관리자 계정은 정지할 수 없습니다."));

        when(repo.findUserState("u1")).thenReturn(Optional.of(state("ADMIN", true)));
        when(repo.updateSuspended("u1", false)).thenReturn(Map.of("isSuspended", false));
        assertThat(service.suspendUser("u1", false, admin)).containsEntry("isSuspended", false);
    }

    @Test
    void 일반_사용자_정지() {
        when(repo.findUserState("u1")).thenReturn(Optional.of(state("USER", false)));
        when(repo.updateSuspended("u1", true)).thenReturn(Map.of("isSuspended", true));
        assertThat(service.suspendUser("u1", true, admin)).containsEntry("isSuspended", true);
    }

    @Test
    void 사용자_목록은_page_limit_보정과_totalPages를_계산한다() {
        when(repo.listUsers(any(), eq(0), eq(100))).thenReturn(new AdminRepository.Page(List.of(), 0));
        Map<String, Object> res = service.listUsers(new AdminService.UserListFilters(" kim ", null, null, null, -3, 5000));
        assertThat(res).containsEntry("page", 1).containsEntry("limit", 100).containsEntry("total", 0L).containsEntry("totalPages", 1L);
        verify(repo).listUsers(eq(new AdminRepository.UserFilter("kim", null, null, null)), eq(0), eq(100));
    }

    @Test
    void 사용자_목록_기본값은_page1_limit20_offset계산() {
        when(repo.listUsers(any(), eq(40), eq(20))).thenReturn(new AdminRepository.Page(List.of(), 45));
        Map<String, Object> res = service.listUsers(new AdminService.UserListFilters(null, null, null, null, 3, null));
        assertThat(res).containsEntry("limit", 20).containsEntry("totalPages", 3L);
    }

    @Test
    void 사용자_상세가_없으면_404() {
        when(repo.findUserDetail("x")).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.getUser("x"))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.getMessage()).isEqualTo("사용자를 찾을 수 없습니다."));
    }

    @Test
    void summary는_KPI와_mrr_기본_3900을_계산한다() {
        when(repo.countUsers()).thenReturn(10L);
        when(repo.countActiveSubscriptions()).thenReturn(3L);
        when(repo.countPlansSince(any())).thenReturn(4L);
        when(repo.latestPayments("FAILED", 5, true)).thenReturn(List.of(Map.of(
                "id", "p1", "orderId", "o1", "amount", 3900, "method", "card", "status", "FAILED",
                "createdAt", NOW, "userId", "u1", "user", Map.of("id", "u1"), "subscription", Map.of("id", "s1"))));
        when(repo.recentUsers(5)).thenReturn(List.of());
        when(repo.sumApiUsageCost(any(), any())).thenReturn(1.25);
        when(ops.getOpsSentry()).thenReturn(new OpsResponses.Sentry(true, true, null, 7, List.of()));

        Map<String, Object> res = service.getSummary();

        @SuppressWarnings("unchecked")
        Map<String, Object> kpis = (Map<String, Object>) res.get("kpis");
        assertThat(kpis).containsEntry("totalUsers", 10L).containsEntry("activeSubscriptions", 3L)
                .containsEntry("mrr", 3L * 3900).containsEntry("plansToday", 4L)
                .containsEntry("monthlyAwsCost", 1.25).containsEntry("unresolvedSentryCount", 7);
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> failures = (List<Map<String, Object>>) res.get("recentFailures");
        assertThat(failures.get(0)).containsKeys("id", "orderId", "amount", "method", "status", "failReason", "createdAt", "user", "subscription")
                .doesNotContainKey("userId");
        verify(repo).sumApiUsageCost(Instant.parse("2026-11-01T00:00:00Z"), NOW);
    }

    @Test
    void monthlyAmount는_환경변수_override와_잘못된_값_fallback() {
        env.setProperty("SUBSCRIPTION_MONTHLY_AMOUNT", "5000.4");
        assertThat(service.monthlyAmount()).isEqualTo(5000);
        env.setProperty("SUBSCRIPTION_MONTHLY_AMOUNT", "-1");
        assertThat(service.monthlyAmount()).isEqualTo(3900);
        env.setProperty("SUBSCRIPTION_MONTHLY_AMOUNT", "abc");
        assertThat(service.monthlyAmount()).isEqualTo(3900);
    }

    @Test
    void plans_overview는_의심_사용자_중_사용자_조회_실패는_제외한다() {
        when(repo.listPlans(0, 100)).thenReturn(List.of());
        when(repo.listWorkspaces(0, 50)).thenReturn(List.of());
        when(repo.planCountsSince(any(), eq(100))).thenReturn(List.of(
                new AdminRepository.PlanCount("u1", 150), new AdminRepository.PlanCount("gone", 120)));
        when(repo.findUserBriefs(any())).thenReturn(Map.of("u1", Map.of("id", "u1")));
        when(repo.countPlansSince(any())).thenReturn(1L, 2L, 3L);

        Map<String, Object> res = service.getPlansOverview();

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> suspicious = (List<Map<String, Object>>) res.get("suspiciousUsers");
        assertThat(suspicious).hasSize(1);
        assertThat(suspicious.get(0)).containsEntry("userId", "u1").containsEntry("count", 150L);
        assertThat(res).containsKeys("timeline", "workspaces", "plans");
        verify(repo).planCountsSince(NOW.minusSeconds(86400), 100);
    }

    @Test
    void plans_list_페이지네이션() {
        when(repo.listPlans(10, 10)).thenReturn(List.of());
        when(repo.countPlans()).thenReturn(21L);
        Map<String, Object> res = service.listPlans(2, 10);
        assertThat(res).containsEntry("page", 2).containsEntry("limit", 10).containsEntry("total", 21L).containsEntry("totalPages", 3L);
        verify(repo, never()).listWorkspaces(anyInt(), anyInt());
    }
}
