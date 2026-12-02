package us.dateplanner.auth;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.Locale;
import org.springframework.stereotype.Service;
import us.dateplanner.common.ApiException;
import us.dateplanner.email.EmailService;
import us.dateplanner.shared.captcha.TurnstileService;
import us.dateplanner.shared.redis.RedisService;

/**
 * Port of auth/email-verification.service.ts. State lives in {@link RedisService}, which serves it from Redis or,
 * when Redis is absent, from its bounded in-memory store, so cool-downs and attempt counters always apply.
 */
@Service
public class EmailVerificationService {

    static final int CODE_TTL = 180; // 3분
    static final int ATTEMPT_TTL = 600; // 10분 (코드보다 길게)
    static final int RESEND_COOLDOWN = 60; // 1분
    static final int PASSED_TTL = 600; // 인증 통과 마커 유효 시간
    static final int MAX_ATTEMPTS = 5;
    /** 이메일 하나가 하루에 시도할 수 있는 총 횟수 (재전송으로 시도 횟수를 되살려도 이 한도는 넘지 못한다). */
    static final int MAX_DAILY_ATTEMPTS = 20;
    static final int DAILY_TTL = 86_400;

    private static final String ATTEMPTS_EXCEEDED = "인증 시도 횟수가 초과되었습니다. 인증코드를 다시 요청해주세요.";
    private static final String EXPIRED = "인증코드가 만료되었습니다. 다시 요청해주세요.";

    private final RedisService redis;
    private final TurnstileService turnstile;
    private final EmailService email;
    private final SecureRandom random = new SecureRandom();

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

        // 재전송 쿨다운: SET NX 로 확인과 설정을 한 번에 (동시 요청이 둘 다 통과하지 못한다)
        String resendKey = "email_verify:resend:" + normalized;
        if (!redis.setIfAbsent(resendKey, "1", Duration.ofSeconds(RESEND_COOLDOWN))) {
            long remaining = Math.max(1, redis.ttl(resendKey));
            throw ApiException.tooManyRequests("인증코드 재전송은 " + remaining + "초 후에 가능합니다.");
        }

        String code = generateCode();
        String codeKey = "email_verify:code:" + normalized;

        // 시도 횟수 카운터는 일부러 초기화하지 않는다 (재전송으로 추측 횟수를 되살리는 것을 막는다)
        redis.set(codeKey, code, Duration.ofSeconds(CODE_TTL));

        try {
            email.sendVerificationCode(emailAddr, code);
        } catch (RuntimeException e) {
            redis.delete(codeKey);
            redis.delete(resendKey);
            throw e;
        }
    }

    public void verifyCode(String emailAddr, String code) {
        String normalized = normalizeEmail(emailAddr);

        String codeKey = "email_verify:code:" + normalized;
        String attemptsKey = "email_verify:attempts:" + normalized;
        String dailyKey = "email_verify:daily:" + normalized;
        String passedKey = "email_verify:passed:" + normalized;

        String stored = redis.get(codeKey).orElse(null);
        if (stored == null) {
            throw ApiException.badRequest(EXPIRED);
        }

        // INCR 결과로 판정한다: 동시 요청이 몰려도 MAX_ATTEMPTS 번째까지만 코드 비교가 일어난다.
        long attempts = redis.incr(attemptsKey, Duration.ofSeconds(ATTEMPT_TTL));
        long daily = redis.incr(dailyKey, Duration.ofSeconds(DAILY_TTL));
        if (attempts > MAX_ATTEMPTS || daily > MAX_DAILY_ATTEMPTS) {
            throw ApiException.badRequest(ATTEMPTS_EXCEEDED);
        }

        if (!constantTimeEquals(stored, code)) {
            long remaining = MAX_ATTEMPTS - attempts;
            throw ApiException.badRequest(remaining > 0
                    ? "인증코드가 올바르지 않습니다. (" + remaining + "회 남음)"
                    : ATTEMPTS_EXCEEDED);
        }

        // 성공: 코드 삭제가 1회용 소비다 (동시에 맞춘 두 요청 중 하나만 성공)
        if (!redis.delete(codeKey)) {
            throw ApiException.badRequest(EXPIRED);
        }
        redis.delete(attemptsKey);
        redis.set(passedKey, "1", Duration.ofSeconds(PASSED_TTL));
    }

    public void assertVerified(String emailAddr) {
        String normalized = normalizeEmail(emailAddr);
        // 1회용: 삭제 성공 여부가 소비 여부다 (같은 마커로 두 번 가입/변경할 수 없다)
        if (!redis.delete("email_verify:passed:" + normalized)) {
            throw ApiException.badRequest("이메일 인증이 필요합니다.");
        }
    }

    static boolean constantTimeEquals(String a, String b) {
        if (a == null || b == null) return false;
        return MessageDigest.isEqual(a.getBytes(StandardCharsets.UTF_8), b.getBytes(StandardCharsets.UTF_8));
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
