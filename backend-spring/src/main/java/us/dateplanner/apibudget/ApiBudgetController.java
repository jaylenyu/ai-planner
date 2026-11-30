package us.dateplanner.apibudget;

import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/budget")
public class ApiBudgetController {

    private final ApiBudgetService budget;

    public ApiBudgetController(ApiBudgetService budget) {
        this.budget = budget;
    }

    /** Requires a valid JWT (SecurityConfig), but the result is intentionally not scoped to the caller. */
    @GetMapping("/usage")
    public ApiBudgetService.UsageStats usage() {
        // KNOWN-DEFECT: Nest passed `req.user?.id`, but JwtStrategy puts the id in `userId`, so `id` was always
        // undefined and the stats were global (all users). null preserves that.
        return budget.getUsageStats(null);
    }

    /** Public. The "daily: 500" is hard-coded in NestJS regardless of DAILY_API_LIMIT. */
    @GetMapping("/limits")
    public Map<String, Object> limits() {
        Map<String, Object> limits = new LinkedHashMap<>();
        limits.put("daily", 500);
        limits.put("monthlyBudget", budget.checkMonthlyBudget().budget());
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("limits", limits);
        body.put("message", "Free tier: 500 AI requests per day, shared $1.50 monthly budget");
        return body;
    }
}
