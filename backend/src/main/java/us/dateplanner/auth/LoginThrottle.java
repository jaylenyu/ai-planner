package us.dateplanner.auth;

import java.time.Duration;
import org.springframework.stereotype.Component;
import us.dateplanner.common.ApiException;
import us.dateplanner.config.SecurityProperties;
import us.dateplanner.config.SecurityProperties.LoginLock;
import us.dateplanner.shared.redis.RedisService;

/**
 * Brute-force defence for password login (user and admin). Three independent failure counters, all kept in
 * {@link RedisService} (Redis, or its bounded in-memory store):
 * <ul>
 *   <li>email+IP pair: {@code maxFails} failures lock that pair; every further lock of the same pair doubles the
 *       duration (backoff, capped). An attacker cannot lock the real owner out, because the owner uses another IP.</li>
 *   <li>email only: many failures from many IPs (distributed guessing) lock the email for the base duration.</li>
 *   <li>IP only: many failures against many emails (credential stuffing) lock the IP for the base duration.</li>
 * </ul>
 * Unknown e-mails are counted exactly like known ones, so locks reveal nothing about which accounts exist.
 */
@Component
class LoginThrottle {

    private final RedisService redis;
    private final LoginLock cfg;

    LoginThrottle(RedisService redis, SecurityProperties props) {
        this.redis = redis;
        this.cfg = props.loginLock();
    }

    private static String pair(String email, String ip) {
        return email + "|" + ip;
    }

    /** Same wording as before the hardening (no new information for an attacker). */
    static String lockedMessage(long remainingSeconds) {
        long minutes = Math.max(1, (long) Math.ceil(remainingSeconds / 60.0));
        return "일시적으로 로그인이 제한되었습니다. " + minutes + "분 후 다시 시도해주세요.";
    }

    static String exceededMessage(long lockSeconds) {
        long minutes = Math.max(1, (long) Math.ceil(lockSeconds / 60.0));
        return "로그인 시도 횟수가 초과되었습니다. " + minutes + "분 후 다시 시도해주세요.";
    }

    /** Throws 403 while the pair, the email or the IP is locked. */
    void assertNotLocked(String email, String ip) {
        long remaining = Math.max(
                redis.ttl("login_lock:pair:" + pair(email, ip)),
                Math.max(redis.ttl("login_lock:email:" + email), redis.ttl("login_lock:ip:" + ip)));
        if (remaining > 0) {
            throw ApiException.forbidden(lockedMessage(remaining));
        }
    }

    /** Failures of this email+IP pair since the last lock/success (drives the optional CAPTCHA). */
    int pairFailures(String email, String ip) {
        return EmailVerificationService.parseAttempts(redis.get("login_fail:pair:" + pair(email, ip)).orElse(null));
    }

    /**
     * Counts a failed attempt.
     *
     * @return the lock duration in seconds when this failure locked the email+IP pair, otherwise 0
     */
    long recordFailure(String email, String ip) {
        Duration window = Duration.ofSeconds(cfg.failWindowSeconds());
        long pairLock = 0;

        String pairKey = pair(email, ip);
        long pairFails = redis.incr("login_fail:pair:" + pairKey, window);
        if (pairFails >= cfg.maxFails()) {
            long level = redis.incr("login_level:pair:" + pairKey, Duration.ofSeconds(cfg.backoffMemorySeconds()));
            pairLock = backoff(level);
            redis.set("login_lock:pair:" + pairKey, "1", Duration.ofSeconds(pairLock));
            redis.delete("login_fail:pair:" + pairKey);
        }

        if (redis.incr("login_fail:email:" + email, window) >= cfg.emailMaxFails()) {
            redis.set("login_lock:email:" + email, "1", Duration.ofSeconds(cfg.lockSeconds()));
            redis.delete("login_fail:email:" + email);
        }
        if (redis.incr("login_fail:ip:" + ip, window) >= cfg.ipMaxFails()) {
            redis.set("login_lock:ip:" + ip, "1", Duration.ofSeconds(cfg.lockSeconds()));
            redis.delete("login_fail:ip:" + ip);
        }
        return pairLock;
    }

    /** A correct login clears the pair and the email counters (the IP counter keeps counting). */
    void recordSuccess(String email, String ip) {
        redis.delete("login_fail:pair:" + pair(email, ip));
        redis.delete("login_lock:pair:" + pair(email, ip));
        redis.delete("login_level:pair:" + pair(email, ip));
        redis.delete("login_fail:email:" + email);
    }

    /** lockSeconds * 2^(level-1), capped at maxLockSeconds. */
    long backoff(long level) {
        long seconds = cfg.lockSeconds();
        for (long i = 1; i < level && seconds < cfg.maxLockSeconds(); i++) {
            seconds *= 2;
        }
        return Math.min(seconds, cfg.maxLockSeconds());
    }

    int captchaAfterFails() {
        return cfg.captchaAfterFails();
    }
}
