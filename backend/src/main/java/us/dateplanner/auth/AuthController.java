package us.dateplanner.auth;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import us.dateplanner.auth.AuthDtos.*;
import us.dateplanner.common.ApiException;
import us.dateplanner.config.AppProperties;
import us.dateplanner.config.SecurityProperties;
import us.dateplanner.security.AuthenticatedUser;
import us.dateplanner.security.ClientIpResolver;

/** Port of auth/auth.controller.ts (OAuth redirects are handled by OAuthSecurityConfig). */
@RestController
@RequestMapping("/auth")
public class AuthController {

    private final AuthService authService;
    private final EmailVerificationService emailVerification;
    private final ClientIpResolver clientIp;
    private final boolean secureCookies;

    public AuthController(
            AuthService authService,
            EmailVerificationService emailVerification,
            ClientIpResolver clientIp,
            AppProperties props,
            SecurityProperties security) {
        this.authService = authService;
        this.emailVerification = emailVerification;
        this.clientIp = clientIp;
        // Secure on https deployments (staging/prod), off for http://localhost development
        this.secureCookies = security.secureCookies() != null
                ? security.secureCookies()
                : props.url() != null && props.url().startsWith("https://");
    }

    private static OAuthProvider validateProvider(String provider) {
        return OAuthProvider.fromId(provider)
                .orElseThrow(() -> ApiException.badRequest("Invalid provider: " + provider));
    }

    // ── 이메일 인증 ─────────────────────────────────────────────────

    @PostMapping("/email/request-code")
    Map<String, Object> requestEmailCode(@Valid @RequestBody RequestEmailCodeRequest dto, HttpServletRequest req) {
        String ip = clientIp.resolve(req);
        authService.assertEmailAvailable(dto.email());
        emailVerification.requestCode(dto.email(), dto.captchaToken() == null ? "" : dto.captchaToken(), ip);
        return Map.of("message", "인증코드를 전송했습니다.");
    }

    @PostMapping("/email/verify-code")
    Map<String, Object> verifyEmailCode(@Valid @RequestBody VerifyEmailCodeRequest dto) {
        emailVerification.verifyCode(dto.email(), dto.code());
        return Map.of("verified", true);
    }

    @PostMapping("/email/check")
    Map<String, Object> checkEmail(@Valid @RequestBody CheckEmailRequest dto) {
        return authService.checkEmailAvailability(dto.email());
    }

    // ── 회원가입 / 로그인 (Nest: default 201) ────────────────────────

    @PostMapping("/register")
    @ResponseStatus(HttpStatus.CREATED)
    TokenPair register(@Valid @RequestBody RegisterRequest dto) {
        return authService.register(dto);
    }

    @PostMapping("/oauth/complete")
    TokenPair completeOAuthSignup(@Valid @RequestBody CompleteOAuthSignupRequest dto) {
        return authService.completeOAuthSignup(dto);
    }

    @PostMapping("/login")
    @ResponseStatus(HttpStatus.CREATED)
    TokenPair login(@Valid @RequestBody LoginRequest dto, HttpServletRequest req) {
        String ip = clientIp.resolve(req);
        return authService.login(dto, ip == null ? "" : ip);
    }

    @PostMapping("/admin/login")
    @ResponseStatus(HttpStatus.CREATED)
    TokenPair loginAdmin(@Valid @RequestBody LoginRequest dto, HttpServletRequest req) {
        String ip = clientIp.resolve(req);
        return authService.adminLogin(dto, ip == null ? "" : ip);
    }

    @PostMapping("/refresh")
    TokenPair refresh(@Valid @RequestBody RefreshRequest dto) {
        return authService.refreshTokens(dto.refreshToken());
    }

    @PostMapping("/oauth/exchange")
    TokenPair exchangeOAuthCode(@Valid @RequestBody OAuthExchangeRequest dto) {
        return authService.exchangeOAuthLoginCode(dto.code());
    }

    @PostMapping("/logout")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void logout(@Valid @RequestBody RefreshRequest dto) {
        authService.logout(dto.refreshToken());
    }

    @PostMapping("/forgot-password")
    Map<String, Object> forgotPassword(@Valid @RequestBody ForgotPasswordRequest dto, HttpServletRequest req) {
        authService.forgotPassword(dto, clientIp.resolve(req));
        return Map.of("message", "해당 이메일로 안내 메일을 전송했습니다.");
    }

    @PostMapping("/reset-password")
    Map<String, Object> resetPassword(@Valid @RequestBody ResetPasswordRequest dto) {
        authService.resetPassword(dto);
        return Map.of("message", "비밀번호가 변경되었습니다.");
    }

    // ── 인증된 사용자 엔드포인트 ─────────────────────────────────────

    @GetMapping("/me")
    Map<String, Object> getMe(@AuthenticationPrincipal AuthenticatedUser user) {
        return authService.getMe(user.userId());
    }

    @PatchMapping("/password")
    TokenPair changePassword(@AuthenticationPrincipal AuthenticatedUser user, @Valid @RequestBody ChangePasswordRequest dto) {
        return authService.changePassword(user.userId(), dto);
    }

    @PatchMapping("/email")
    TokenPair updateEmail(@AuthenticationPrincipal AuthenticatedUser user, @Valid @RequestBody UpdateEmailRequest dto) {
        return authService.updateEmail(user.userId(), dto);
    }

    @PostMapping("/password/setup-request")
    Map<String, Object> requestPasswordSetup(@AuthenticationPrincipal AuthenticatedUser user) {
        return authService.requestPasswordSetup(user.userId());
    }

    @PostMapping("/password/setup-verify")
    Map<String, Object> verifyPasswordSetup(
            @AuthenticationPrincipal AuthenticatedUser user, @Valid @RequestBody VerifyPasswordSetupRequest dto) {
        return authService.verifyPasswordSetup(user.userId(), dto.code());
    }

    @PatchMapping("/settings")
    Map<String, Object> updateSettings(
            @AuthenticationPrincipal AuthenticatedUser user,
            @Valid @RequestBody(required = false) UpdateSettingsRequest dto) {
        return authService.updateSettings(user.userId(), dto == null ? new UpdateSettingsRequest(null, null) : dto);
    }

    @PatchMapping("/nickname")
    TokenPair updateNickname(@AuthenticationPrincipal AuthenticatedUser user, @Valid @RequestBody UpdateNicknameRequest dto) {
        return authService.updateNickname(user.userId(), dto.nickname());
    }

    @PostMapping("/oauth/{provider}/link-token")
    ResponseEntity<Map<String, Object>> createOAuthLinkToken(
            @AuthenticationPrincipal AuthenticatedUser user, @PathVariable String provider) {
        OAuthProvider valid = validateProvider(provider);
        String token = authService.createOAuthLinkToken(user.userId(), valid);
        ResponseCookie cookie = ResponseCookie
                .from(OAuthLoginHandler.LINK_COOKIE, URLEncoder.encode(token, StandardCharsets.UTF_8).replace("+", "%20"))
                .httpOnly(true)
                .secure(secureCookies)
                .sameSite("Lax")
                .maxAge(Duration.ofSeconds(300))
                .path("/")
                .build();
        return ResponseEntity.ok().header(HttpHeaders.SET_COOKIE, cookie.toString()).body(Map.of("ok", true));
    }

    @DeleteMapping("/oauth/{provider}")
    Map<String, Object> unlinkOAuth(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable String provider) {
        return authService.unlinkOAuth(user.userId(), validateProvider(provider));
    }

    @PostMapping("/logout-all")
    Map<String, Object> logoutAll(@AuthenticationPrincipal AuthenticatedUser user) {
        return authService.logoutAll(user.userId());
    }

    @DeleteMapping("/me")
    Map<String, Object> deleteMe(
            @AuthenticationPrincipal AuthenticatedUser user, @Valid @RequestBody(required = false) DeleteMeRequest dto) {
        return authService.deleteMe(user.userId(), dto == null ? new DeleteMeRequest(null, null) : dto);
    }
}
