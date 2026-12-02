package us.dateplanner.sentry;

import io.sentry.Sentry;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerExceptionResolver;
import org.springframework.web.servlet.ModelAndView;

/**
 * Port of the capture half of NestJS SentryExceptionFilter. It runs before every @ExceptionHandler, reports
 * the exception (all of them, including 4xx, exactly like the Nest filter) with extra {path, method}, and returns
 * null so GlobalExceptionHandler / PlanExceptionHandler still build the unchanged response body.
 * Sentry itself is a no-op when SENTRY_DSN is empty.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class SentryExceptionReporter implements HandlerExceptionResolver {

    @Override
    public ModelAndView resolveException(
            HttpServletRequest request, HttpServletResponse response, Object handler, Exception ex) {
        if (Sentry.isEnabled()) {
            String query = request.getQueryString();
            Map<String, Object> raw = new LinkedHashMap<>();
            raw.put("path", request.getRequestURI() + (query != null ? "?" + query : ""));
            raw.put("method", request.getMethod());
            Map<String, Object> extra = SentryEventSanitizer.sanitizeMap(raw);
            Sentry.withScope(scope -> {
                extra.forEach((k, v) -> scope.setExtra(k, String.valueOf(v)));
                Sentry.captureException(ex);
            });
        }
        return null;
    }
}
