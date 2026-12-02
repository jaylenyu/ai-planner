package us.dateplanner.security;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.filter.OncePerRequestFilter;
import us.dateplanner.common.ErrorBodies;
import us.dateplanner.config.SecurityProperties;
import us.dateplanner.config.SecurityProperties.Rule;

/**
 * Per-endpoint abuse limits for the unauthenticated auth routes. Each rule can limit by client IP, by the
 * e-mail in the JSON body and globally (see application.yml). Over the limit: 429 + Retry-After.
 * Created by SecurityConfig (not a bean) so it sits inside the security chain after the CORS filter and a 429
 * stays readable by the browser.
 */
public class RateLimitFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(RateLimitFilter.class);

    /** Request path -> rule name in app.security.rate-limit.rules. */
    static final Map<String, String> PATH_RULES = Map.of(
            "/api/auth/login", "login",
            "/api/auth/admin/login", "admin-login",
            "/api/auth/email/request-code", "request-code",
            "/api/auth/email/verify-code", "verify-code",
            "/api/auth/email/check", "email-check",
            "/api/auth/forgot-password", "forgot-password",
            "/api/auth/reset-password", "reset-password",
            "/api/auth/register", "register",
            "/api/auth/oauth/exchange", "oauth-exchange");

    /** These bodies are tiny JSON objects; anything bigger is refused before it is buffered. */
    static final int MAX_BODY_BYTES = 8 * 1024;

    private final RateLimiter limiter;
    private final ClientIpResolver ipResolver;
    private final SecurityProperties.RateLimit config;
    private final ObjectMapper mapper;

    public RateLimitFilter(
            RateLimiter limiter, ClientIpResolver ipResolver, SecurityProperties props, ObjectMapper mapper) {
        this.limiter = limiter;
        this.ipResolver = ipResolver;
        this.config = props.rateLimit();
        this.mapper = mapper;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !config.enabled()
                || !HttpMethod.POST.matches(request.getMethod())
                || !PATH_RULES.containsKey(request.getRequestURI());
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String name = PATH_RULES.get(request.getRequestURI());
        Rule rule = config.rules() == null ? null : config.rules().get(name);
        if (rule == null || rule.windowSeconds() <= 0) {
            chain.doFilter(request, response);
            return;
        }

        HttpServletRequest forwarded = request;
        String email = null;
        if (rule.emailLimit() > 0) {
            byte[] body = request.getInputStream().readNBytes(MAX_BODY_BYTES + 1);
            if (body.length > MAX_BODY_BYTES) {
                reject(response, HttpStatus.PAYLOAD_TOO_LARGE, 0, "요청이 너무 큽니다.");
                return;
            }
            email = extractEmail(body);
            forwarded = new CachedBodyRequest(request, body);
        }

        String ip = ipResolver.resolve(request);
        long retry = 0;
        if (rule.ipLimit() > 0) {
            retry = Math.max(retry, deny(limiter.tryAcquire("rl:" + name + ":ip:" + ip, rule.ipLimit(), rule.windowSeconds())));
        }
        if (retry == 0 && rule.emailLimit() > 0 && email != null) {
            retry = Math.max(retry, deny(limiter.tryAcquire(
                    "rl:" + name + ":email:" + email, rule.emailLimit(), rule.windowSeconds())));
        }
        if (retry == 0 && rule.globalLimit() > 0) {
            retry = Math.max(retry, deny(limiter.tryAcquire(
                    "rl:" + name + ":global", rule.globalLimit(), rule.windowSeconds())));
        }

        if (retry > 0) {
            log.warn("Rate limit hit: rule={} ip={}", name, ip);
            reject(response, HttpStatus.TOO_MANY_REQUESTS, retry, "요청이 너무 많습니다. 잠시 후 다시 시도해주세요.");
            return;
        }
        chain.doFilter(forwarded, response);
    }

    /** 0 when allowed, otherwise the Retry-After seconds (always > 0). */
    private static long deny(RateLimiter.Decision d) {
        return d.allowed() ? 0 : Math.max(1, d.retryAfterSeconds());
    }

    private String extractEmail(byte[] body) {
        try {
            JsonNode node = mapper.readTree(body);
            JsonNode e = node == null ? null : node.get("email");
            if (e != null && e.isTextual()) {
                String s = e.asText().strip().toLowerCase(Locale.ROOT);
                return s.isEmpty() || s.length() > 254 ? null : s;
            }
        } catch (IOException ignored) {
            // malformed JSON: the controller answers 400; only the IP dimension applies
        }
        return null;
    }

    private void reject(HttpServletResponse res, HttpStatus status, long retryAfter, String message) throws IOException {
        res.setStatus(status.value());
        if (retryAfter > 0) res.setHeader(HttpHeaders.RETRY_AFTER, Long.toString(retryAfter));
        res.setContentType(MediaType.APPLICATION_JSON_VALUE);
        res.setCharacterEncoding("UTF-8");
        mapper.writeValue(res.getWriter(), ErrorBodies.of(status, message));
    }

    /** Replays the already-read body to the rest of the chain. */
    private static final class CachedBodyRequest extends HttpServletRequestWrapper {
        private final byte[] body;

        CachedBodyRequest(HttpServletRequest request, byte[] body) {
            super(request);
            this.body = body;
        }

        @Override
        public ServletInputStream getInputStream() {
            ByteArrayInputStream in = new ByteArrayInputStream(body);
            return new ServletInputStream() {
                @Override
                public int read() {
                    return in.read();
                }

                @Override
                public int read(byte[] b, int off, int len) {
                    return in.read(b, off, len);
                }

                @Override
                public boolean isFinished() {
                    return in.available() == 0;
                }

                @Override
                public boolean isReady() {
                    return true;
                }

                @Override
                public void setReadListener(ReadListener listener) {
                    throw new UnsupportedOperationException();
                }
            };
        }

        @Override
        public BufferedReader getReader() {
            String enc = getCharacterEncoding();
            java.nio.charset.Charset cs = enc == null ? StandardCharsets.UTF_8 : java.nio.charset.Charset.forName(enc);
            return new BufferedReader(new InputStreamReader(getInputStream(), cs));
        }
    }
}
