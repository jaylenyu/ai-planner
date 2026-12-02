package us.dateplanner.apibudget;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.servlet.HandlerInterceptor;
import us.dateplanner.apibudget.ApiBudgetService.DailyLimitCheck;
import us.dateplanner.health.ApiBudgetStatusProvider.Status;

/**
 * Port of ApiBudgetMiddleware. Registered only for POST /api/plan/generate and /api/plan/preview
 * (see ApiBudgetWebConfig). Rejections are written directly because Nest returned the raw object
 * ({message, limit, used, resetTime}) without the statusCode/error envelope.
 */
public class ApiBudgetInterceptor implements HandlerInterceptor {

    private static final Logger log = LoggerFactory.getLogger(ApiBudgetInterceptor.class);

    private final ApiBudgetService budget;
    private final ObjectMapper mapper;

    public ApiBudgetInterceptor(ApiBudgetService budget, ObjectMapper mapper) {
        this.budget = budget;
        this.mapper = mapper;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler)
            throws IOException {
        if (!HttpMethod.POST.matches(request.getMethod())) {
            return true;
        }

        // KNOWN-DEFECT: userId is always "anonymous". The Nest middleware ran before JwtAuthGuard so request.user
        // was never set; the budget is therefore tracked per IP only. (Also, request.user.id never existed:
        // the guard sets userId.) Do not read the SecurityContext here until the defect is fixed deliberately.
        String userId = ApiBudgetService.ANONYMOUS;
        String ipAddress = request.getRemoteAddr() != null ? request.getRemoteAddr() : "unknown";

        Map<String, Object> rejection = null;
        HttpStatus rejectionStatus = null;
        try {
            DailyLimitCheck daily = budget.checkDailyLimit(userId, ipAddress);
            if (!daily.allowed()) {
                log.warn("Daily limit exceeded for user {} from IP {}", userId, ipAddress);
                rejection = new LinkedHashMap<>();
                rejection.put("message", "Daily AI request limit reached");
                rejection.put("limit", daily.limit());
                rejection.put("used", daily.used());
                rejection.put("resetTime", daily.resetTime());
                rejectionStatus = HttpStatus.TOO_MANY_REQUESTS;
            } else {
                Status monthly = budget.checkMonthlyBudget();
                if (!monthly.withinBudget()) {
                    log.warn("Monthly API budget exceeded: ${}/{}", monthly.used(), monthly.budget());
                    rejection = new LinkedHashMap<>();
                    rejection.put("message", "Monthly API budget exhausted. Service will resume next month.");
                    rejection.put("budget", monthly.budget());
                    rejection.put("used", monthly.used());
                    rejection.put("remaining", monthly.remaining());
                    rejectionStatus = HttpStatus.SERVICE_UNAVAILABLE;
                } else {
                    String userAgent = request.getHeader("User-Agent");
                    budget.recordDailyRequest(userId, ipAddress, userAgent != null ? userAgent : "unknown");

                    response.setHeader("X-API-Daily-Limit", String.valueOf(daily.limit()));
                    response.setHeader("X-API-Daily-Used", String.valueOf(daily.used()));
                    response.setHeader("X-API-Daily-Reset", ApiBudgetService.isoMillis(daily.resetTime()));
                    response.setHeader("X-API-Monthly-Budget", fixed2(monthly.budget()));
                    response.setHeader("X-API-Monthly-Used", fixed2(monthly.used()));
                    response.setHeader("X-API-Monthly-Remaining", fixed2(monthly.remaining()));
                }
            }
        } catch (Exception e) {
            // Fail-open: allow the request if the budget service itself fails (availability over accounting).
            log.error("API budget middleware error: {}", e.getMessage());
            return true;
        }

        if (rejection != null) {
            response.setStatus(rejectionStatus.value());
            response.setContentType(MediaType.APPLICATION_JSON_VALUE);
            response.setCharacterEncoding("UTF-8");
            mapper.writeValue(response.getWriter(), rejection);
            return false;
        }
        return true;
    }

    private static String fixed2(double v) {
        return String.format(Locale.ROOT, "%.2f", v);
    }
}
