package us.dateplanner.config;

import java.util.Map;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Abuse-defence settings ({@code app.security.*}, see application.yml for the rationale of every default).
 * Kept apart from {@link AppProperties}, which mirrors the old NestJS environment variables.
 */
@ConfigurationProperties(prefix = "app.security")
public record SecurityProperties(
        @DefaultValue ClientIp clientIp,
        @DefaultValue RateLimit rateLimit,
        @DefaultValue LoginLock loginLock,
        @DefaultValue Turnstile turnstile,
        @DefaultValue LocalStore localStore,
        /** Secure flag of the OAuth link cookie. null = auto (true when app.url is https). */
        Boolean secureCookies) {

    /**
     * @param trustForwardedFor read X-Forwarded-For (default true; only honoured from a private/loopback socket peer, rightmost hop)
     * @param trustedHops number of proxies in front of the app; the Nth entry from the right is the client
     */
    public record ClientIp(@DefaultValue("true") boolean trustForwardedFor, @DefaultValue("1") int trustedHops) {}

    /** @param rules per-endpoint rules keyed by name; a missing rule means "no limit" for that endpoint */
    public record RateLimit(
            @DefaultValue("true") boolean enabled,
            @DefaultValue("50000") int maxKeys,
            @DefaultValue Map<String, Rule> rules) {}

    /** A limit of 0 disables that dimension. Fixed window of {@code windowSeconds}. */
    public record Rule(int windowSeconds, int ipLimit, int emailLimit, int globalLimit) {}

    /**
     * @param maxFails          failures per email+IP before that pair is locked
     * @param lockSeconds       first lock duration (doubles on every further lock of the same pair)
     * @param maxLockSeconds    cap of the exponential backoff
     * @param ipMaxFails        failures from one IP (any email) per window before the IP is locked
     * @param emailMaxFails     failures against one email (any IP) per window before the email is locked
     * @param failWindowSeconds lifetime of the failure counters
     * @param backoffMemorySeconds how long the backoff level is remembered
     * @param captchaAfterFails email+IP failures after which login needs a Turnstile token (0 = never)
     */
    public record LoginLock(
            @DefaultValue("5") int maxFails,
            @DefaultValue("600") int lockSeconds,
            @DefaultValue("7200") int maxLockSeconds,
            @DefaultValue("30") int ipMaxFails,
            @DefaultValue("20") int emailMaxFails,
            @DefaultValue("600") int failWindowSeconds,
            @DefaultValue("86400") int backoffMemorySeconds,
            @DefaultValue("0") int captchaAfterFails) {}

    /** @param required fail startup without TURNSTILE_SECRET_KEY and reject missing/failed tokens */
    public record Turnstile(@DefaultValue("false") boolean required) {}

    /** @param maxKeys upper bound of the in-memory fallback used when Redis is absent */
    public record LocalStore(@DefaultValue("20000") int maxKeys) {}
}
