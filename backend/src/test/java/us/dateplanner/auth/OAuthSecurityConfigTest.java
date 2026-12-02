package us.dateplanner.auth;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import us.dateplanner.common.GlobalExceptionHandler;
import us.dateplanner.config.AppProperties;
import us.dateplanner.config.SecurityProperties;
import us.dateplanner.config.WebConfig;
import us.dateplanner.repository.UserRepository;
import us.dateplanner.security.ClientIpResolver;
import us.dateplanner.security.JwtService;
import us.dateplanner.security.SecurityConfig;

/** Verifies the oauth2-client wiring keeps the console-registered paths and Nest-compatible failure body. */
@WebMvcTest(controllers = AuthController.class)
@Import({SecurityConfig.class, OAuthSecurityConfig.class, WebConfig.class, GlobalExceptionHandler.class, JwtService.class, ClientIpResolver.class})
@EnableConfigurationProperties({AppProperties.class, SecurityProperties.class})
@TestPropertySource(properties = {
    "app.jwt.secret=test-secret-test-secret-test-secret-123456",
    "app.jwt.expires-in=15m",
    "app.cors-origin=http://localhost:3000",
    "app.oauth.google.client-id=gid",
    "app.oauth.google.client-secret=gsec",
    "app.oauth.google.callback-url=https://api.example/api/auth/google/callback",
    "app.oauth.kakao.client-id=kid",
    "app.oauth.kakao.client-secret=ksec",
    "app.oauth.kakao.callback-url=https://api.example/api/auth/kakao/callback",
    "app.oauth.naver.client-id=nid",
    "app.oauth.naver.client-secret=nsec",
    "app.oauth.naver.callback-url=https://api.example/api/auth/naver/callback",
})
class OAuthSecurityConfigTest {

    @Autowired MockMvc mvc;
    @MockitoBean AuthService authService;
    @MockitoBean EmailVerificationService emailVerification;
    @MockitoBean OAuthLoginHandler loginHandler;
    @MockitoBean UserRepository users;

    @Test
    void googleStartRedirectsToGoogleWithRegisteredCallbackAndScopes() throws Exception {
        mvc.perform(get("/api/auth/google"))
                .andExpect(status().isFound())
                .andExpect(header().string("Location", startsWith("https://accounts.google.com/o/oauth2/v2/auth?")))
                .andExpect(header().string("Location", containsString("client_id=gid")))
                .andExpect(header().string("Location", containsString(
                        "redirect_uri=https://api.example/api/auth/google/callback")))
                .andExpect(header().string("Location", containsString("scope=email%20profile")))
                .andExpect(header().string("Location", containsString("response_type=code")));
    }

    @Test
    void kakaoAndNaverStartRedirectToTheirAuthorizationEndpoints() throws Exception {
        mvc.perform(get("/api/auth/kakao"))
                .andExpect(status().isFound())
                .andExpect(header().string("Location", startsWith("https://kauth.kakao.com/oauth/authorize?")))
                .andExpect(header().string("Location", containsString(
                        "redirect_uri=https://api.example/api/auth/kakao/callback")));
        mvc.perform(get("/api/auth/naver"))
                .andExpect(status().isFound())
                .andExpect(header().string("Location", startsWith("https://nid.naver.com/oauth2.0/authorize?")))
                .andExpect(header().string("Location", containsString("client_id=nid")));
    }

    @Test
    void callbackWithoutMatchingAuthorizationRequestIs401LikePassportFailure() throws Exception {
        mvc.perform(get("/api/auth/google/callback").param("code", "x").param("state", "forged"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("Unauthorized"))
                .andExpect(jsonPath("$.statusCode").value(401));
    }

    @Test
    void otherAuthRoutesAreNotCapturedByTheOauthChain() throws Exception {
        // /api/auth/me stays behind the JWT chain (401 JSON), not an OAuth redirect
        mvc.perform(get("/api/auth/me")).andExpect(status().isUnauthorized());
    }
}
