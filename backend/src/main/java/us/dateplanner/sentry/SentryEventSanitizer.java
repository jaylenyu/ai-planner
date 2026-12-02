package us.dateplanner.sentry;

import io.sentry.Breadcrumb;
import io.sentry.Hint;
import io.sentry.SentryEvent;
import io.sentry.SentryOptions;
import io.sentry.protocol.Message;
import io.sentry.protocol.Request;
import io.sentry.protocol.SentryException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/** Port of NestJS common/sentry/sentry.util.ts (sanitizeSentryEvent) used as Sentry's beforeSend. */
public class SentryEventSanitizer implements SentryOptions.BeforeSendCallback {

    static final String FILTERED = "[Filtered]";

    // Same literal list as the NestJS util; keys are compared lower-cased, so the camelCase entries never match (parity).
    private static final Set<String> SENSITIVE_FIELD_NAMES = Set.of(
            "authorization", "cookie", "set-cookie", "x-api-key", "password", "token", "access_token", "accesstoken",
            "refresh_token", "refreshtoken", "accessToken", "refreshToken", "code",
            "newpassword", "currentpassword", "verifytoken", "paymentkey", "captchatoken");

    private static final Pattern SENSITIVE_QUERY_PARAM = Pattern.compile(
            "([?&](?:token|code|password|access_token|refresh_token|accessToken|refreshToken|verifyToken|paymentKey|captchaToken)=)([^&#\\s]+)",
            Pattern.CASE_INSENSITIVE);

    @Override
    public SentryEvent execute(SentryEvent event, Hint hint) {
        Map<String, Object> extras = event.getExtras();
        if (extras != null) {
            event.setExtras(sanitizeMap(extras));
        }

        Request request = event.getRequest();
        if (request != null) {
            if (request.getHeaders() != null) {
                Map<String, String> headers = new LinkedHashMap<>();
                request.getHeaders().forEach((k, v) -> headers.put(k, isSensitive(k) ? FILTERED : redactString(v)));
                request.setHeaders(headers);
            }
            if (request.getCookies() != null) {
                request.setCookies(FILTERED);
            }
            if (request.getQueryString() != null) {
                request.setQueryString(redactString("?" + request.getQueryString()).substring(1));
            }
            if (request.getUrl() != null) {
                request.setUrl(redactString(request.getUrl()));
            }
            if (request.getData() != null) {
                request.setData(sanitizeValue(request.getData()));
            }
        }

        Message message = event.getMessage();
        if (message != null) {
            if (message.getMessage() != null) {
                message.setMessage(redactString(message.getMessage()));
            }
            if (message.getFormatted() != null) {
                message.setFormatted(redactString(message.getFormatted()));
            }
        }

        List<SentryException> exceptions = event.getExceptions();
        if (exceptions != null) {
            for (SentryException ex : exceptions) {
                if (ex.getValue() != null) {
                    ex.setValue(redactString(ex.getValue()));
                }
            }
        }

        List<Breadcrumb> breadcrumbs = event.getBreadcrumbs();
        if (breadcrumbs != null) {
            for (Breadcrumb b : breadcrumbs) {
                if (b.getMessage() != null) {
                    b.setMessage(redactString(b.getMessage()));
                }
                sanitizeMap(b.getData()).forEach(b::setData);
            }
        }
        return event;
    }

    /** Deep-sanitizes a value: query-string tokens in strings are masked, sensitive map keys are replaced. */
    public static Object sanitizeValue(Object value) {
        if (value instanceof String s) {
            return redactString(s);
        }
        if (value instanceof List<?> list) {
            List<Object> out = new ArrayList<>(list.size());
            list.forEach(item -> out.add(sanitizeValue(item)));
            return out;
        }
        if (value instanceof Map<?, ?> map) {
            Map<String, Object> out = new LinkedHashMap<>();
            map.forEach((k, v) -> {
                String key = String.valueOf(k);
                out.put(key, isSensitive(key) ? FILTERED : sanitizeValue(v));
            });
            return out;
        }
        return value;
    }

    @SuppressWarnings("unchecked")
    public static Map<String, Object> sanitizeMap(Map<String, Object> map) {
        return (Map<String, Object>) sanitizeValue(map);
    }

    static String redactString(String value) {
        return SENSITIVE_QUERY_PARAM.matcher(value).replaceAll("$1" + FILTERED);
    }

    private static boolean isSensitive(String key) {
        return SENSITIVE_FIELD_NAMES.contains(key.toLowerCase());
    }
}
