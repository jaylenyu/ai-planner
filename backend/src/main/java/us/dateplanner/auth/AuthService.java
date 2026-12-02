package us.dateplanner.auth;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.jsonwebtoken.Claims;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import us.dateplanner.auth.AuthDtos.ChangePasswordRequest;
import us.dateplanner.auth.AuthDtos.CompleteOAuthSignupRequest;
import us.dateplanner.auth.AuthDtos.DeleteMeRequest;
import us.dateplanner.auth.AuthDtos.ForgotPasswordRequest;
import us.dateplanner.auth.AuthDtos.LoginRequest;
import us.dateplanner.auth.AuthDtos.RegisterRequest;
import us.dateplanner.auth.AuthDtos.ResetPasswordRequest;
import us.dateplanner.auth.AuthDtos.TokenPair;
import us.dateplanner.auth.AuthDtos.UpdateEmailRequest;
import us.dateplanner.auth.AuthDtos.UpdateSettingsRequest;
import us.dateplanner.common.ApiException;
import us.dateplanner.config.AppProperties;
import us.dateplanner.email.EmailService;
import us.dateplanner.entity.OAuthLoginCode;
import us.dateplanner.entity.PasswordResetToken;
import us.dateplanner.entity.RefreshToken;
import us.dateplanner.entity.Role;
import us.dateplanner.entity.User;
import us.dateplanner.repository.OAuthLoginCodeRepository;
import us.dateplanner.repository.PasswordResetTokenRepository;
import us.dateplanner.repository.RefreshTokenRepository;
import us.dateplanner.security.JwtService;
import us.dateplanner.shared.captcha.TurnstileService;
import us.dateplanner.shared.redis.RedisService;

/** Port of auth/auth.service.ts. Every repository call is its own transaction, like the Prisma calls. */
@Service
public class AuthService {

    private static final Logger log = LoggerFactory.getLogger(AuthService.class);

    static final int CODE_TTL = 300; // 5분 (password_setup)
    static final int RESEND_COOLDOWN = 60; // 1분
    static final int MAX_ATTEMPTS = 5;
    static final int ATTEMPT_TTL = 600;

    private static final String BAD_CREDENTIALS = "이메일 또는 비밀번호가 올바르지 않습니다.";
    private static final String SUSPENDED = "정지되었거나 탈퇴한 계정입니다.";
    private static final String NO_USER = "사용자를 찾을 수 없습니다.";
    private static final String ATTEMPTS_EXCEEDED = "인증 시도 횟수가 초과되었습니다. 인증코드를 다시 요청해주세요.";
    private static final String ALREADY_SET = "이미 비밀번호가 설정된 계정입니다.";
    private static final String NEED_EMAIL = "비밀번호 설정을 위해 먼저 이메일을 등록해주세요.";

    private static final Pattern NICKNAME_ALLOWED = Pattern.compile(
            "[가-힣ㄱ-ㅎㅏ-ㅣa-zA-Z0-9]([가-힣ㄱ-ㅎㅏ-ㅣa-zA-Z0-9 _-]*[가-힣ㄱ-ㅎㅏ-ㅣa-zA-Z0-9])?");
    private static final Pattern NICKNAME_HAS_LETTER = Pattern.compile("[가-힣ㄱ-ㅎㅏ-ㅣa-zA-Z]");
    private static final Pattern WHITESPACE = Pattern.compile("(?U)\\s+");

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final SecureRandom RANDOM = new SecureRandom();

    private final AuthUserRepository users;
    private final RefreshTokenRepository refreshTokens;
    private final PasswordResetTokenRepository resetTokens;
    private final OAuthLoginCodeRepository loginCodes;
    private final JwtService jwt;
    private final AppProperties props;
    private final EmailService emailService;
    private final RedisService redis;
    private final EmailVerificationService emailVerification;
    private final OAuthAccountService oauthAccounts;
    private final ObjectProvider<UserSubscriptionCanceller> subscriptionCanceller;
    private final LoginThrottle throttle;
    private final TurnstileService turnstile;
    private final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder(10);
    /** Compared against when the account does not exist, so unknown e-mails cost the same BCrypt time. */
    private final String dummyHash = encoder.encode("dummy-password-for-timing-equalisation");

    public AuthService(
            AuthUserRepository users,
            RefreshTokenRepository refreshTokens,
            PasswordResetTokenRepository resetTokens,
            OAuthLoginCodeRepository loginCodes,
            JwtService jwt,
            AppProperties props,
            EmailService emailService,
            RedisService redis,
            EmailVerificationService emailVerification,
            OAuthAccountService oauthAccounts,
            ObjectProvider<UserSubscriptionCanceller> subscriptionCanceller,
            LoginThrottle throttle,
            TurnstileService turnstile) {
        this.throttle = throttle;
        this.turnstile = turnstile;
        this.users = users;
        this.refreshTokens = refreshTokens;
        this.resetTokens = resetTokens;
        this.loginCodes = loginCodes;
        this.jwt = jwt;
        this.props = props;
        this.emailService = emailService;
        this.redis = redis;
        this.emailVerification = emailVerification;
        this.oauthAccounts = oauthAccounts;
        this.subscriptionCanceller = subscriptionCanceller;
    }

    // ── Helpers ──────────────────────────────────────────────────────

    private static boolean isAccountAccessible(boolean suspended, Instant deletedAt) {
        return !suspended && deletedAt == null;
    }

    private static boolean isAccountAccessible(User user) {
        return isAccountAccessible(Boolean.TRUE.equals(user.getIsSuspended()), user.getDeletedAt());
    }

    /** 서버가 만든 고엔트로피 난수 토큰은 느린 해시가 필요 없다. 결정적 SHA-256 hex. */
    static String hashToken(String raw) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(raw.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String randomHex(int bytes) {
        byte[] b = new byte[bytes];
        RANDOM.nextBytes(b);
        return HexFormat.of().formatHex(b);
    }

    private static String roleName(User u) {
        return (u.getRole() == null ? Role.USER : u.getRole()).name();
    }

    private TokenPair generateTokenPair(String userId, String email, String nickname, String role, boolean adminReadOnly) {
        Map<String, Object> claims = new LinkedHashMap<>();
        claims.put("nickname", nickname);
        claims.put("role", role);
        claims.put("adminReadOnly", adminReadOnly);
        if (email != null && !email.isEmpty()) claims.put("email", email);

        // Public demo (read-only admin) sessions are short-lived: access and refresh both expire after 10 minutes.
        Duration demoTtl = Duration.ofMinutes(10);
        if (adminReadOnly) {
            claims.put("publicDemo", true);
        }
        String accessToken = adminReadOnly
                ? jwt.issueAccessToken(claims, userId, demoTtl) // typ=access so the JWT filter accepts it
                : jwt.issueAccessToken(claims, userId);
        String rawRefresh = randomHex(40);

        RefreshToken rt = new RefreshToken();
        rt.setToken(hashToken(rawRefresh));
        rt.setUserId(userId);
        rt.setExpiresAt(Instant.now().plus(adminReadOnly ? demoTtl : Duration.ofDays(30)));
        refreshTokens.save(rt);

        return new TokenPair(accessToken, rawRefresh);
    }

    private TokenPair tokensForUser(User u) {
        return generateTokenPair(u.getId(), u.getEmail(), u.getNickname(), roleName(u),
                Boolean.TRUE.equals(u.getAdminReadOnly()));
    }

    private static String normalizeNickname(String raw) {
        return WHITESPACE.matcher(raw).replaceAll(" ").strip();
    }

    String assertNickname(String raw) {
        String nickname = normalizeNickname(raw);
        if (nickname.length() < 2 || nickname.length() > 20) {
            throw ApiException.badRequest("닉네임은 2자 이상 20자 이하로 입력해주세요.");
        }
        if (!NICKNAME_ALLOWED.matcher(nickname).matches()) {
            throw ApiException.badRequest("닉네임은 한글, 영문, 숫자, 공백, 밑줄(_), 하이픈(-)만 사용할 수 있으며, "
                    + "첫 글자와 마지막 글자는 한글·영문·숫자여야 합니다.");
        }
        if (!NICKNAME_HAS_LETTER.matcher(nickname).find()) {
            throw ApiException.badRequest("닉네임에는 한글 또는 영문이 하나 이상 포함되어야 합니다.");
        }
        return nickname;
    }

    private String getJwtSecret() {
        String secret = props.jwt() == null || props.jwt().secret() == null ? "" : props.jwt().secret().strip();
        if (secret.isEmpty()) throw new IllegalStateException("JWT_SECRET is required");
        return secret;
    }

    private String getLinkTokenSecret() {
        String s = props.linkTokenSecret() == null ? "" : props.linkTokenSecret().strip();
        return s.isEmpty() ? getJwtSecret() : s;
    }

    private boolean passwordMatches(String raw, String hash) {
        try {
            return encoder.matches(raw, hash);
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    // ── Register / Login ──────────────────────────────────────────────

    public TokenPair register(RegisterRequest dto) {
        String email = dto.email().strip().toLowerCase(Locale.ROOT);
        String nickname = assertNickname(dto.nickname());
        emailVerification.assertVerified(email);

        if (users.findByEmail(email).isPresent()) {
            throw ApiException.conflict("이미 사용 중인 이메일입니다.");
        }

        User u = new User();
        u.setEmail(email);
        u.setNickname(nickname);
        u.setPassword(encoder.encode(dto.password()));
        u.setEmailVerified(true);
        u.setLastLoginAt(Instant.now());
        User user = users.save(u);

        user.setLastLoginAt(Instant.now());
        users.save(user);
        return tokensForUser(user);
    }

    public Map<String, Object> checkEmailAvailability(String email) {
        String normalized = email.strip().toLowerCase(Locale.ROOT);
        Map<String, Object> body = new LinkedHashMap<>();
        if (users.findByEmail(normalized).isPresent()) {
            body.put("available", false);
            body.put("message", "이미 사용 중인 이메일입니다.");
        } else {
            body.put("available", true);
            body.put("message", "사용 가능한 이메일입니다.");
        }
        return body;
    }

    public void assertEmailAvailable(String email) {
        Map<String, Object> result = checkEmailAvailability(email);
        if (!Boolean.TRUE.equals(result.get("available"))) {
            throw ApiException.conflict((String) result.get("message"));
        }
    }

    private TokenPair loginInternal(LoginRequest dto, boolean requireAdmin, String ip) {
        String email = dto.email().strip().toLowerCase(Locale.ROOT);
        String clientIp = ip == null || ip.isBlank() ? "unknown" : ip.strip();

        throttle.assertNotLocked(email, clientIp);

        // 실패가 쌓인 뒤에만 CAPTCHA (프론트가 토큰을 보내기 시작한 뒤 app.security.login-lock.captcha-after-fails 로 켠다)
        if (turnstile.isRequired() && throttle.captchaAfterFails() > 0
                && throttle.pairFailures(email, clientIp) >= throttle.captchaAfterFails()) {
            turnstile.verify(dto.captchaToken(), clientIp);
        }

        User user = users.findByEmail(email).orElse(null);
        // 존재하지 않는 계정/비밀번호 없는 계정도 BCrypt 비교를 해서 응답 시간으로 구분되지 않게 한다.
        boolean hasPassword = user != null && user.getPassword() != null;
        boolean passwordOk = passwordMatches(dto.password(), hasPassword ? user.getPassword() : dummyHash) && hasPassword;

        if (!passwordOk) {
            throw loginFailure(email, clientIp);
        }

        if (!isAccountAccessible(user)) {
            throw ApiException.forbidden(SUSPENDED);
        }

        if (requireAdmin && user.getRole() != Role.ADMIN) {
            throw loginFailure(email, clientIp);
        }

        throttle.recordSuccess(email, clientIp);
        user.setLastLoginAt(Instant.now());
        users.save(user);

        return tokensForUser(user);
    }

    /** Counts the failure; the attempt that trips the lock answers 403, every other one 401 (same for unknown e-mails). */
    private ApiException loginFailure(String email, String ip) {
        long lockSeconds = throttle.recordFailure(email, ip);
        return lockSeconds > 0
                ? ApiException.forbidden(LoginThrottle.exceededMessage(lockSeconds))
                : ApiException.unauthorized(BAD_CREDENTIALS);
    }

    public TokenPair login(LoginRequest dto, String ip) {
        return loginInternal(dto, false, ip);
    }

    public TokenPair adminLogin(LoginRequest dto, String ip) {
        return loginInternal(dto, true, ip);
    }

    // OAuth 콜백 URL에는 토큰 대신 60초짜리 1회용 코드를 싣는다.
    public String createOAuthLoginCode(String userId, boolean suspended, Instant deletedAt) {
        if (!isAccountAccessible(suspended, deletedAt)) {
            throw ApiException.forbidden(SUSPENDED);
        }
        String rawCode = randomHex(32);
        OAuthLoginCode code = new OAuthLoginCode();
        code.setCode(hashToken(rawCode));
        code.setUserId(userId);
        code.setExpiresAt(Instant.now().plusSeconds(60));
        loginCodes.save(code);
        return rawCode;
    }

    public TokenPair exchangeOAuthLoginCode(String rawCode) {
        OAuthLoginCode stored = loginCodes.findByCode(hashToken(rawCode)).orElse(null);
        // 삭제된 행 수로 1회 사용을 보장한다 (동시 교환 시 한쪽만 성공)
        int count = stored != null ? loginCodes.deleteByIdReturningCount(stored.getId()) : 0;
        if (stored == null || count == 0 || !stored.getExpiresAt().isAfter(Instant.now())) {
            throw ApiException.unauthorized("유효하지 않거나 만료된 코드입니다.");
        }
        User user = users.findById(stored.getUserId()).orElseThrow(() -> ApiException.unauthorized("유효하지 않거나 만료된 코드입니다."));
        if (!isAccountAccessible(user)) {
            throw ApiException.forbidden(SUSPENDED);
        }
        return tokensForUser(user);
    }

    public TokenPair refreshTokens(String rawToken) {
        RefreshToken stored = refreshTokens.findByToken(hashToken(rawToken)).orElse(null);
        // 삭제된 행 수로 1회 사용을 보장한다 (동시 refresh 시 한쪽만 성공)
        int count = stored != null ? refreshTokens.deleteByIdReturningCount(stored.getId()) : 0;
        if (stored == null || count == 0 || !stored.getExpiresAt().isAfter(Instant.now())) {
            throw ApiException.unauthorized("유효하지 않거나 만료된 토큰입니다.");
        }
        User user = users.findById(stored.getUserId()).orElseThrow(() -> ApiException.unauthorized("유효하지 않거나 만료된 토큰입니다."));
        if (!isAccountAccessible(user)) {
            throw ApiException.forbidden(SUSPENDED);
        }
        return tokensForUser(user);
    }

    public void logout(String rawToken) {
        refreshTokens.deleteByTokenValue(hashToken(rawToken));
    }

    public void forgotPassword(ForgotPasswordRequest dto, String ip) {
        // 메일 폭탄 방어: 켜져 있으면(app.security.turnstile.required) 토큰 필수. 프론트가 토큰을 보내기 전에는 켜지 않는다.
        if (turnstile.isRequired()) {
            turnstile.verify(dto.captchaToken(), ip);
        }
        User user = users.findByEmail(dto.email()).orElse(null);
        if (user == null) return;
        if (user.getEmail() == null) return;

        if (user.getPassword() == null
                && (user.getGoogleId() != null || user.getKakaoId() != null || user.getNaverId() != null)) {
            List<String> providers = new ArrayList<>();
            if (user.getGoogleId() != null) providers.add("Google");
            if (user.getKakaoId() != null) providers.add("Kakao");
            if (user.getNaverId() != null) providers.add("Naver");
            emailService.sendOauthAccountReminder(user.getEmail(), providers);
            return;
        }

        String rawToken = randomHex(32);
        PasswordResetToken t = new PasswordResetToken();
        t.setToken(hashToken(rawToken));
        t.setUserId(user.getId());
        t.setExpiresAt(Instant.now().plus(Duration.ofHours(1)));
        PasswordResetToken resetToken = resetTokens.save(t);

        try {
            emailService.sendPasswordReset(user.getEmail(), rawToken);
        } catch (RuntimeException e) {
            resetTokens.deleteById(resetToken.getId());
            throw e;
        }
    }

    public void resetPassword(ResetPasswordRequest dto) {
        PasswordResetToken matched = resetTokens
                .findFirstByTokenAndUsedFalseAndExpiresAtAfter(hashToken(dto.token()), Instant.now())
                .orElseThrow(() -> ApiException.badRequest("유효하지 않거나 만료된 링크입니다."));

        // 토큰 소비를 원자적으로 (UPDATE ... WHERE used = false 의 갱신 행 수): 동시 요청 중 하나만 통과한다.
        if (resetTokens.markUsed(matched.getId()) != 1) {
            throw ApiException.badRequest("유효하지 않거나 만료된 링크입니다.");
        }

        User user = users.findById(matched.getUserId())
                .orElseThrow(() -> new IllegalStateException("User not found: " + matched.getUserId()));
        user.setPassword(encoder.encode(dto.password()));
        users.save(user);

        // 탈취된 세션이 비밀번호 재설정 뒤에도 살아 있지 않도록 모든 refresh 토큰을 폐기한다.
        refreshTokens.deleteAllByUserId(user.getId());
    }

    // ── GET /auth/me ──────────────────────────────────────────────────

    public Map<String, Object> getMe(String userId) {
        User user = users.findById(userId).orElseThrow(() -> ApiException.notFound(NO_USER));
        Map<String, Object> providers = new LinkedHashMap<>();
        providers.put("google", user.getGoogleId() != null);
        providers.put("kakao", user.getKakaoId() != null);
        providers.put("naver", user.getNaverId() != null);

        Map<String, Object> me = new LinkedHashMap<>();
        me.put("id", user.getId());
        me.put("email", user.getEmail());
        me.put("nickname", user.getNickname());
        me.put("role", roleName(user));
        me.put("createdAt", user.getCreatedAt());
        me.put("lastLoginAt", user.getLastLoginAt());
        me.put("hasPassword", user.getPassword() != null);
        me.put("emailVerified", user.getEmailVerified());
        me.put("providers", providers);
        me.put("inAppNotificationsEnabled", user.getInAppNotificationsEnabled());
        me.put("emailNotificationsEnabled", user.getEmailNotificationsEnabled());
        return me;
    }

    // ── PATCH /auth/password ──────────────────────────────────────────

    public TokenPair changePassword(String userId, ChangePasswordRequest dto) {
        User user = users.findById(userId).orElseThrow(() -> ApiException.notFound(NO_USER));

        if (user.getPassword() != null) {
            if (dto.currentPassword() == null || dto.currentPassword().isEmpty()) {
                throw ApiException.badRequest("현재 비밀번호를 입력해주세요.");
            }
            if (!passwordMatches(dto.currentPassword(), user.getPassword())) {
                throw ApiException.unauthorized("현재 비밀번호가 올바르지 않습니다.");
            }
        } else {
            if (dto.verifyToken() == null || dto.verifyToken().isEmpty()) {
                throw ApiException.badRequest("인증 토큰이 필요합니다.");
            }
            verifyPasswordSetupToken(dto.verifyToken(), userId);
        }

        user.setPassword(encoder.encode(dto.newPassword()));
        users.save(user);

        // Invalidate all refresh tokens
        refreshTokens.deleteAllByUserId(userId);

        // Issue new token pair
        return tokensForUser(user);
    }

    // ── POST /auth/password/setup-request ────────────────────────────

    public Map<String, Object> requestPasswordSetup(String userId) {
        User user = users.findById(userId).orElseThrow(() -> ApiException.notFound(NO_USER));
        if (user.getPassword() != null) throw ApiException.badRequest(ALREADY_SET);
        if (user.getEmail() == null) throw ApiException.badRequest(NEED_EMAIL);

        String normalized = user.getEmail().strip().toLowerCase(Locale.ROOT);

        String resendKey = "password_setup:resend:" + normalized;
        if (!redis.setIfAbsent(resendKey, "1", Duration.ofSeconds(RESEND_COOLDOWN))) {
            long remaining = Math.max(1, redis.ttl(resendKey));
            throw ApiException.tooManyRequests("인증코드 재전송은 " + remaining + "초 후에 가능합니다.");
        }

        String code = Integer.toString(100000 + RANDOM.nextInt(900000));
        String codeKey = "password_setup:code:" + normalized;

        // 시도 횟수 카운터는 초기화하지 않는다 (재전송으로 추측 횟수를 되살리지 못하게)
        redis.set(codeKey, code, Duration.ofSeconds(CODE_TTL));
        try {
            emailService.sendVerificationCode(user.getEmail(), code);
        } catch (RuntimeException e) {
            redis.delete(codeKey);
            redis.delete(resendKey);
            throw e;
        }

        return Map.of("message", "인증코드를 전송했습니다.");
    }

    // ── POST /auth/password/setup-verify ─────────────────────────────

    public Map<String, Object> verifyPasswordSetup(String userId, String code) {
        User user = users.findById(userId).orElseThrow(() -> ApiException.notFound(NO_USER));
        if (user.getPassword() != null) throw ApiException.badRequest(ALREADY_SET);
        if (user.getEmail() == null) throw ApiException.badRequest(NEED_EMAIL);

        String normalized = user.getEmail().strip().toLowerCase(Locale.ROOT);

        String codeKey = "password_setup:code:" + normalized;
        String attemptsKey = "password_setup:attempts:" + normalized;
        String dailyKey = "password_setup:daily:" + normalized;

        String stored = redis.get(codeKey).orElse(null);
        if (stored == null) throw ApiException.badRequest("인증코드가 만료되었습니다. 다시 요청해주세요.");

        // INCR 결과로 판정 + 이메일 단위 일일 총량 한도 + 상수 시간 비교 (EmailVerificationService 와 동일)
        long attempts = redis.incr(attemptsKey, (long) ATTEMPT_TTL);
        long daily = redis.incr(dailyKey, (long) EmailVerificationService.DAILY_TTL);
        if (attempts > MAX_ATTEMPTS || daily > EmailVerificationService.MAX_DAILY_ATTEMPTS) {
            throw ApiException.badRequest(ATTEMPTS_EXCEEDED);
        }

        if (!EmailVerificationService.constantTimeEquals(stored, code)) {
            long remaining = MAX_ATTEMPTS - attempts;
            throw ApiException.badRequest(remaining > 0
                    ? "인증코드가 올바르지 않습니다. (" + remaining + "회 남음)"
                    : ATTEMPTS_EXCEEDED);
        }

        if (!redis.delete(codeKey)) throw ApiException.badRequest("인증코드가 만료되었습니다. 다시 요청해주세요.");
        redis.delete(attemptsKey);

        // Issue verifyToken JWT (5min)
        Map<String, Object> claims = new LinkedHashMap<>();
        claims.put("purpose", "password_setup");
        claims.put(JwtService.TYP_CLAIM, "password_setup");
        String verifyToken = jwt.issueToken(claims, userId, Duration.ofMinutes(5));
        return Map.of("verifyToken", verifyToken);
    }

    private void verifyPasswordSetupToken(String token, String userId) {
        Optional<Claims> parsed = jwt.parse(token);
        if (parsed.isEmpty()) {
            throw ApiException.badRequest("인증 토큰이 만료되었거나 유효하지 않습니다.");
        }
        Claims claims = parsed.get();
        if (!"password_setup".equals(claims.get("purpose"))) {
            throw ApiException.badRequest("유효하지 않은 인증 토큰입니다.");
        }
        if (!userId.equals(claims.getSubject())) {
            throw ApiException.unauthorized("인증 토큰이 일치하지 않습니다.");
        }
    }

    // ── PATCH /auth/settings ──────────────────────────────────────────

    public Map<String, Object> updateSettings(String userId, UpdateSettingsRequest dto) {
        if (dto.inAppNotificationsEnabled() == null && dto.emailNotificationsEnabled() == null) {
            throw ApiException.badRequest("변경할 설정이 없습니다.");
        }
        User user = users.findById(userId).orElseThrow(() -> new IllegalStateException("User not found: " + userId));
        if (dto.inAppNotificationsEnabled() != null) user.setInAppNotificationsEnabled(dto.inAppNotificationsEnabled());
        if (dto.emailNotificationsEnabled() != null) user.setEmailNotificationsEnabled(dto.emailNotificationsEnabled());
        users.save(user);
        return Map.of("updated", true);
    }

    // ── PATCH /auth/nickname ──────────────────────────────────────────

    public TokenPair updateNickname(String userId, String rawNickname) {
        String nickname = assertNickname(rawNickname);
        User user = users.findById(userId).orElseThrow(() -> new IllegalStateException("User not found: " + userId));
        if (nickname.equals(user.getNickname())) {
            throw ApiException.badRequest("현재 닉네임과 동일합니다.");
        }
        user.setNickname(nickname);
        users.save(user);
        return tokensForUser(user);
    }

    // ── OAuth link / signup tokens ────────────────────────────────────

    private String sign(String payload) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(getLinkTokenSecret().getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal(payload.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static String envelope(String payload, String sig) {
        Map<String, Object> env = new LinkedHashMap<>();
        env.put("payload", payload);
        env.put("sig", sig);
        try {
            return JSON.writeValueAsString(env);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String json(Map<String, Object> m) {
        try {
            return JSON.writeValueAsString(m);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    public String createOAuthLinkToken(String userId, OAuthProvider provider) {
        getLinkTokenSecret();
        long iat = Instant.now().getEpochSecond();
        Map<String, Object> p = new LinkedHashMap<>();
        p.put("sub", userId);
        p.put("intent", "link");
        p.put("provider", provider.id());
        p.put("iat", iat);
        p.put("exp", iat + 300); // 5 min
        String payload = json(p);
        return Base64.getEncoder().encodeToString(envelope(payload, sign(payload)).getBytes(StandardCharsets.UTF_8));
    }

    private static boolean constantTimeEquals(String a, String b) {
        return MessageDigest.isEqual(a.getBytes(StandardCharsets.UTF_8), b.getBytes(StandardCharsets.UTF_8));
    }

    /** Returns the linking user's id, or empty when the token is invalid/expired/for another provider. */
    public Optional<String> verifyOAuthLinkToken(String token, OAuthProvider provider) {
        try {
            Map<String, String> env = JSON.readValue(
                    new String(Base64.getDecoder().decode(token), StandardCharsets.UTF_8), new TypeReference<>() {});
            String payload = env.get("payload");
            if (!constantTimeEquals(sign(payload), env.get("sig"))) return Optional.empty();
            Map<String, Object> data = JSON.readValue(payload, new TypeReference<>() {});
            if (!"link".equals(data.get("intent"))
                    || !provider.id().equals(data.get("provider"))
                    || ((Number) data.get("exp")).longValue() < Instant.now().getEpochSecond()) {
                return Optional.empty();
            }
            return Optional.of((String) data.get("sub"));
        } catch (Exception e) {
            return Optional.empty();
        }
    }

    public String createOAuthSignupToken(OAuthProvider provider, String providerId, String providerEmail) {
        long iat = Instant.now().getEpochSecond();
        Map<String, Object> p = new LinkedHashMap<>();
        p.put("intent", "oauth_signup");
        p.put("provider", provider.id());
        p.put("providerId", providerId);
        p.put("providerEmail", providerEmail);
        p.put("iat", iat);
        p.put("exp", iat + 600);
        String payload = json(p);
        return Base64.getUrlEncoder().withoutPadding()
                .encodeToString(envelope(payload, sign(payload)).getBytes(StandardCharsets.UTF_8));
    }

    private record SignupPayload(OAuthProvider provider, String providerId, String providerEmail) {}

    private Optional<SignupPayload> verifyOAuthSignupToken(String token) {
        try {
            Map<String, String> env = JSON.readValue(
                    new String(Base64.getUrlDecoder().decode(token), StandardCharsets.UTF_8), new TypeReference<>() {});
            String payload = env.get("payload");
            if (!constantTimeEquals(sign(payload), env.get("sig"))) return Optional.empty();
            Map<String, Object> data = JSON.readValue(payload, new TypeReference<>() {});
            Optional<OAuthProvider> provider = OAuthProvider.fromId((String) data.get("provider"));
            String providerId = (String) data.get("providerId");
            if (!"oauth_signup".equals(data.get("intent")) || provider.isEmpty()
                    || providerId == null || providerId.isEmpty()
                    || ((Number) data.get("exp")).longValue() < Instant.now().getEpochSecond()) {
                return Optional.empty();
            }
            return Optional.of(new SignupPayload(provider.get(), providerId, (String) data.get("providerEmail")));
        } catch (Exception e) {
            return Optional.empty();
        }
    }

    public TokenPair completeOAuthSignup(CompleteOAuthSignupRequest dto) {
        SignupPayload payload = verifyOAuthSignupToken(dto.token())
                .orElseThrow(() -> ApiException.badRequest("OAuth 가입 세션이 만료되었습니다."));

        User user = oauthAccounts.completeSignup(
                payload.provider(), payload.providerId(), payload.providerEmail(), assertNickname(dto.nickname()));

        if (!isAccountAccessible(user)) {
            throw ApiException.forbidden(SUSPENDED);
        }
        return tokensForUser(user);
    }

    public TokenPair updateEmail(String userId, UpdateEmailRequest dto) {
        String email = dto.email().strip().toLowerCase(Locale.ROOT);
        User user = users.findById(userId).orElseThrow(() -> new IllegalStateException("User not found: " + userId));

        // 탈취된 액세스 토큰만으로 이메일(= 계정 복구 수단)을 바꾸지 못하도록 재확인.
        // 이메일이 아직 없는 계정(소셜 전용의 이메일 등록 단계)은 새 이메일의 인증 코드 통과 마커만으로 등록한다
        // (password-setup 은 이메일이 있어야 시작되므로 verifyToken 을 받을 방법이 없다).
        if (user.getEmail() != null) {
            if (user.getPassword() != null) {
                if (dto.currentPassword() == null || dto.currentPassword().isEmpty()) {
                    throw ApiException.badRequest("현재 비밀번호를 입력해주세요.");
                }
                if (!passwordMatches(dto.currentPassword(), user.getPassword())) {
                    throw ApiException.unauthorized("현재 비밀번호가 올바르지 않습니다.");
                }
            } else {
                if (dto.verifyToken() == null || dto.verifyToken().isEmpty()) {
                    throw ApiException.badRequest("인증 토큰이 필요합니다.");
                }
                verifyPasswordSetupToken(dto.verifyToken(), userId);
            }
        }

        emailVerification.assertVerified(email);

        if (users.findFirstByEmailAndIdNot(email, userId).isPresent()) {
            throw ApiException.conflict("이미 사용 중인 이메일입니다.");
        }

        user.setEmail(email);
        user.setEmailVerified(true);
        users.save(user);

        // 기존 세션 전부 폐기 후 새 토큰 발급
        refreshTokens.deleteAllByUserId(userId);
        return tokensForUser(user);
    }

    // ── DELETE /auth/oauth/:provider ─────────────────────────────────

    public Map<String, Object> unlinkOAuth(String userId, OAuthProvider provider) {
        User user = users.findById(userId).orElseThrow(() -> ApiException.notFound(NO_USER));

        int others = 0;
        for (OAuthProvider p : OAuthProvider.values()) {
            if (p != provider && providerIdOf(user, p) != null) others++;
        }
        if (user.getPassword() == null && others == 0) {
            throw ApiException.conflict("LAST_LOGIN_METHOD");
        }

        switch (provider) {
            case GOOGLE -> user.setGoogleId(null);
            case KAKAO -> user.setKakaoId(null);
            case NAVER -> user.setNaverId(null);
        }
        users.save(user);
        return Map.of("unlinked", true);
    }

    private static String providerIdOf(User u, OAuthProvider p) {
        return switch (p) {
            case GOOGLE -> u.getGoogleId();
            case KAKAO -> u.getKakaoId();
            case NAVER -> u.getNaverId();
        };
    }

    // ── POST /auth/logout-all ─────────────────────────────────────────

    public Map<String, Object> logoutAll(String userId) {
        refreshTokens.deleteAllByUserId(userId);
        return Map.of("loggedOut", true);
    }

    // ── DELETE /auth/me ───────────────────────────────────────────────

    public Map<String, Object> deleteMe(String userId, DeleteMeRequest dto) {
        User user = users.findById(userId).orElseThrow(() -> ApiException.notFound(NO_USER));

        if (user.getPassword() != null) {
            if (dto.password() == null || dto.password().isEmpty()) {
                throw ApiException.badRequest("비밀번호를 입력해주세요.");
            }
            if (!passwordMatches(dto.password(), user.getPassword())) {
                throw ApiException.unauthorized("비밀번호가 올바르지 않습니다.");
            }
        } else {
            if (dto.verifyToken() == null || dto.verifyToken().isEmpty()) {
                throw ApiException.badRequest("인증 토큰이 필요합니다.");
            }
            verifyPasswordSetupToken(dto.verifyToken(), userId);
        }

        // Cancel active subscription (best-effort)
        try {
            UserSubscriptionCanceller canceller = subscriptionCanceller.getIfAvailable();
            if (canceller != null) canceller.cancelByUser(userId);
        } catch (RuntimeException e) {
            log.warn("cancelByUser failed for {}: {}", userId, e.toString());
        }

        // Invalidate all refresh tokens
        refreshTokens.deleteAllByUserId(userId);

        // Soft-delete
        user.setDeletedAt(Instant.now());
        users.save(user);

        return Map.of("deleted", true);
    }
}
