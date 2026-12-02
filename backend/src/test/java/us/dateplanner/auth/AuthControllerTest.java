package us.dateplanner.auth;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import us.dateplanner.auth.AuthDtos.*;
import us.dateplanner.common.ApiException;
import us.dateplanner.common.GlobalExceptionHandler;
import us.dateplanner.config.AppProperties;
import us.dateplanner.config.SecurityProperties;
import us.dateplanner.config.WebConfig;
import us.dateplanner.entity.Role;
import us.dateplanner.entity.User;
import us.dateplanner.repository.UserRepository;
import us.dateplanner.security.ClientIpResolver;
import us.dateplanner.security.JwtService;
import us.dateplanner.security.SecurityConfig;

@WebMvcTest(controllers = AuthController.class)
@Import({SecurityConfig.class, WebConfig.class, GlobalExceptionHandler.class, JwtService.class, ClientIpResolver.class})
@EnableConfigurationProperties({AppProperties.class, SecurityProperties.class})
@TestPropertySource(properties = {
    "app.jwt.secret=test-secret-test-secret-test-secret-123456",
    "app.jwt.expires-in=15m",
    "app.cors-origin=http://localhost:3000",
    "app.url=https://date-planner.us",
    "spring.jackson.deserialization.fail-on-unknown-properties=true",
})
class AuthControllerTest {

    @Autowired MockMvc mvc;
    @Autowired JwtService jwt;
    @MockitoBean AuthService authService;
    @MockitoBean EmailVerificationService emailVerification;
    @MockitoBean UserRepository users;

    static final MediaType JSON = MediaType.APPLICATION_JSON;
    static final TokenPair PAIR = new TokenPair("AT", "RT");

    @BeforeEach
    void stubUser() {
        User u = new User();
        u.setId("u1");
        u.setRole(Role.USER);
        u.setIsSuspended(false);
        u.setNickname("닉");
        u.setEmail("a@b.com");
        when(users.findById("u1")).thenReturn(Optional.of(u));
    }

    String bearer() {
        return "Bearer " + jwt.issueAccessToken(Map.of("role", "USER"), "u1");
    }

    // ── public routes & status codes (Nest defaults) ─────────────

    @Test
    void registerIs201WithSnakeCaseTokens() throws Exception {
        when(authService.register(any())).thenReturn(PAIR);
        mvc.perform(post("/api/auth/register").contentType(JSON).content("""
                {"email":"a@b.com","nickname":"닉네임","password":"password1","agreedTerms":true,"agreedPrivacy":true}"""))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.access_token").value("AT"))
                .andExpect(jsonPath("$.refresh_token").value("RT"));
    }

    @Test
    void registerValidationMessagesAndUnknownField() throws Exception {
        mvc.perform(post("/api/auth/register").contentType(JSON).content("""
                {"email":"nope","nickname":"a","password":"short","agreedTerms":false,"agreedPrivacy":true}"""))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.statusCode").value(400))
                .andExpect(jsonPath("$.error").value("Bad Request"))
                .andExpect(jsonPath("$.message", org.hamcrest.Matchers.hasItems(
                        "email must be an email",
                        "nickname must be longer than or equal to 2 characters",
                        "password must be longer than or equal to 8 characters",
                        "이용약관에 동의해주세요.")));

        mvc.perform(post("/api/auth/register").contentType(JSON).content("""
                {"email":"a@b.com","nickname":"닉네임","password":"password1","agreedTerms":true,"agreedPrivacy":true,"x":1}"""))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message[0]").value("property x should not exist"));
        verifyNoInteractions(authService);
    }

    @Test
    void registerRequiresAgreementFlags() throws Exception {
        mvc.perform(post("/api/auth/register").contentType(JSON).content("""
                {"email":"a@b.com","nickname":"닉네임","password":"password1"}"""))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message", org.hamcrest.Matchers.hasItems(
                        "이용약관에 동의해주세요.", "개인정보 처리방침에 동의해주세요.")));
    }

    @Test
    void loginAndAdminLoginAre201AndPassClientIp() throws Exception {
        when(authService.login(any(), anyString())).thenReturn(PAIR);
        when(authService.adminLogin(any(), anyString())).thenReturn(PAIR);
        mvc.perform(post("/api/auth/login").header("x-forwarded-for", "9.9.9.9, 1.1.1.1").contentType(JSON)
                        .content("{\"email\":\"a@b.com\",\"password\":\"x\"}"))
                .andExpect(status().isCreated());
        // loopback peer + default trust: the rightmost X-Forwarded-For entry (what the proxy appended) is the client
        verify(authService).login(eq(new LoginRequest("a@b.com", "x")), eq("1.1.1.1"));
        mvc.perform(post("/api/auth/admin/login").contentType(JSON).content("{\"email\":\"a@b.com\",\"password\":\"x\"}"))
                .andExpect(status().isCreated());
    }

    @Test
    void serviceErrorsKeepNestShape() throws Exception {
        when(authService.login(any(), anyString())).thenThrow(ApiException.unauthorized("이메일 또는 비밀번호가 올바르지 않습니다."));
        mvc.perform(post("/api/auth/login").contentType(JSON).content("{\"email\":\"a@b.com\",\"password\":\"x\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("이메일 또는 비밀번호가 올바르지 않습니다."))
                .andExpect(jsonPath("$.error").value("Unauthorized"))
                .andExpect(jsonPath("$.statusCode").value(401));
    }

    @Test
    void tooManyRequestsBodyIsMessageOnly() throws Exception {
        org.mockito.Mockito.doThrow(ApiException.tooManyRequests("인증코드 재전송은 30초 후에 가능합니다."))
                .when(emailVerification).requestCode(anyString(), anyString(), any());
        mvc.perform(post("/api/auth/email/request-code").contentType(JSON).content("{\"email\":\"a@b.com\"}"))
                .andExpect(status().isTooManyRequests())
                .andExpect(content().json("{\"message\":\"인증코드 재전송은 30초 후에 가능합니다.\"}", true));
    }

    @Test
    void requestCodeChecksAvailabilityThenSendsAndReturns200() throws Exception {
        mvc.perform(post("/api/auth/email/request-code").contentType(JSON)
                        .content("{\"email\":\"a@b.com\",\"captchaToken\":\"cap\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value("인증코드를 전송했습니다."));
        verify(authService).assertEmailAvailable("a@b.com");
        verify(emailVerification).requestCode(eq("a@b.com"), eq("cap"), anyString());
    }

    @Test
    void verifyCodeIs200AndValidatesLength() throws Exception {
        mvc.perform(post("/api/auth/email/verify-code").contentType(JSON).content("{\"email\":\"a@b.com\",\"code\":\"123456\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.verified").value(true));
        mvc.perform(post("/api/auth/email/verify-code").contentType(JSON).content("{\"email\":\"a@b.com\",\"code\":\"123\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message[0]").value("인증코드는 6자리입니다."));
    }

    @Test
    void emailCheckIs200() throws Exception {
        when(authService.checkEmailAvailability("a@b.com")).thenReturn(Map.of("available", true, "message", "사용 가능한 이메일입니다."));
        mvc.perform(post("/api/auth/email/check").contentType(JSON).content("{\"email\":\"a@b.com\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.available").value(true));
    }

    @Test
    void refreshIs200UsesSnakeCaseBodyAndLogoutIs204() throws Exception {
        when(authService.refreshTokens("old")).thenReturn(PAIR);
        mvc.perform(post("/api/auth/refresh").contentType(JSON).content("{\"refresh_token\":\"old\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.refresh_token").value("RT"));

        mvc.perform(post("/api/auth/logout").contentType(JSON).content("{\"refresh_token\":\"old\"}"))
                .andExpect(status().isNoContent()).andExpect(content().string(""));
        verify(authService).logout("old");
    }

    @Test
    void oauthExchangeAndCompleteAre200() throws Exception {
        when(authService.exchangeOAuthLoginCode("c")).thenReturn(PAIR);
        mvc.perform(post("/api/auth/oauth/exchange").contentType(JSON).content("{\"code\":\"c\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.access_token").value("AT"));
        when(authService.completeOAuthSignup(any())).thenReturn(PAIR);
        mvc.perform(post("/api/auth/oauth/complete").contentType(JSON).content("{\"token\":\"t\",\"nickname\":\"닉네임\"}"))
                .andExpect(status().isOk());
    }

    @Test
    void forgotAndResetPasswordMessages() throws Exception {
        mvc.perform(post("/api/auth/forgot-password").contentType(JSON).content("{\"email\":\"a@b.com\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value("해당 이메일로 안내 메일을 전송했습니다."));
        mvc.perform(post("/api/auth/reset-password").contentType(JSON).content("{\"token\":\"t\",\"password\":\"12345678\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value("비밀번호가 변경되었습니다."));
        mvc.perform(post("/api/auth/reset-password").contentType(JSON).content("{\"token\":\"t\",\"password\":\"123\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message[0]").value("password must be longer than or equal to 8 characters"));
    }

    // ── authenticated routes ─────────────────────────────────────

    @Test
    void protectedRoutesRequireBearer() throws Exception {
        mvc.perform(get("/api/auth/me")).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("Unauthorized"));
        mvc.perform(post("/api/auth/logout-all")).andExpect(status().isUnauthorized());
        mvc.perform(delete("/api/auth/me")).andExpect(status().isUnauthorized());
    }

    @Test
    void meUsesAuthenticatedUserId() throws Exception {
        when(authService.getMe("u1")).thenReturn(Map.of("id", "u1"));
        mvc.perform(get("/api/auth/me").header("Authorization", bearer()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.id").value("u1"));
    }

    @Test
    void purposeTokensAreNotAcceptedAsAccessTokens() throws Exception {
        when(authService.getMe("u1")).thenReturn(Map.of("id", "u1"));
        // password_setup token: same key, valid subject, but a different purpose
        String setup = jwt.issueToken(Map.of("purpose", "password_setup", "typ", "password_setup"), "u1",
                java.time.Duration.ofMinutes(5));
        mvc.perform(get("/api/auth/me").header("Authorization", "Bearer " + setup)).andExpect(status().isUnauthorized());
        // a purpose claim alone (no typ) is enough to be refused
        String purposeOnly = jwt.issueToken(Map.of("purpose", "password_setup"), "u1", java.time.Duration.ofMinutes(5));
        mvc.perform(get("/api/auth/me").header("Authorization", "Bearer " + purposeOnly)).andExpect(status().isUnauthorized());
        // some other typ is refused as well
        String otherTyp = jwt.issueToken(Map.of("typ", "refresh"), "u1", java.time.Duration.ofMinutes(5));
        mvc.perform(get("/api/auth/me").header("Authorization", "Bearer " + otherTyp)).andExpect(status().isUnauthorized());

        // real access tokens (typ=access) and tokens issued before `typ` existed (no claim) still work
        mvc.perform(get("/api/auth/me").header("Authorization", bearer())).andExpect(status().isOk());
        String legacy = jwt.issueToken(Map.of("role", "USER"), "u1", java.time.Duration.ofMinutes(5));
        mvc.perform(get("/api/auth/me").header("Authorization", "Bearer " + legacy)).andExpect(status().isOk());
    }

    @Test
    void publicDemoAccessTokenPassesTheJwtFilter() throws Exception {
        when(authService.getMe("u1")).thenReturn(Map.of("id", "u1"));
        String demo = jwt.issueAccessToken(Map.of("role", "ADMIN", "adminReadOnly", true, "publicDemo", true), "u1",
                java.time.Duration.ofMinutes(10));
        org.assertj.core.api.Assertions.assertThat(jwt.parse(demo).orElseThrow().get("typ")).isEqualTo("access");
        mvc.perform(get("/api/auth/me").header("Authorization", "Bearer " + demo)).andExpect(status().isOk());
    }

    @Test
    void authenticatedPatchAndPostEndpointsAre200() throws Exception {
        when(authService.changePassword(eq("u1"), any())).thenReturn(PAIR);
        when(authService.updateEmail(eq("u1"), any())).thenReturn(PAIR);
        when(authService.updateNickname("u1", "새닉")).thenReturn(PAIR);
        when(authService.logoutAll("u1")).thenReturn(Map.of("loggedOut", true));
        when(authService.requestPasswordSetup("u1")).thenReturn(Map.of("message", "인증코드를 전송했습니다."));
        when(authService.verifyPasswordSetup("u1", "123456")).thenReturn(Map.of("verifyToken", "vt"));

        mvc.perform(patch("/api/auth/password").header("Authorization", bearer()).contentType(JSON)
                        .content("{\"currentPassword\":\"old\",\"newPassword\":\"newpass12\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.access_token").value("AT"));
        mvc.perform(patch("/api/auth/password").header("Authorization", bearer()).contentType(JSON)
                        .content("{\"newPassword\":\"short\"}"))
                .andExpect(status().isBadRequest());
        mvc.perform(patch("/api/auth/email").header("Authorization", bearer()).contentType(JSON)
                        .content("{\"email\":\"n@b.com\"}")).andExpect(status().isOk());
        mvc.perform(patch("/api/auth/nickname").header("Authorization", bearer()).contentType(JSON)
                        .content("{\"nickname\":\"새닉\"}")).andExpect(status().isOk());
        mvc.perform(post("/api/auth/logout-all").header("Authorization", bearer()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.loggedOut").value(true));
        mvc.perform(post("/api/auth/password/setup-request").header("Authorization", bearer()))
                .andExpect(status().isOk());
        mvc.perform(post("/api/auth/password/setup-verify").header("Authorization", bearer()).contentType(JSON)
                        .content("{\"code\":\"123456\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.verifyToken").value("vt"));
        mvc.perform(post("/api/auth/password/setup-verify").header("Authorization", bearer()).contentType(JSON)
                        .content("{\"code\":\"1\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message[0]").value("6자리 인증코드를 입력해주세요."));
    }

    @Test
    void settingsAcceptsEmptyBodyAndDeleteMeAcceptsBodyOrNone() throws Exception {
        when(authService.updateSettings(eq("u1"), any())).thenReturn(Map.of("updated", true));
        mvc.perform(patch("/api/auth/settings").header("Authorization", bearer()).contentType(JSON)
                        .content("{\"inAppNotificationsEnabled\":false}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.updated").value(true));
        mvc.perform(patch("/api/auth/settings").header("Authorization", bearer()).contentType(JSON).content("{}"))
                .andExpect(status().isOk());

        when(authService.deleteMe(eq("u1"), any())).thenReturn(Map.of("deleted", true));
        mvc.perform(delete("/api/auth/me").header("Authorization", bearer()).contentType(JSON)
                        .content("{\"password\":\"pw\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.deleted").value(true));
        ArgumentCaptor<DeleteMeRequest> body = ArgumentCaptor.forClass(DeleteMeRequest.class);
        verify(authService, org.mockito.Mockito.times(1)).deleteMe(eq("u1"), body.capture());
        org.assertj.core.api.Assertions.assertThat(body.getValue().password()).isEqualTo("pw");

        mvc.perform(delete("/api/auth/me").header("Authorization", bearer())).andExpect(status().isOk());
    }

    @Test
    void linkTokenSetsHttpOnlyLaxCookieAndValidatesProvider() throws Exception {
        when(authService.createOAuthLinkToken("u1", OAuthProvider.GOOGLE)).thenReturn("a+b/c==");
        mvc.perform(post("/api/auth/oauth/google/link-token").header("Authorization", bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ok").value(true))
                .andExpect(header().string("Set-Cookie", org.hamcrest.Matchers.allOf(
                        org.hamcrest.Matchers.startsWith("oauth_link_token=a%2Bb%2Fc%3D%3D"),
                        org.hamcrest.Matchers.containsString("Max-Age=300"),
                        org.hamcrest.Matchers.containsString("Path=/"),
                        org.hamcrest.Matchers.containsString("HttpOnly"),
                        org.hamcrest.Matchers.containsString("Secure"),
                        org.hamcrest.Matchers.containsString("SameSite=Lax"))));

        mvc.perform(post("/api/auth/oauth/github/link-token").header("Authorization", bearer()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Invalid provider: github"));
        mvc.perform(delete("/api/auth/oauth/github").header("Authorization", bearer()))
                .andExpect(status().isBadRequest());
    }

    @Test
    void unlinkProviderIs200() throws Exception {
        when(authService.unlinkOAuth("u1", OAuthProvider.KAKAO)).thenReturn(Map.of("unlinked", true));
        mvc.perform(delete("/api/auth/oauth/kakao").header("Authorization", bearer()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.unlinked").value(true));
    }
}
