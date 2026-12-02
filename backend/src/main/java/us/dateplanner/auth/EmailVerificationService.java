package us.dateplanner.auth;

import java.security.SecureRandom;
import java.time.Duration;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Service;
import us.dateplanner.common.ApiException;
import us.dateplanner.email.EmailService;
import us.dateplanner.shared.captcha.TurnstileService;
import us.dateplanner.shared.redis.RedisService;

/** Port of auth/email-verification.service.ts (Redis-backed code, in-memory fallback when Redis is off). */
@Service
public class EmailVerificationService {

    static final int CODE_TTL = 180; // 3분
    static final int ATTEMPT_TTL = 600; // 10분 (코드보다 길게)
    static final int RESEND_COOLDOWN = 60; // 1분
    static final int PASSED_TTL = 600; // 인증 통과 마커 유효 시간
    static final int MAX_ATTEMPTS = 5;

    private static final String ATTEMPTS_EXCEEDED = "인증 시도 횟수가 초과되었습니다. 인증코드를 다시 요청해주세요.";
    private static final String EXPIRED = "인증코드가 만료되었습니다. 다시 요청해주세요.";

    private static final class Entry {
        String code;
        Long expiresAt;
        int attempts;
        Long resendAvailableAt;
        Long passedUntil;
    }

    private final RedisService redis;
    private final TurnstileService turnstile;
    private final EmailService email;
    private final SecureRandom random = new SecureRandom();
    private final Map<String, Entry> fallbackStore = new ConcurrentHashMap<>();

    public EmailVerificationService(RedisService redis, TurnstileService turnstile, EmailService email) {
        this.redis = redis;
        this.turnstile = turnstile;
        this.email = email;
    }

    private static String normalizeEmail(String raw) {
        return raw.strip().toLowerCase(Locale.ROOT);
    }

    String generateCode() {
        return Integer.toString(100000 + random.nextInt(900000));
    }

    public void requestCode(String emailAddr, String captchaToken, String ip) {
        turnstile.verify(captchaToken, ip);
        String normalized = normalizeEmail(emailAddr);

        if (!redis.isEnabled()) {
            long now = System.currentTimeMillis();
            Entry entry = fallbackStore.get(normalized);
            if (entry != null && entry.resendAvailableAt != null && entry.resendAvailableAt > now) {
                long remaining = (long) Math.ceil((entry.resendAvailableAt - now) / 1000.0);
                throw ApiException.tooManyRequests("인증코드 재전송은 " + remaining + "초 후에 가능합니다.");
            }

            String code = generateCode();
            Entry fresh = new Entry();
            fresh.code = code;
            fresh.expiresAt = now + CODE_TTL * 1000L;
            fresh.attempts = 0;
            fresh.resendAvailableAt = now + RESEND_COOLDOWN * 1000L;
            fallbackStore.put(normalized, fresh);
            try {
                email.sendVerificationCode(emailAddr, code);
            } catch (RuntimeException e) {
                fallbackStore.remove(normalized);
                throw e;
            }
            return;
        }

        // 재전송 쿨다운 체크
        String resendKey = "email_verify:resend:" + normalized;
        if (redis.get(resendKey).isPresent()) {
            long remaining = redis.ttl(resendKey);
            throw ApiException.tooManyRequests("인증코드 재전송은 " + remaining + "초 후에 가능합니다.");
        }

        String code = generateCode();
        String codeKey = "email_verify:code:" + normalized;
        String attemptsKey = "email_verify:attempts:" + normalized;

        redis.set(codeKey, code, Duration.ofSeconds(CODE_TTL));
        redis.delete(attemptsKey); // 재전송 시 시도 횟수 초기화
        redis.set(resendKey, "1", Duration.ofSeconds(RESEND_COOLDOWN));

        try {
            email.sendVerificationCode(emailAddr, code);
        } catch (RuntimeException e) {
            redis.delete(codeKey);
            redis.delete(attemptsKey);
            redis.delete(resendKey);
            throw e;
        }
    }

    public void verifyCode(String emailAddr, String code) {
        String normalized = normalizeEmail(emailAddr);

        if (!redis.isEnabled()) {
            long now = System.currentTimeMillis();
            Entry entry = fallbackStore.get(normalized);
            if (entry == null || entry.code == null || entry.expiresAt == null || entry.expiresAt <= now) {
                throw ApiException.badRequest(EXPIRED);
            }
            if (entry.attempts >= MAX_ATTEMPTS) {
                throw ApiException.badRequest(ATTEMPTS_EXCEEDED);
            }
            if (!entry.code.equals(code)) {
                entry.attempts += 1;
                int remaining = MAX_ATTEMPTS - entry.attempts;
                throw ApiException.badRequest(remaining > 0
                        ? "인증코드가 올바르지 않습니다. (" + remaining + "회 남음)"
                        : ATTEMPTS_EXCEEDED);
            }
            entry.code = null;
            entry.expiresAt = null;
            entry.attempts = 0;
            entry.passedUntil = now + PASSED_TTL * 1000L;
            fallbackStore.put(normalized, entry);
            return;
        }

        String codeKey = "email_verify:code:" + normalized;
        String attemptsKey = "email_verify:attempts:" + normalized;
        String passedKey = "email_verify:passed:" + normalized;

        // 시도 횟수 확인
        int attempts = parseAttempts(redis.get(attemptsKey).orElse(null));
        if (attempts >= MAX_ATTEMPTS) {
            throw ApiException.badRequest(ATTEMPTS_EXCEEDED);
        }

        String stored = redis.get(codeKey).orElse(null);
        if (stored == null) {
            throw ApiException.badRequest(EXPIRED);
        }

        // 시도 횟수 증가
        redis.incr(attemptsKey, Duration.ofSeconds(ATTEMPT_TTL));

        if (!stored.equals(code)) {
            int newAttempts = attempts + 1;
            int remaining = MAX_ATTEMPTS - newAttempts;
            throw ApiException.badRequest(remaining > 0
                    ? "인증코드가 올바르지 않습니다. (" + remaining + "회 남음)"
                    : ATTEMPTS_EXCEEDED);
        }

        // 성공: 코드 삭제 + 통과 마커 세팅
        redis.delete(codeKey);
        redis.delete(attemptsKey);
        redis.set(passedKey, "1", Duration.ofSeconds(PASSED_TTL));
    }

    public void assertVerified(String emailAddr) {
        String normalized = normalizeEmail(emailAddr);

        if (!redis.isEnabled()) {
            long now = System.currentTimeMillis();
            Entry entry = fallbackStore.get(normalized);
            if (entry == null || entry.passedUntil == null || entry.passedUntil <= now) {
                throw ApiException.badRequest("이메일 인증이 필요합니다.");
            }
            fallbackStore.remove(normalized);
            return;
        }

        String passedKey = "email_verify:passed:" + normalized;
        if (redis.get(passedKey).isEmpty()) {
            throw ApiException.badRequest("이메일 인증이 필요합니다.");
        }
        // 1회용: 가입 완료 후 삭제
        redis.delete(passedKey);
    }

    static int parseAttempts(String s) {
        if (s == null) return 0;
        try {
            return Integer.parseInt(s.strip());
        } catch (NumberFormatException e) {
            return 0;
        }
    }
}
