package us.dateplanner.security;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import us.dateplanner.auth.AuthController;
import us.dateplanner.auth.AuthService;
import us.dateplanner.auth.EmailVerificationService;
import us.dateplanner.common.GlobalExceptionHandler;
import us.dateplanner.config.AppProperties;
import us.dateplanner.config.SecurityProperties;
import us.dateplanner.config.WebConfig;
import us.dateplanner.repository.UserRepository;

/** The filter in the real security chain, with deliberately tiny limits so the tests stay fast. */
@WebMvcTest(controllers = AuthController.class)
@Import({SecurityConfig.class, WebConfig.class, GlobalExceptionHandler.class, JwtService.class,
        ClientIpResolver.class, RateLimiter.class})
@EnableConfigurationProperties({AppProperties.class, SecurityProperties.class})
@TestPropertySource(properties = {
    "app.jwt.secret=test-secret-test-secret-test-secret-123456",
    "app.jwt.expires-in=15m",
    "app.cors-origin=http://localhost:3000",
    "app.security.rate-limit.rules.login.window-seconds=60",
    "app.security.rate-limit.rules.login.ip-limit=3",
    "app.security.rate-limit.rules.login.email-limit=2",
    "app.security.rate-limit.rules.request-code.window-seconds=3600",
    "app.security.rate-limit.rules.request-code.ip-limit=100",
    "app.security.rate-limit.rules.request-code.email-limit=100",
    "app.security.rate-limit.rules.request-code.global-limit=5",
    "app.security.rate-limit.rules.forgot-password.window-seconds=3600",
    "app.security.rate-limit.rules.forgot-password.email-limit=1",
    "app.security.rate-limit.rules.register.window-seconds=3600",
    "app.security.rate-limit.rules.register.ip-limit=1",
})
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
class RateLimitFilterTest {

    @Autowired MockMvc mvc;
    @MockitoBean AuthService authService;
    @MockitoBean EmailVerificationService emailVerification;
    @MockitoBean UserRepository users;

    static final MediaType JSON = MediaType.APPLICATION_JSON;

    static RequestPostProcessor from(String ip) {
        return r -> {
            r.setRemoteAddr(ip);
            return r;
        };
    }

    static String loginBody(String email) {
        return "{\"email\":\"" + email + "\",\"password\":\"x\"}";
    }

    @Test
    void ipLimitAnswers429WithRetryAfterAndNeverReachesTheController() throws Exception {
        when(authService.login(any(), anyString())).thenReturn(new us.dateplanner.auth.AuthDtos.TokenPair("a", "r"));
        for (int i = 0; i < 3; i++) {
            mvc.perform(post("/api/auth/login").with(from("1.1.1.1")).contentType(JSON).content(loginBody("u" + i + "@b.com")))
                    .andExpect(status().isCreated());
        }

        mvc.perform(post("/api/auth/login").with(from("1.1.1.1")).contentType(JSON).content(loginBody("u9@b.com")))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists("Retry-After"))
                .andExpect(header().string("Retry-After", org.hamcrest.Matchers.matchesPattern("\\d+")))
                .andExpect(jsonPath("$.statusCode").value(429));
        verify(authService, times(3)).login(any(), anyString());

        // another client address is unaffected
        mvc.perform(post("/api/auth/login").with(from("2.2.2.2")).contentType(JSON).content(loginBody("u9@b.com")))
                .andExpect(status().isCreated());
    }

    @Test
    void retryAfterIsWithinTheWindow() throws Exception {
        for (int i = 0; i < 3; i++) {
            mvc.perform(post("/api/auth/login").with(from("1.1.1.1")).contentType(JSON).content(loginBody("u" + i + "@b.com")));
        }
        String retry = mvc.perform(post("/api/auth/login").with(from("1.1.1.1")).contentType(JSON).content(loginBody("x@b.com")))
                .andExpect(status().isTooManyRequests())
                .andReturn().getResponse().getHeader("Retry-After");
        long seconds = Long.parseLong(retry);
        org.assertj.core.api.Assertions.assertThat(seconds).isBetween(1L, 60L);
    }

    @Test
    void emailLimitAppliesAcrossIpsAndIsCaseInsensitive() throws Exception {
        when(authService.login(any(), anyString())).thenReturn(new us.dateplanner.auth.AuthDtos.TokenPair("a", "r"));
        mvc.perform(post("/api/auth/login").with(from("1.1.1.1")).contentType(JSON).content(loginBody("Victim@b.com")))
                .andExpect(status().isCreated());
        mvc.perform(post("/api/auth/login").with(from("2.2.2.2")).contentType(JSON).content(loginBody("victim@b.com")))
                .andExpect(status().isCreated());

        mvc.perform(post("/api/auth/login").with(from("3.3.3.3")).contentType(JSON).content(loginBody(" VICTIM@b.com ")))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists("Retry-After"));
        // a different e-mail from a fresh IP is fine
        mvc.perform(post("/api/auth/login").with(from("3.3.3.3")).contentType(JSON).content(loginBody("other@b.com")))
                .andExpect(status().isCreated());
    }

    @Test
    void controllerStillReadsTheBodyTheFilterInspected() throws Exception {
        mvc.perform(post("/api/auth/email/request-code").with(from("1.1.1.1")).contentType(JSON)
                        .content("{\"email\":\"a@b.com\",\"captchaToken\":\"tok\"}"))
                .andExpect(status().isOk());
        verify(emailVerification).requestCode(eq("a@b.com"), eq("tok"), anyString());
    }

    @Test
    void globalLimitCapsAllCallersTogether() throws Exception {
        for (int i = 0; i < 5; i++) {
            mvc.perform(post("/api/auth/email/request-code").with(from("10.0.0." + i)).contentType(JSON)
                            .content("{\"email\":\"u" + i + "@b.com\"}"))
                    .andExpect(status().isOk());
        }
        mvc.perform(post("/api/auth/email/request-code").with(from("10.0.0.99")).contentType(JSON)
                        .content("{\"email\":\"new@b.com\"}"))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists("Retry-After"));
        verify(emailVerification, times(5)).requestCode(anyString(), any(), anyString());
    }

    @Test
    void forgotPasswordIsLimitedPerEmail() throws Exception {
        mvc.perform(post("/api/auth/forgot-password").with(from("1.1.1.1")).contentType(JSON).content("{\"email\":\"a@b.com\"}"))
                .andExpect(status().isOk());
        mvc.perform(post("/api/auth/forgot-password").with(from("2.2.2.2")).contentType(JSON).content("{\"email\":\"a@b.com\"}"))
                .andExpect(status().isTooManyRequests());
        verify(authService, times(1)).forgotPassword(any(), anyString());
    }

    @Test
    void ipOnlyRuleWorksWithoutReadingTheBody() throws Exception {
        String body = "{\"email\":\"a@b.com\",\"nickname\":\"닉네임\",\"password\":\"password1\",\"agreedTerms\":true,\"agreedPrivacy\":true}";
        mvc.perform(post("/api/auth/register").with(from("1.1.1.1")).contentType(JSON).content(body))
                .andExpect(status().isCreated());
        mvc.perform(post("/api/auth/register").with(from("1.1.1.1")).contentType(JSON).content(body))
                .andExpect(status().isTooManyRequests());
    }

    @Test
    void unlistedRoutesAndOtherMethodsAreNotLimited() throws Exception {
        for (int i = 0; i < 10; i++) {
            mvc.perform(post("/api/auth/refresh").with(from("1.1.1.1")).contentType(JSON).content("{\"refresh_token\":\"x\"}"))
                    .andExpect(status().isOk());
            mvc.perform(get("/api/auth/login").with(from("1.1.1.1")))
                    .andExpect(status().is4xxClientError()); // 405, but never 429
        }
        verify(authService, never()).login(any(), anyString());
    }

    @Test
    void malformedJsonFallsBackToTheIpDimensionAndTheControllerAnswers400() throws Exception {
        mvc.perform(post("/api/auth/login").with(from("1.1.1.1")).contentType(JSON).content("{not json"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void oversizedBodyOnALimitedRouteIs413() throws Exception {
        String huge = "{\"email\":\"a@b.com\",\"password\":\"" + "x".repeat(RateLimitFilter.MAX_BODY_BYTES) + "\"}";
        mvc.perform(post("/api/auth/login").with(from("1.1.1.1")).contentType(JSON).content(huge))
                .andExpect(status().isPayloadTooLarge());
        verify(authService, never()).login(any(), anyString());
    }
}
