package us.dateplanner.admin;

import java.time.Clock;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import us.dateplanner.common.ApiException;
import us.dateplanner.security.AuthenticatedUser;

/** Port of admin.service.ts (users / billing / plans / summary). Ops queries live in {@link OpsService}. */
@Service
public class AdminService {

    static final int DEFAULT_LIMIT = 20;
    static final int MAX_LIMIT = 100;
    static final int DEFAULT_MONTHLY_AMOUNT = 3900;

    public record UserListFilters(String search, String provider, Boolean emailVerified, String subscriptionStatus,
                                  Integer page, Integer limit) {}

    private final AdminRepository repo;
    private final OpsService ops;
    private final Environment env;
    private final Clock clock;

    @Autowired
    public AdminService(AdminRepository repo, OpsService ops, Environment env) {
        this(repo, ops, env, Clock.systemDefaultZone());
    }

    AdminService(AdminRepository repo, OpsService ops, Environment env, Clock clock) {
        this.repo = repo;
        this.ops = ops;
        this.env = env;
        this.clock = clock;
    }

    /** SUBSCRIPTION_MONTHLY_AMOUNT (default 3900), same rules as billing.config.ts. */
    int monthlyAmount() {
        String raw = env.getProperty("SUBSCRIPTION_MONTHLY_AMOUNT");
        raw = raw == null ? "" : raw.trim();
        if (raw.isEmpty()) {
            return DEFAULT_MONTHLY_AMOUNT;
        }
        try {
            double parsed = Double.parseDouble(raw);
            return Double.isFinite(parsed) && parsed > 0 ? (int) Math.round(parsed) : DEFAULT_MONTHLY_AMOUNT;
        } catch (NumberFormatException e) {
            return DEFAULT_MONTHLY_AMOUNT;
        }
    }

    private Instant startOfDay() {
        return clock.instant().atZone(clock.getZone()).toLocalDate().atStartOfDay(clock.getZone()).toInstant();
    }

    public Map<String, Object> getSummary() {
        Instant now = clock.instant();
        ZonedDateTime local = now.atZone(clock.getZone());
        Instant monthStart = local.withDayOfMonth(1).toLocalDate().atStartOfDay(clock.getZone()).toInstant();

        long totalUsers = repo.countUsers();
        long activeSubscriptions = repo.countActiveSubscriptions();
        long plansToday = repo.countPlansSince(startOfDay());
        List<Map<String, Object>> failures = repo.latestPayments("FAILED", 5, true);
        List<Map<String, Object>> recentUsers = repo.recentUsers(5);
        int unresolvedSentryCount = ops.getOpsSentry().totalCount();
        double awsCost = repo.sumApiUsageCost(monthStart, now);

        Map<String, Object> kpis = new LinkedHashMap<>();
        kpis.put("totalUsers", totalUsers);
        kpis.put("activeSubscriptions", activeSubscriptions);
        kpis.put("mrr", activeSubscriptions * (long) monthlyAmount());
        kpis.put("plansToday", plansToday);
        kpis.put("monthlyAwsCost", awsCost);
        kpis.put("unresolvedSentryCount", unresolvedSentryCount);

        List<Map<String, Object>> recentFailures = new ArrayList<>();
        for (Map<String, Object> p : failures) {
            Map<String, Object> m = new LinkedHashMap<>();
            for (String k : List.of("id", "orderId", "amount", "method", "status", "failReason", "createdAt", "user", "subscription")) {
                m.put(k, p.get(k));
            }
            recentFailures.add(m);
        }

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("kpis", kpis);
        out.put("recentFailures", recentFailures);
        out.put("recentUsers", recentUsers);
        return out;
    }

    public Map<String, Object> listUsers(UserListFilters filters) {
        int page = Math.max(1, filters.page() == null ? 1 : filters.page());
        int limit = Math.min(MAX_LIMIT, Math.max(1, filters.limit() == null ? DEFAULT_LIMIT : filters.limit()));
        String search = filters.search() == null ? null : filters.search().trim();
        AdminRepository.Page result = repo.listUsers(new AdminRepository.UserFilter(search, filters.provider(),
                filters.emailVerified(), filters.subscriptionStatus()), (page - 1) * limit, limit);
        return paged(result.items(), result.total(), page, limit);
    }

    public List<String> allUserIds() {
        return repo.allUserIds();
    }

    public Map<String, Object> getUser(String userId) {
        return repo.findUserDetail(userId).orElseThrow(() -> ApiException.notFound("사용자를 찾을 수 없습니다."));
    }

    @Transactional(isolation = Isolation.SERIALIZABLE)
    public Map<String, Object> updateUserRole(String userId, String role, AuthenticatedUser requester) {
        guardMutation(userId, requester);
        AdminRepository.UserState target = repo.findUserState(userId)
                .orElseThrow(() -> ApiException.notFound("사용자를 찾을 수 없습니다."));
        if ("ADMIN".equals(target.role()) && target.isSuspended()) {
            // suspended admins are not demotion targets; update goes through
        } else if ("ADMIN".equals(target.role()) && "USER".equals(role)) {
            if (repo.countActiveAdmins() <= 1) {
                throw ApiException.badRequest("마지막 관리자 계정은 강등할 수 없습니다.");
            }
        }
        return repo.updateRole(userId, role);
    }

    @Transactional(isolation = Isolation.SERIALIZABLE)
    public Map<String, Object> suspendUser(String userId, boolean suspended, AuthenticatedUser requester) {
        guardMutation(userId, requester);
        AdminRepository.UserState target = repo.findUserState(userId)
                .orElseThrow(() -> ApiException.notFound("사용자를 찾을 수 없습니다."));
        if ("ADMIN".equals(target.role()) && !target.isSuspended() && suspended) {
            if (repo.countActiveAdmins() <= 1) {
                throw ApiException.badRequest("마지막 관리자 계정은 정지할 수 없습니다.");
            }
        }
        return repo.updateSuspended(userId, suspended);
    }

    private static void guardMutation(String userId, AuthenticatedUser requester) {
        if (requester.adminReadOnly()) {
            throw ApiException.forbidden("읽기 전용 관리자 계정은 변경 작업을 수행할 수 없습니다.");
        }
        if (requester.userId().equals(userId)) {
            throw ApiException.badRequest("자기 자신은 변경할 수 없습니다.");
        }
    }

    public Map<String, Object> getBillingOverview() {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("statusCounts", repo.subscriptionStatusCounts());
        out.put("subscriptions", repo.latestSubscriptionsWithUser(100));
        out.put("payments", repo.latestPayments(null, 50, false));
        out.put("failedPayments", repo.latestPayments("FAILED", 25, false));
        return out;
    }

    public Map<String, Object> getPlansOverview() {
        List<Map<String, Object>> plans = repo.listPlans(0, 100);
        List<Map<String, Object>> workspaces = repo.listWorkspaces(0, 50);

        Instant now = clock.instant();
        List<AdminRepository.PlanCount> groups = repo.planCountsSince(now.minusSeconds(24 * 3600L), 100);
        Map<String, Map<String, Object>> users = repo.findUserBriefs(groups.stream().map(AdminRepository.PlanCount::userId).toList());
        List<Map<String, Object>> suspicious = new ArrayList<>();
        for (AdminRepository.PlanCount g : groups) {
            Map<String, Object> user = users.get(g.userId());
            if (user == null) {
                continue;
            }
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("userId", g.userId());
            m.put("count", g.count());
            m.put("user", user);
            suspicious.add(m);
        }

        Instant monthStart = now.atZone(clock.getZone()).withDayOfMonth(1).toLocalDate()
                .atStartOfDay(clock.getZone()).toInstant();
        Map<String, Object> timeline = new LinkedHashMap<>();
        timeline.put("daily", repo.countPlansSince(startOfDay()));
        timeline.put("weekly", repo.countPlansSince(now.minusSeconds(7 * 24 * 3600L)));
        timeline.put("monthly", repo.countPlansSince(monthStart));

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("timeline", timeline);
        out.put("suspiciousUsers", suspicious);
        out.put("workspaces", workspaces);
        out.put("plans", plans);
        return out;
    }

    public Map<String, Object> listPlans(int page, int limit) {
        return paged(repo.listPlans((page - 1) * limit, limit), repo.countPlans(), page, limit);
    }

    public Map<String, Object> listWorkspaces(int page, int limit) {
        return paged(repo.listWorkspaces((page - 1) * limit, limit), repo.countWorkspaces(), page, limit);
    }

    private static Map<String, Object> paged(List<Map<String, Object>> items, long total, int page, int limit) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("items", items);
        out.put("total", total);
        out.put("page", page);
        out.put("limit", limit);
        out.put("totalPages", Math.max(1, (long) Math.ceil((double) total / limit)));
        return out;
    }
}
