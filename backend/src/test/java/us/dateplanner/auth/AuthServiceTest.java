package us.dateplanner.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.jsonwebtoken.Claims;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import us.dateplanner.auth.AuthDtos.*;
import us.dateplanner.common.ApiException;
import us.dateplanner.config.AppProperties;
import us.dateplanner.config.SecurityProperties;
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

@SuppressWarnings("unchecked")
class AuthServiceTest {

    AuthUserRepository users = mock(AuthUserRepository.class);
    RefreshTokenRepository refreshTokens = mock(RefreshTokenRepository.class);
    PasswordResetTokenRepository resetTokens = mock(PasswordResetTokenRepository.class);
    OAuthLoginCodeRepository loginCodes = mock(OAuthLoginCodeRepository.class);
    AppProperties props = mock(AppProperties.class);
    EmailService emailService = mock(EmailService.class);
    EmailVerificationService emailVerification = mock(EmailVerificationService.class);
    OAuthAccountService oauthAccounts = mock(OAuthAccountService.class);
    ObjectProvider<UserSubscriptionCanceller> canceller = mock(ObjectProvider.class);
    FakeRedis redis = new FakeRedis(true);
    TurnstileService turnstile = mock(TurnstileService.class);
    final SecurityProperties.LoginLock lockCfg = new SecurityProperties.LoginLock(5, 600, 7200, 30, 20, 600, 86400, 0);
    JwtService jwt;
    AuthService service;
    BCryptPasswordEncoder bcrypt = new BCryptPasswordEncoder(10);

    @BeforeEach
    void setUp() {
        when(props.jwt()).thenReturn(new AppProperties.Jwt("test-secret-test-secret-test-secret-123456", "15m"));
        when(props.linkTokenSecret()).thenReturn("");
        jwt = new JwtService(props);
        when(users.save(any(User.class))).thenAnswer(i -> i.getArgument(0));
        when(refreshTokens.save(any(RefreshToken.class))).thenAnswer(i -> i.getArgument(0));
        when(resetTokens.save(any(PasswordResetToken.class))).thenAnswer(i -> {
            PasswordResetToken t = i.getArgument(0);
            if (t.getId() == null) t.setId("rt-id");
            return t;
        });
        service = newService(redis);
    }

    AuthService newService(FakeRedis r) {
        return newService(r.mock, lockCfg);
    }

    AuthService newService(RedisService store, SecurityProperties.LoginLock lock) {
        SecurityProperties sec = new SecurityProperties(new SecurityProperties.ClientIp(false, 1),
                new SecurityProperties.RateLimit(true, 1000, Map.of()), lock, new SecurityProperties.Turnstile(false),
                new SecurityProperties.LocalStore(1000), null);
        return new AuthService(users, refreshTokens, resetTokens, loginCodes, jwt, props, emailService,
                store, emailVerification, oauthAccounts, canceller, new LoginThrottle(store, sec), turnstile);
    }

    User user(String id, String email, String pw) {
        User u = new User();
        u.setId(id);
        u.setEmail(email);
        u.setNickname("닉네임");
        u.setPassword(pw == null ? null : bcrypt.encode(pw));
        u.setRole(Role.USER);
        u.setAdminReadOnly(false);
        u.setIsSuspended(false);
        return u;
    }

    void assertApi(Runnable r, HttpStatus status, String message) {
        assertThatThrownBy(r::run).isInstanceOfSatisfying(ApiException.class, e -> {
            assertThat(e.getStatus()).isEqualTo(status);
            assertThat(e.getMessage()).isEqualTo(message);
        });
    }

    // ── register ──────────────────────────────────────────────────

    @Test
    void registerNormalizesEmailHashesPasswordAndIssuesTokens() {
        when(users.findByEmail("a@b.com")).thenReturn(Optional.empty());
        TokenPair pair = service.register(new RegisterRequest(" A@B.com ", " 홍  길동 ", "password1", true, true));

        verify(emailVerification).assertVerified("a@b.com");
        ArgumentCaptor<User> saved = ArgumentCaptor.forClass(User.class);
        verify(users, org.mockito.Mockito.atLeastOnce()).save(saved.capture());
        User u = saved.getAllValues().get(0);
        assertThat(u.getEmail()).isEqualTo("a@b.com");
        assertThat(u.getNickname()).isEqualTo("홍 길동");
        assertThat(u.getEmailVerified()).isTrue();
        assertThat(bcrypt.matches("password1", u.getPassword())).isTrue();
        assertThat(pair.accessToken()).isNotBlank();
        assertThat(pair.refreshToken()).hasSize(80);
    }

    @Test
    void registerDuplicateEmailIs409() {
        when(users.findByEmail("a@b.com")).thenReturn(Optional.of(user("u", "a@b.com", "x")));
        assertApi(() -> service.register(new RegisterRequest("a@b.com", "닉네임", "password1", true, true)),
                HttpStatus.CONFLICT, "이미 사용 중인 이메일입니다.");
    }

    @Test
    void nicknameRulesKeepOriginalMessages() {
        assertApi(() -> service.assertNickname("a"), HttpStatus.BAD_REQUEST, "닉네임은 2자 이상 20자 이하로 입력해주세요.");
        assertApi(() -> service.assertNickname("a".repeat(21)), HttpStatus.BAD_REQUEST, "닉네임은 2자 이상 20자 이하로 입력해주세요.");
        assertApi(() -> service.assertNickname("ab!"), HttpStatus.BAD_REQUEST,
                "닉네임은 한글, 영문, 숫자, 공백, 밑줄(_), 하이픈(-)만 사용할 수 있으며, 첫 글자와 마지막 글자는 한글·영문·숫자여야 합니다.");
        assertApi(() -> service.assertNickname("_ab"), HttpStatus.BAD_REQUEST,
                "닉네임은 한글, 영문, 숫자, 공백, 밑줄(_), 하이픈(-)만 사용할 수 있으며, 첫 글자와 마지막 글자는 한글·영문·숫자여야 합니다.");
        assertApi(() -> service.assertNickname("12"), HttpStatus.BAD_REQUEST, "닉네임에는 한글 또는 영문이 하나 이상 포함되어야 합니다.");
        assertThat(service.assertNickname("  a_b-1  c ")).isEqualTo("a_b-1 c");
        assertThat(service.assertNickname("가나")).isEqualTo("가나");
    }

    // ── JWT claims / refresh token storage ───────────────────────

    @Test
    void accessTokenCarriesOriginalClaimsAndRefreshIsStoredAsSha256() {
        User u = user("u1", "a@b.com", "password1");
        u.setRole(Role.ADMIN);
        u.setAdminReadOnly(false);
        when(users.findByEmail("a@b.com")).thenReturn(Optional.of(u));

        TokenPair pair = service.adminLogin(new LoginRequest("a@b.com", "password1"), "ip");

        Claims c = jwt.parse(pair.accessToken()).orElseThrow();
        assertThat(c.getSubject()).isEqualTo("u1");
        assertThat(c.get("email")).isEqualTo("a@b.com");
        assertThat(c.get("nickname")).isEqualTo("닉네임");
        assertThat(c.get("role")).isEqualTo("ADMIN");
        assertThat(c.get("adminReadOnly")).isEqualTo(false);
        assertThat(c.get("publicDemo")).isNull();
        assertThat(c.getExpiration().getTime() - c.getIssuedAt().getTime()).isBetween(14 * 60_000L, 16 * 60_000L);

        ArgumentCaptor<RefreshToken> rt = ArgumentCaptor.forClass(RefreshToken.class);
        verify(refreshTokens).save(rt.capture());
        assertThat(rt.getValue().getToken()).isEqualTo(AuthService.hashToken(pair.refreshToken())).hasSize(64);
        assertThat(rt.getValue().getUserId()).isEqualTo("u1");
        assertThat(rt.getValue().getExpiresAt()).isBetween(
                Instant.now().plus(Duration.ofDays(30)).minusSeconds(60), Instant.now().plus(Duration.ofDays(30)).plusSeconds(60));
    }

    @Test
    void publicDemoSessionsAreShortLived() {
        User u = user("u1", "demo@b.com", "password1");
        u.setRole(Role.ADMIN);
        u.setAdminReadOnly(true);
        when(users.findByEmail("demo@b.com")).thenReturn(Optional.of(u));

        TokenPair pair = service.adminLogin(new LoginRequest("demo@b.com", "password1"), "ip");

        Claims c = jwt.parse(pair.accessToken()).orElseThrow();
        assertThat(c.get("publicDemo")).isEqualTo(true);
        assertThat(c.get("typ")).isEqualTo("access"); // must pass JwtAuthenticationFilter
        assertThat(c.getExpiration().getTime() - c.getIssuedAt().getTime()).isBetween(9 * 60_000L, 11 * 60_000L);
        ArgumentCaptor<RefreshToken> rt = ArgumentCaptor.forClass(RefreshToken.class);
        verify(refreshTokens).save(rt.capture());
        assertThat(rt.getValue().getExpiresAt()).isBefore(Instant.now().plus(Duration.ofMinutes(11)));
    }

    @Test
    void emailClaimOmittedWhenUserHasNoEmail() {
        User u = user("u1", null, "password1");
        when(users.findById("u1")).thenReturn(Optional.of(u));
        TokenPair pair = service.updateNickname("u1", "새닉네임");
        assertThat(jwt.parse(pair.accessToken()).orElseThrow().get("email")).isNull();
    }

    // ── login / lockout ──────────────────────────────────────────

    @Test
    void loginUnknownUserOrNoPasswordIs401() {
        when(users.findByEmail("a@b.com")).thenReturn(Optional.empty());
        assertApi(() -> service.login(new LoginRequest("a@b.com", "x"), "ip"),
                HttpStatus.UNAUTHORIZED, "이메일 또는 비밀번호가 올바르지 않습니다.");
        when(users.findByEmail("o@b.com")).thenReturn(Optional.of(user("u", "o@b.com", null)));
        assertApi(() -> service.login(new LoginRequest("o@b.com", "x"), "ip"),
                HttpStatus.UNAUTHORIZED, "이메일 또는 비밀번호가 올바르지 않습니다.");
    }

    @Test
    void fifthWrongPasswordLocksAndLockedLoginReportsMinutes() {
        when(users.findByEmail("a@b.com")).thenReturn(Optional.of(user("u", "a@b.com", "right")));
        LoginRequest bad = new LoginRequest("A@b.com", "wrong");
        for (int i = 0; i < 4; i++) {
            assertApi(() -> service.login(bad, "ip"), HttpStatus.UNAUTHORIZED, "이메일 또는 비밀번호가 올바르지 않습니다.");
        }
        assertThat(redis.ttl("login_fail:pair:a@b.com|ip")).isBetween(599L, 600L);
        assertApi(() -> service.login(bad, "ip"), HttpStatus.FORBIDDEN, "로그인 시도 횟수가 초과되었습니다. 10분 후 다시 시도해주세요.");
        assertThat(redis.has("login_lock:pair:a@b.com|ip")).isTrue();

        // the correct password is refused while locked
        assertApi(() -> service.login(new LoginRequest("a@b.com", "right"), "ip"),
                HttpStatus.FORBIDDEN, "일시적으로 로그인이 제한되었습니다. 10분 후 다시 시도해주세요.");
    }

    @Test
    void lockDoesNotAffectOtherIpsOrOtherEmails() {
        when(users.findByEmail("a@b.com")).thenReturn(Optional.of(user("u", "a@b.com", "right")));
        when(users.findByEmail("c@b.com")).thenReturn(Optional.of(user("c", "c@b.com", "right")));
        LoginRequest bad = new LoginRequest("a@b.com", "wrong");
        for (int i = 0; i < 5; i++) {
            assertThatThrownBy(() -> service.login(bad, "1.1.1.1")).isInstanceOf(ApiException.class);
        }
        assertThat(redis.has("login_lock:pair:a@b.com|1.1.1.1")).isTrue();

        // the real owner on another IP, and another account on the attacker's IP, still log in
        assertThat(service.login(new LoginRequest("a@b.com", "right"), "2.2.2.2").accessToken()).isNotBlank();
        assertThat(service.login(new LoginRequest("c@b.com", "right"), "1.1.1.1").accessToken()).isNotBlank();
    }

    @Test
    void lockExpiresAfterItsDuration() {
        long[] now = {0};
        RedisService clocked = RedisService.inMemory(1000, () -> now[0]);
        AuthService s = newService(clocked, lockCfg);
        when(users.findByEmail("a@b.com")).thenReturn(Optional.of(user("u", "a@b.com", "right")));
        for (int i = 0; i < 5; i++) {
            assertThatThrownBy(() -> s.login(new LoginRequest("a@b.com", "wrong"), "ip")).isInstanceOf(ApiException.class);
        }
        assertApi(() -> s.login(new LoginRequest("a@b.com", "right"), "ip"), HttpStatus.FORBIDDEN,
                "일시적으로 로그인이 제한되었습니다. 10분 후 다시 시도해주세요.");

        now[0] += Duration.ofMinutes(5).toNanos();
        assertApi(() -> s.login(new LoginRequest("a@b.com", "right"), "ip"), HttpStatus.FORBIDDEN,
                "일시적으로 로그인이 제한되었습니다. 5분 후 다시 시도해주세요.");

        now[0] += Duration.ofMinutes(5).toNanos() + 1;
        assertThat(s.login(new LoginRequest("a@b.com", "right"), "ip").accessToken()).isNotBlank();
    }

    @Test
    void repeatedLocksBackOffExponentiallyUpToTheCap() {
        long[] now = {0};
        RedisService clocked = RedisService.inMemory(1000, () -> now[0]);
        SecurityProperties sec = new SecurityProperties(new SecurityProperties.ClientIp(false, 1),
                new SecurityProperties.RateLimit(true, 1000, Map.of()),
                new SecurityProperties.LoginLock(2, 600, 2400, 1000, 1000, 600, 86400, 0),
                new SecurityProperties.Turnstile(false), new SecurityProperties.LocalStore(1000), null);
        LoginThrottle t = new LoginThrottle(clocked, sec);
        long[] expected = {600, 1200, 2400, 2400};
        for (long exp : expected) {
            assertThat(t.recordFailure("a@b.com", "ip")).isZero();
            assertThat(t.recordFailure("a@b.com", "ip")).isEqualTo(exp);
            now[0] += Duration.ofSeconds(exp).toNanos() + 1;
        }
    }

    @Test
    void manyFailuresFromOneIpLockThatIpForEveryAccount() {
        when(users.findByEmail(anyString())).thenReturn(Optional.empty());
        for (int i = 0; i < 30; i++) {
            int n = i;
            assertThatThrownBy(() -> service.login(new LoginRequest("user" + n + "@b.com", "x"), "9.9.9.9"))
                    .isInstanceOf(ApiException.class);
        }
        assertApi(() -> service.login(new LoginRequest("fresh@b.com", "x"), "9.9.9.9"), HttpStatus.FORBIDDEN,
                "일시적으로 로그인이 제한되었습니다. 10분 후 다시 시도해주세요.");
        // another IP is untouched
        assertApi(() -> service.login(new LoginRequest("fresh@b.com", "x"), "8.8.8.8"), HttpStatus.UNAUTHORIZED,
                "이메일 또는 비밀번호가 올바르지 않습니다.");
    }

    @Test
    void distributedFailuresAgainstOneEmailLockThatEmailForAllIps() {
        when(users.findByEmail("a@b.com")).thenReturn(Optional.of(user("u", "a@b.com", "right")));
        for (int i = 0; i < 20; i++) {
            String ip = "10.0.0." + i;
            assertThatThrownBy(() -> service.login(new LoginRequest("a@b.com", "wrong"), ip)).isInstanceOf(ApiException.class);
        }
        assertApi(() -> service.login(new LoginRequest("a@b.com", "right"), "10.9.9.9"), HttpStatus.FORBIDDEN,
                "일시적으로 로그인이 제한되었습니다. 10분 후 다시 시도해주세요.");
    }

    @Test
    void unknownEmailsAreLockedWithTheSameWordingAsKnownOnes() {
        when(users.findByEmail("ghost@b.com")).thenReturn(Optional.empty());
        LoginRequest bad = new LoginRequest("ghost@b.com", "x");
        for (int i = 0; i < 4; i++) {
            assertApi(() -> service.login(bad, "ip"), HttpStatus.UNAUTHORIZED, "이메일 또는 비밀번호가 올바르지 않습니다.");
        }
        assertApi(() -> service.login(bad, "ip"), HttpStatus.FORBIDDEN, "로그인 시도 횟수가 초과되었습니다. 10분 후 다시 시도해주세요.");
        assertApi(() -> service.login(bad, "ip"), HttpStatus.FORBIDDEN, "일시적으로 로그인이 제한되었습니다. 10분 후 다시 시도해주세요.");
    }

    @Test
    void unknownEmailStillPaysForABcryptComparison() {
        when(users.findByEmail("ghost@b.com")).thenReturn(Optional.empty());
        long start = System.nanoTime();
        assertThatThrownBy(() -> service.login(new LoginRequest("ghost@b.com", "x"), "ip")).isInstanceOf(ApiException.class);
        long ms = (System.nanoTime() - start) / 1_000_000;
        assertThat(ms).as("a BCrypt(10) comparison takes tens of ms").isGreaterThanOrEqualTo(15);
    }

    @Test
    void adminLoginUsesTheSameLockout() {
        User admin = user("a", "admin@b.com", "right");
        admin.setRole(Role.ADMIN);
        when(users.findByEmail("admin@b.com")).thenReturn(Optional.of(admin));
        for (int i = 0; i < 5; i++) {
            assertThatThrownBy(() -> service.adminLogin(new LoginRequest("admin@b.com", "wrong"), "ip")).isInstanceOf(ApiException.class);
        }
        assertApi(() -> service.adminLogin(new LoginRequest("admin@b.com", "right"), "ip"), HttpStatus.FORBIDDEN,
                "일시적으로 로그인이 제한되었습니다. 10분 후 다시 시도해주세요.");
    }

    @Test
    void successfulLoginClearsFailCounterAndUpdatesLastLogin() {
        User u = user("u", "a@b.com", "right");
        when(users.findByEmail("a@b.com")).thenReturn(Optional.of(u));
        assertApi(() -> service.login(new LoginRequest("a@b.com", "wrong"), "ip"), HttpStatus.UNAUTHORIZED,
                "이메일 또는 비밀번호가 올바르지 않습니다.");
        service.login(new LoginRequest("a@b.com", "right"), "ip");
        assertThat(redis.has("login_fail:pair:a@b.com|ip")).isFalse();
        assertThat(u.getLastLoginAt()).isNotNull();
    }

    @Test
    void suspendedOrDeletedAccountIs403OnlyAfterPasswordCheck() {
        User u = user("u", "a@b.com", "right");
        u.setIsSuspended(true);
        when(users.findByEmail("a@b.com")).thenReturn(Optional.of(u));
        assertApi(() -> service.login(new LoginRequest("a@b.com", "right"), "ip"),
                HttpStatus.FORBIDDEN, "정지되었거나 탈퇴한 계정입니다.");
        assertApi(() -> service.login(new LoginRequest("a@b.com", "wrong"), "ip"),
                HttpStatus.UNAUTHORIZED, "이메일 또는 비밀번호가 올바르지 않습니다.");
    }

    @Test
    void adminLoginRejectsNonAdminAsBadCredentialsAndCountsFailure() {
        when(users.findByEmail("a@b.com")).thenReturn(Optional.of(user("u", "a@b.com", "right")));
        assertApi(() -> service.adminLogin(new LoginRequest("a@b.com", "right"), "ip"),
                HttpStatus.UNAUTHORIZED, "이메일 또는 비밀번호가 올바르지 않습니다.");
        assertThat(redis.value("login_fail:pair:a@b.com|ip")).isEqualTo("1");
    }

    // ── refresh / logout ─────────────────────────────────────────

    private RefreshToken stored(String id, String userId, Instant exp) {
        RefreshToken t = new RefreshToken();
        t.setId(id);
        t.setUserId(userId);
        t.setExpiresAt(exp);
        return t;
    }

    @Test
    void refreshRotatesTokenByHashAndIssuesNewPair() {
        String raw = "raw-refresh";
        when(refreshTokens.findByToken(AuthService.hashToken(raw)))
                .thenReturn(Optional.of(stored("r1", "u1", Instant.now().plusSeconds(60))));
        when(refreshTokens.deleteByIdReturningCount("r1")).thenReturn(1);
        when(users.findById("u1")).thenReturn(Optional.of(user("u1", "a@b.com", "x")));

        TokenPair pair = service.refreshTokens(raw);

        assertThat(pair.refreshToken()).isNotEqualTo(raw);
        verify(refreshTokens).deleteByIdReturningCount("r1");
    }

    @Test
    void refreshReuseExpiredOrUnknownIs401() {
        when(refreshTokens.findByToken(anyString())).thenReturn(Optional.empty());
        assertApi(() -> service.refreshTokens("x"), HttpStatus.UNAUTHORIZED, "유효하지 않거나 만료된 토큰입니다.");

        // concurrent reuse: row already deleted by someone else
        when(refreshTokens.findByToken(AuthService.hashToken("dup")))
                .thenReturn(Optional.of(stored("r2", "u1", Instant.now().plusSeconds(60))));
        when(refreshTokens.deleteByIdReturningCount("r2")).thenReturn(0);
        assertApi(() -> service.refreshTokens("dup"), HttpStatus.UNAUTHORIZED, "유효하지 않거나 만료된 토큰입니다.");

        when(refreshTokens.findByToken(AuthService.hashToken("old")))
                .thenReturn(Optional.of(stored("r3", "u1", Instant.now().minusSeconds(1))));
        when(refreshTokens.deleteByIdReturningCount("r3")).thenReturn(1);
        assertApi(() -> service.refreshTokens("old"), HttpStatus.UNAUTHORIZED, "유효하지 않거나 만료된 토큰입니다.");
    }

    @Test
    void refreshForSuspendedUserIs403() {
        when(refreshTokens.findByToken(AuthService.hashToken("t")))
                .thenReturn(Optional.of(stored("r4", "u1", Instant.now().plusSeconds(60))));
        when(refreshTokens.deleteByIdReturningCount("r4")).thenReturn(1);
        User u = user("u1", "a@b.com", "x");
        u.setDeletedAt(Instant.now());
        when(users.findById("u1")).thenReturn(Optional.of(u));
        assertApi(() -> service.refreshTokens("t"), HttpStatus.FORBIDDEN, "정지되었거나 탈퇴한 계정입니다.");
    }

    @Test
    void logoutDeletesHashedTokenWithoutErrorWhenMissing() {
        service.logout("raw");
        verify(refreshTokens).deleteByTokenValue(AuthService.hashToken("raw"));
    }

    // ── forgot / reset password ──────────────────────────────────

    @Test
    void forgotPasswordUnknownEmailIsSilentNoOp() {
        when(users.findByEmail("no@b.com")).thenReturn(Optional.empty());
        service.forgotPassword(new ForgotPasswordRequest("no@b.com"), "ip");
        verify(emailService, never()).sendPasswordReset(anyString(), anyString());
    }

    @Test
    void forgotPasswordForOauthOnlyAccountSendsReminder() {
        User u = user("u", "a@b.com", null);
        u.setGoogleId("g");
        u.setNaverId("n");
        when(users.findByEmail("a@b.com")).thenReturn(Optional.of(u));
        service.forgotPassword(new ForgotPasswordRequest("a@b.com"), "ip");
        verify(emailService).sendOauthAccountReminder("a@b.com", List.of("Google", "Naver"));
        verify(resetTokens, never()).save(any());
    }

    @Test
    void forgotPasswordStoresHashedOneHourTokenAndMailsRawToken() {
        when(users.findByEmail("a@b.com")).thenReturn(Optional.of(user("u", "a@b.com", "pw")));
        service.forgotPassword(new ForgotPasswordRequest("a@b.com"), "ip");

        ArgumentCaptor<String> raw = ArgumentCaptor.forClass(String.class);
        verify(emailService).sendPasswordReset(eq("a@b.com"), raw.capture());
        ArgumentCaptor<PasswordResetToken> saved = ArgumentCaptor.forClass(PasswordResetToken.class);
        verify(resetTokens).save(saved.capture());
        assertThat(raw.getValue()).hasSize(64);
        assertThat(saved.getValue().getToken()).isEqualTo(AuthService.hashToken(raw.getValue()));
        assertThat(saved.getValue().getExpiresAt()).isBetween(
                Instant.now().plus(Duration.ofMinutes(59)), Instant.now().plus(Duration.ofMinutes(61)));
    }

    @Test
    void forgotPasswordMailFailureDeletesTokenAndRethrows() {
        when(users.findByEmail("a@b.com")).thenReturn(Optional.of(user("u", "a@b.com", "pw")));
        doThrow(new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "x")).when(emailService).sendPasswordReset(anyString(), anyString());
        assertThatThrownBy(() -> service.forgotPassword(new ForgotPasswordRequest("a@b.com"), "ip"))
                .isInstanceOf(ApiException.class);
        verify(resetTokens).deleteById("rt-id");
    }

    @Test
    void resetPasswordUpdatesPasswordAndMarksTokenUsed() {
        PasswordResetToken t = new PasswordResetToken();
        t.setId("rt");
        t.setUserId("u1");
        when(resetTokens.findFirstByTokenAndUsedFalseAndExpiresAtAfter(eq(AuthService.hashToken("tok")), any(Instant.class)))
                .thenReturn(Optional.of(t));
        User u = user("u1", "a@b.com", "old");
        when(users.findById("u1")).thenReturn(Optional.of(u));

        when(resetTokens.markUsed("rt")).thenReturn(1);

        service.resetPassword(new ResetPasswordRequest("tok", "newpass1"));

        assertThat(bcrypt.matches("newpass1", u.getPassword())).isTrue();
        verify(resetTokens).markUsed("rt");
        // every session of the account is revoked after a reset
        verify(refreshTokens).deleteAllByUserId("u1");
    }

    @Test
    void resetPasswordTokenCanBeConsumedOnlyOnce() {
        PasswordResetToken t = new PasswordResetToken();
        t.setId("rt");
        t.setUserId("u1");
        when(resetTokens.findFirstByTokenAndUsedFalseAndExpiresAtAfter(anyString(), any(Instant.class)))
                .thenReturn(Optional.of(t));
        when(users.findById("u1")).thenReturn(Optional.of(user("u1", "a@b.com", "old")));
        when(resetTokens.markUsed("rt")).thenReturn(1, 0); // the second (racing) request loses

        service.resetPassword(new ResetPasswordRequest("tok", "newpass1"));
        assertApi(() -> service.resetPassword(new ResetPasswordRequest("tok", "newpass2")),
                HttpStatus.BAD_REQUEST, "유효하지 않거나 만료된 링크입니다.");
        verify(users, org.mockito.Mockito.times(1)).save(any(User.class));
        verify(refreshTokens, org.mockito.Mockito.times(1)).deleteAllByUserId("u1");
    }

    @Test
    void resetPasswordInvalidTokenIs400() {
        when(resetTokens.findFirstByTokenAndUsedFalseAndExpiresAtAfter(anyString(), any())).thenReturn(Optional.empty());
        assertApi(() -> service.resetPassword(new ResetPasswordRequest("tok", "newpass1")),
                HttpStatus.BAD_REQUEST, "유효하지 않거나 만료된 링크입니다.");
    }

    // ── change password / password setup ─────────────────────────

    @Test
    void changePasswordRequiresAndChecksCurrentPassword() {
        User u = user("u1", "a@b.com", "current1");
        when(users.findById("u1")).thenReturn(Optional.of(u));
        assertApi(() -> service.changePassword("u1", new ChangePasswordRequest(null, "newpass12", null)),
                HttpStatus.BAD_REQUEST, "현재 비밀번호를 입력해주세요.");
        assertApi(() -> service.changePassword("u1", new ChangePasswordRequest("nope", "newpass12", null)),
                HttpStatus.UNAUTHORIZED, "현재 비밀번호가 올바르지 않습니다.");

        TokenPair pair = service.changePassword("u1", new ChangePasswordRequest("current1", "newpass12", null));
        assertThat(pair.accessToken()).isNotBlank();
        assertThat(bcrypt.matches("newpass12", u.getPassword())).isTrue();
        verify(refreshTokens).deleteAllByUserId("u1");
    }

    @Test
    void passwordSetupFlowIssuesVerifyTokenAcceptedByChangePassword() {
        User oauthOnly = user("u1", "A@b.com", null);
        when(users.findById("u1")).thenReturn(Optional.of(oauthOnly));

        service.requestPasswordSetup("u1");
        ArgumentCaptor<String> code = ArgumentCaptor.forClass(String.class);
        verify(emailService).sendVerificationCode(eq("A@b.com"), code.capture());
        assertThat(redis.ttl("password_setup:code:a@b.com")).isBetween(299L, 300L);
        assertThat(redis.ttl("password_setup:resend:a@b.com")).isBetween(59L, 60L);

        // cooldown
        assertThatThrownBy(() -> service.requestPasswordSetup("u1")).isInstanceOfSatisfying(ApiException.class, e -> {
            assertThat(e.getStatus()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
            assertThat(e.getMessage()).matches("인증코드 재전송은 (59|60)초 후에 가능합니다\\.");
        });

        String wrong = code.getValue().equals("111111") ? "222222" : "111111";
        assertApi(() -> service.verifyPasswordSetup("u1", wrong), HttpStatus.BAD_REQUEST, "인증코드가 올바르지 않습니다. (4회 남음)");

        String verifyToken = (String) service.verifyPasswordSetup("u1", code.getValue()).get("verifyToken");
        Claims c = jwt.parse(verifyToken).orElseThrow();
        assertThat(c.getSubject()).isEqualTo("u1");
        assertThat(c.get("purpose")).isEqualTo("password_setup");
        assertThat(c.getExpiration().getTime() - c.getIssuedAt().getTime()).isBetween(4 * 60_000L, 6 * 60_000L);
        assertThat(redis.has("password_setup:code:a@b.com")).isFalse();
        assertThat(c.get("typ")).isEqualTo("password_setup");

        service.changePassword("u1", new ChangePasswordRequest(null, "newpass12", verifyToken));
        assertThat(bcrypt.matches("newpass12", oauthOnly.getPassword())).isTrue();
    }

    @Test
    void passwordSetupGuards() {
        when(users.findById("has")).thenReturn(Optional.of(user("has", "a@b.com", "pw")));
        assertApi(() -> service.requestPasswordSetup("has"), HttpStatus.BAD_REQUEST, "이미 비밀번호가 설정된 계정입니다.");
        assertApi(() -> service.verifyPasswordSetup("has", "123456"), HttpStatus.BAD_REQUEST, "이미 비밀번호가 설정된 계정입니다.");
        when(users.findById("noemail")).thenReturn(Optional.of(user("noemail", null, null)));
        assertApi(() -> service.requestPasswordSetup("noemail"), HttpStatus.BAD_REQUEST, "비밀번호 설정을 위해 먼저 이메일을 등록해주세요.");
        when(users.findById("missing")).thenReturn(Optional.empty());
        assertApi(() -> service.requestPasswordSetup("missing"), HttpStatus.NOT_FOUND, "사용자를 찾을 수 없습니다.");
    }

    @Test
    void verifyTokenChecks() {
        User oauthOnly = user("u1", "a@b.com", null);
        when(users.findById("u1")).thenReturn(Optional.of(oauthOnly));
        ChangePasswordRequest noToken = new ChangePasswordRequest(null, "newpass12", null);
        assertApi(() -> service.changePassword("u1", noToken), HttpStatus.BAD_REQUEST, "인증 토큰이 필요합니다.");

        assertApi(() -> service.changePassword("u1", new ChangePasswordRequest(null, "newpass12", "garbage")),
                HttpStatus.BAD_REQUEST, "인증 토큰이 만료되었거나 유효하지 않습니다.");

        String access = jwt.issueAccessToken(Map.of("role", "USER"), "u1"); // a normal access token has no purpose
        assertApi(() -> service.changePassword("u1", new ChangePasswordRequest(null, "newpass12", access)),
                HttpStatus.BAD_REQUEST, "유효하지 않은 인증 토큰입니다.");

        String other = jwt.issueToken(Map.of("purpose", "password_setup"), "someone-else", Duration.ofMinutes(5));
        assertApi(() -> service.changePassword("u1", new ChangePasswordRequest(null, "newpass12", other)),
                HttpStatus.UNAUTHORIZED, "인증 토큰이 일치하지 않습니다.");
    }

    // ── settings / nickname / email ──────────────────────────────

    @Test
    void updateSettingsRequiresAtLeastOneField() {
        assertApi(() -> service.updateSettings("u", new UpdateSettingsRequest(null, null)),
                HttpStatus.BAD_REQUEST, "변경할 설정이 없습니다.");
        User u = user("u", "a@b.com", "x");
        when(users.findById("u")).thenReturn(Optional.of(u));
        assertThat(service.updateSettings("u", new UpdateSettingsRequest(false, null))).isEqualTo(Map.of("updated", true));
        assertThat(u.getInAppNotificationsEnabled()).isFalse();
    }

    @Test
    void updateNicknameSameNicknameIs400() {
        when(users.findById("u")).thenReturn(Optional.of(user("u", "a@b.com", "x")));
        assertApi(() -> service.updateNickname("u", " 닉네임 "), HttpStatus.BAD_REQUEST, "현재 닉네임과 동일합니다.");
    }

    @Test
    void updateEmailChecksPasswordVerificationAndUniqueness() {
        User u = user("u", "old@b.com", "pw12345678");
        when(users.findById("u")).thenReturn(Optional.of(u));
        when(users.findFirstByEmailAndIdNot("n@b.com", "u")).thenReturn(Optional.of(user("other", "n@b.com", "x")));
        assertApi(() -> service.updateEmail("u", new UpdateEmailRequest("N@b.com", "pw12345678", null)),
                HttpStatus.CONFLICT, "이미 사용 중인 이메일입니다.");
        verify(emailVerification).assertVerified("n@b.com");

        when(users.findFirstByEmailAndIdNot("m@b.com", "u")).thenReturn(Optional.empty());
        service.updateEmail("u", new UpdateEmailRequest("m@b.com", "pw12345678", null));
        assertThat(u.getEmail()).isEqualTo("m@b.com");
        assertThat(u.getEmailVerified()).isTrue();
        // all old sessions are revoked, the caller gets a fresh pair
        verify(refreshTokens).deleteAllByUserId("u");
    }

    @Test
    void updateEmailForAccountWithoutEmailNeedsOnlyTheVerifiedMarker() {
        User noEmail = user("n", null, null);
        when(users.findById("n")).thenReturn(Optional.of(noEmail));
        when(users.findFirstByEmailAndIdNot("m@b.com", "n")).thenReturn(Optional.empty());

        TokenPair pair = service.updateEmail("n", new UpdateEmailRequest("M@b.com"));

        verify(emailVerification).assertVerified("m@b.com");
        assertThat(noEmail.getEmail()).isEqualTo("m@b.com");
        assertThat(pair.accessToken()).isNotBlank();
        verify(refreshTokens).deleteAllByUserId("n");
    }

    @Test
    void updateEmailNeedsTheCurrentPasswordOrThePasswordSetupToken() {
        User withPw = user("u", "old@b.com", "pw12345678");
        when(users.findById("u")).thenReturn(Optional.of(withPw));
        assertApi(() -> service.updateEmail("u", new UpdateEmailRequest("m@b.com")),
                HttpStatus.BAD_REQUEST, "현재 비밀번호를 입력해주세요.");
        assertApi(() -> service.updateEmail("u", new UpdateEmailRequest("m@b.com", "wrong", null)),
                HttpStatus.UNAUTHORIZED, "현재 비밀번호가 올바르지 않습니다.");

        User social = user("s", "old@b.com", null);
        when(users.findById("s")).thenReturn(Optional.of(social));
        assertApi(() -> service.updateEmail("s", new UpdateEmailRequest("m@b.com")),
                HttpStatus.BAD_REQUEST, "인증 토큰이 필요합니다.");
        assertApi(() -> service.updateEmail("s", new UpdateEmailRequest("m@b.com", null, "garbage")),
                HttpStatus.BAD_REQUEST, "인증 토큰이 만료되었거나 유효하지 않습니다.");
        String token = jwt.issueToken(Map.of("purpose", "password_setup"), "s", Duration.ofMinutes(5));
        service.updateEmail("s", new UpdateEmailRequest("m@b.com", null, token));
        assertThat(social.getEmail()).isEqualTo("m@b.com");
        // nothing was changed by the rejected attempts
        verify(users, org.mockito.Mockito.times(1)).save(any(User.class));
    }

    @Test
    void checkEmailAvailabilityAndAssert() {
        when(users.findByEmail("a@b.com")).thenReturn(Optional.of(user("u", "a@b.com", "x")));
        assertThat(service.checkEmailAvailability(" A@b.com ")).isEqualTo(
                Map.of("available", false, "message", "이미 사용 중인 이메일입니다."));
        assertThat(service.checkEmailAvailability("new@b.com")).isEqualTo(
                Map.of("available", true, "message", "사용 가능한 이메일입니다."));
        assertApi(() -> service.assertEmailAvailable("a@b.com"), HttpStatus.CONFLICT, "이미 사용 중인 이메일입니다.");
    }

    @Test
    void getMeShapeHasProvidersAndHasPassword() {
        User u = user("u", "a@b.com", null);
        u.setGoogleId("g");
        when(users.findById("u")).thenReturn(Optional.of(u));
        Map<String, Object> me = service.getMe("u");
        assertThat(me).containsEntry("hasPassword", false).containsEntry("role", "USER");
        assertThat(me.get("providers")).isEqualTo(Map.of("google", true, "kakao", false, "naver", false));
        assertThat(me).doesNotContainKeys("password", "googleId");
        when(users.findById("none")).thenReturn(Optional.empty());
        assertApi(() -> service.getMe("none"), HttpStatus.NOT_FOUND, "사용자를 찾을 수 없습니다.");
    }

    // ── OAuth tokens / codes ─────────────────────────────────────

    @Test
    void linkTokenRoundTripAndRejections() {
        String token = service.createOAuthLinkToken("u1", OAuthProvider.KAKAO);
        assertThat(service.verifyOAuthLinkToken(token, OAuthProvider.KAKAO)).contains("u1");
        assertThat(service.verifyOAuthLinkToken(token, OAuthProvider.GOOGLE)).isEmpty();
        assertThat(service.verifyOAuthLinkToken(token + "x", OAuthProvider.KAKAO)).isEmpty();
        assertThat(service.verifyOAuthLinkToken("not-base64!!", OAuthProvider.KAKAO)).isEmpty();
    }

    @Test
    void linkTokenUsesLinkSecretWhenSetSoJwtSecretOnlyTokensFail() {
        String token = service.createOAuthLinkToken("u1", OAuthProvider.GOOGLE);
        when(props.linkTokenSecret()).thenReturn("another-link-secret");
        assertThat(service.verifyOAuthLinkToken(token, OAuthProvider.GOOGLE)).isEmpty();
    }

    @Test
    void signupTokenRoundTripThroughCompleteSignup() {
        String token = service.createOAuthSignupToken(OAuthProvider.NAVER, "nid", "n@b.com");
        assertThat(token).doesNotContain("+", "/", "=");
        User created = user("new", "n@b.com", null);
        when(oauthAccounts.completeSignup(OAuthProvider.NAVER, "nid", "n@b.com", "닉네임")).thenReturn(created);

        TokenPair pair = service.completeOAuthSignup(new CompleteOAuthSignupRequest(token, "닉네임"));
        assertThat(pair.accessToken()).isNotBlank();

        assertApi(() -> service.completeOAuthSignup(new CompleteOAuthSignupRequest("bad", "닉네임")),
                HttpStatus.BAD_REQUEST, "OAuth 가입 세션이 만료되었습니다.");
    }

    @Test
    void signupTokenWithNullEmailSurvives() {
        String token = service.createOAuthSignupToken(OAuthProvider.KAKAO, "kid", null);
        when(oauthAccounts.completeSignup(OAuthProvider.KAKAO, "kid", null, "닉네임")).thenReturn(user("n", null, null));
        service.completeOAuthSignup(new CompleteOAuthSignupRequest(token, "닉네임"));
    }

    @Test
    void oauthLoginCodeIsStoredHashedFor60sAndExchangedOnce() {
        when(loginCodes.save(any(OAuthLoginCode.class))).thenAnswer(i -> i.getArgument(0));
        String raw = service.createOAuthLoginCode("u1", false, null);
        ArgumentCaptor<OAuthLoginCode> saved = ArgumentCaptor.forClass(OAuthLoginCode.class);
        verify(loginCodes).save(saved.capture());
        assertThat(saved.getValue().getCode()).isEqualTo(AuthService.hashToken(raw));
        assertThat(saved.getValue().getExpiresAt()).isBetween(Instant.now().plusSeconds(55), Instant.now().plusSeconds(61));

        OAuthLoginCode stored = saved.getValue();
        stored.setId("c1");
        when(loginCodes.findByCode(AuthService.hashToken(raw))).thenReturn(Optional.of(stored));
        when(loginCodes.deleteByIdReturningCount("c1")).thenReturn(1, 0);
        when(users.findById("u1")).thenReturn(Optional.of(user("u1", "a@b.com", null)));

        assertThat(service.exchangeOAuthLoginCode(raw).accessToken()).isNotBlank();
        assertApi(() -> service.exchangeOAuthLoginCode(raw), HttpStatus.UNAUTHORIZED, "유효하지 않거나 만료된 코드입니다.");
        assertApi(() -> service.exchangeOAuthLoginCode("unknown"), HttpStatus.UNAUTHORIZED, "유효하지 않거나 만료된 코드입니다.");
    }

    @Test
    void oauthLoginCodeRefusedForSuspendedAccount() {
        assertApi(() -> service.createOAuthLoginCode("u", true, null), HttpStatus.FORBIDDEN, "정지되었거나 탈퇴한 계정입니다.");
        assertApi(() -> service.createOAuthLoginCode("u", false, Instant.now()), HttpStatus.FORBIDDEN, "정지되었거나 탈퇴한 계정입니다.");
    }

    @Test
    void expiredOauthCodeIs401() {
        OAuthLoginCode c = new OAuthLoginCode();
        c.setId("c2");
        c.setUserId("u1");
        c.setExpiresAt(Instant.now().minusSeconds(1));
        when(loginCodes.findByCode(AuthService.hashToken("old"))).thenReturn(Optional.of(c));
        when(loginCodes.deleteByIdReturningCount("c2")).thenReturn(1);
        assertApi(() -> service.exchangeOAuthLoginCode("old"), HttpStatus.UNAUTHORIZED, "유효하지 않거나 만료된 코드입니다.");
    }

    // ── unlink / logout-all / delete ─────────────────────────────

    @Test
    void unlinkLastLoginMethodIs409AndOtherwiseClearsProvider() {
        User only = user("u", "a@b.com", null);
        only.setGoogleId("g");
        when(users.findById("u")).thenReturn(Optional.of(only));
        assertApi(() -> service.unlinkOAuth("u", OAuthProvider.GOOGLE), HttpStatus.CONFLICT, "LAST_LOGIN_METHOD");

        only.setKakaoId("k");
        assertThat(service.unlinkOAuth("u", OAuthProvider.GOOGLE)).isEqualTo(Map.of("unlinked", true));
        assertThat(only.getGoogleId()).isNull();
    }

    @Test
    void logoutAllDeletesAllRefreshTokens() {
        assertThat(service.logoutAll("u")).isEqualTo(Map.of("loggedOut", true));
        verify(refreshTokens).deleteAllByUserId("u");
    }

    @Test
    void deleteMeChecksPasswordCancelsSubscriptionAndSoftDeletes() {
        User u = user("u", "a@b.com", "pw12345678");
        when(users.findById("u")).thenReturn(Optional.of(u));
        UserSubscriptionCanceller c = mock(UserSubscriptionCanceller.class);
        when(canceller.getIfAvailable()).thenReturn(c);

        assertApi(() -> service.deleteMe("u", new DeleteMeRequest(null, null)), HttpStatus.BAD_REQUEST, "비밀번호를 입력해주세요.");
        assertApi(() -> service.deleteMe("u", new DeleteMeRequest("bad", null)), HttpStatus.UNAUTHORIZED, "비밀번호가 올바르지 않습니다.");

        assertThat(service.deleteMe("u", new DeleteMeRequest("pw12345678", null))).isEqualTo(Map.of("deleted", true));
        verify(c).cancelByUser("u");
        verify(refreshTokens).deleteAllByUserId("u");
        assertThat(u.getDeletedAt()).isNotNull();
    }

    @Test
    void deleteMeSwallowsSubscriptionCancellationFailure() {
        User u = user("u", "a@b.com", "pw12345678");
        when(users.findById("u")).thenReturn(Optional.of(u));
        UserSubscriptionCanceller c = mock(UserSubscriptionCanceller.class);
        doThrow(new RuntimeException("toss down")).when(c).cancelByUser("u");
        when(canceller.getIfAvailable()).thenReturn(c);

        service.deleteMe("u", new DeleteMeRequest("pw12345678", null));
        assertThat(u.getDeletedAt()).isNotNull();
    }

    @Test
    void deleteMeForOauthOnlyUserNeedsVerifyToken() {
        when(users.findById("u")).thenReturn(Optional.of(user("u", "a@b.com", null)));
        assertApi(() -> service.deleteMe("u", new DeleteMeRequest(null, null)), HttpStatus.BAD_REQUEST, "인증 토큰이 필요합니다.");
    }
}
