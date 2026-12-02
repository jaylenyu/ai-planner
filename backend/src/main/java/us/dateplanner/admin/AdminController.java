package us.dateplanner.admin;

import jakarta.validation.Valid;
import java.util.Map;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import us.dateplanner.admin.AdminDtos.SuspendUserRequest;
import us.dateplanner.admin.AdminDtos.UpdateRoleRequest;
import us.dateplanner.security.AuthenticatedUser;

/** Access control (JWT + role ADMIN => 401/403) is enforced for /api/admin/** in SecurityConfig. */
@RestController
@RequestMapping("/admin")
public class AdminController {

    private final AdminService adminService;
    private final OpsService opsService;
    private final Ga4Service ga4Service;

    private final DemoMasker demoMasker;

    public AdminController(AdminService adminService, OpsService opsService, Ga4Service ga4Service,
                           DemoMasker demoMasker) {
        this.demoMasker = demoMasker;
        this.adminService = adminService;
        this.opsService = opsService;
        this.ga4Service = ga4Service;
    }

    /** JS Number(x): undefined/NaN -> null, otherwise the numeric value. */
    private static Double jsNumber(String s) {
        if (s == null) {
            return null;
        }
        String t = s.trim();
        if (t.isEmpty()) {
            return 0.0;
        }
        try {
            double d = Double.parseDouble(t);
            return Double.isFinite(d) ? d : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static int clampPage(String page) {
        Double n = jsNumber(page);
        return (int) Math.max(1, n == null ? 1 : Math.floor(n));
    }

    private static int clampLimit(String limit) {
        Double n = jsNumber(limit);
        return (int) Math.min(100, Math.max(1, n == null ? 10 : Math.floor(n)));
    }

    @GetMapping("/summary")
    public Map<String, Object> summary() {
        return adminService.getSummary();
    }

    @GetMapping("/users")
    public Map<String, Object> users(
            @RequestParam(required = false) String search,
            @RequestParam(required = false) String provider,
            @RequestParam(required = false) String emailVerified,
            @RequestParam(required = false) String subscriptionStatus,
            @RequestParam(required = false) String page,
            @RequestParam(required = false) String limit,
            @AuthenticationPrincipal AuthenticatedUser currentUser) {
        // The demo account must not probe real emails/ids through the search box (the rows are masked, the hit count is not).
        if (currentUser.publicDemo()) {
            search = null;
        }
        Double pageNum = jsNumber(page);
        Double limitNum = jsNumber(limit);
        return adminService.listUsers(new AdminService.UserListFilters(
                search, provider, emailVerified == null ? null : "true".equals(emailVerified), subscriptionStatus,
                pageNum != null && pageNum > 0 ? (int) Math.floor(pageNum) : null,
                limitNum != null && limitNum > 0 ? (int) Math.floor(limitNum) : null));
    }

    @GetMapping("/users/{id}")
    public Map<String, Object> user(@PathVariable String id, @AuthenticationPrincipal AuthenticatedUser currentUser) {
        // The demo UI only knows pseudonymous ids; map them back to the real row (the response is masked again).
        String realId = currentUser.publicDemo() ? demoMasker.resolve(id, adminService.allUserIds()) : id;
        return adminService.getUser(realId);
    }

    @PatchMapping("/users/{id}/role")
    public Map<String, Object> updateRole(@PathVariable String id, @Valid @RequestBody UpdateRoleRequest body,
                                          @AuthenticationPrincipal AuthenticatedUser currentUser) {
        return adminService.updateUserRole(id, body.role(), currentUser);
    }

    @PatchMapping("/users/{id}/suspend")
    public Map<String, Object> suspendUser(@PathVariable String id, @Valid @RequestBody SuspendUserRequest body,
                                           @AuthenticationPrincipal AuthenticatedUser currentUser) {
        return adminService.suspendUser(id, body.suspended(), currentUser);
    }

    @GetMapping("/billing")
    public Map<String, Object> billing() {
        return adminService.getBillingOverview();
    }

    @GetMapping("/plans")
    public Map<String, Object> plans() {
        return adminService.getPlansOverview();
    }

    @GetMapping("/plans/list")
    public Map<String, Object> plansList(@RequestParam(required = false) String page,
                                         @RequestParam(required = false) String limit) {
        return adminService.listPlans(clampPage(page), clampLimit(limit));
    }

    @GetMapping("/plans/workspaces")
    public Map<String, Object> workspacesList(@RequestParam(required = false) String page,
                                              @RequestParam(required = false) String limit) {
        return adminService.listWorkspaces(clampPage(page), clampLimit(limit));
    }

    @GetMapping("/ops/logs")
    public OpsResponses.Logs logs(@RequestParam(required = false) String container,
                                  @RequestParam(required = false) String search) {
        return opsService.getOpsLogs(container == null ? "backend" : container, search);
    }

    @GetMapping("/ops/cost")
    public OpsResponses.Cost cost(@RequestParam(required = false) String refresh) {
        return opsService.getOpsCost("1".equals(refresh) || "true".equals(refresh));
    }

    @GetMapping("/ops/sentry")
    public OpsResponses.Sentry sentry() {
        return opsService.getOpsSentry();
    }

    @GetMapping("/ops/api-usage")
    public Map<String, Object> apiUsage() {
        return opsService.getApiUsageOverview();
    }

    @GetMapping("/ops/ga4")
    public OpsResponses.Ga4 ga4() {
        return ga4Service.getOverview();
    }
}
