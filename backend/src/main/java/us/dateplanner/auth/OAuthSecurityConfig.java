package us.dateplanner.auth;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.client.registration.InMemoryClientRegistrationRepository;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.ClientAuthenticationMethod;
import org.springframework.security.web.SecurityFilterChain;
import us.dateplanner.common.ApiException;
import us.dateplanner.common.ErrorBodies;
import us.dateplanner.config.AppProperties;

/**
 * Social login (google/kakao/naver) with Spring's oauth2-client in a dedicated filter chain.
 * Entry points stay /api/auth/{provider}; the callback stays /api/auth/{provider}/callback (console-registered).
 */
@Configuration
public class OAuthSecurityConfig {

    private static final Logger log = LoggerFactory.getLogger(OAuthSecurityConfig.class);
    private static final String NOT_CONFIGURED = "not-configured";

    static final String[] OAUTH_PATHS = {
        "/api/auth/google", "/api/auth/google/callback",
        "/api/auth/kakao", "/api/auth/kakao/callback",
        "/api/auth/naver", "/api/auth/naver/callback",
    };

    @Bean
    ClientRegistrationRepository clientRegistrationRepository(AppProperties props) {
        AppProperties.Oauth o = props.oauth();
        List<ClientRegistration> regs = new ArrayList<>();

        regs.add(base("google", o.google(), ClientAuthenticationMethod.CLIENT_SECRET_BASIC)
                .authorizationUri("https://accounts.google.com/o/oauth2/v2/auth")
                .tokenUri("https://oauth2.googleapis.com/token")
                .userInfoUri("https://www.googleapis.com/oauth2/v3/userinfo")
                .userNameAttributeName("sub")
                .scope("email", "profile")
                .clientName("Google")
                .build());

        regs.add(base("kakao", o.kakao(), ClientAuthenticationMethod.CLIENT_SECRET_POST)
                .authorizationUri("https://kauth.kakao.com/oauth/authorize")
                .tokenUri("https://kauth.kakao.com/oauth/token")
                .userInfoUri("https://kapi.kakao.com/v2/user/me")
                .userNameAttributeName("id")
                .clientName("Kakao")
                .build());

        regs.add(base("naver", o.naver(), ClientAuthenticationMethod.CLIENT_SECRET_POST)
                .authorizationUri("https://nid.naver.com/oauth2.0/authorize")
                .tokenUri("https://nid.naver.com/oauth2.0/token")
                .userInfoUri("https://openapi.naver.com/v1/nid/me")
                .userNameAttributeName("response")
                .clientName("Naver")
                .build());

        return new InMemoryClientRegistrationRepository(regs);
    }

    private static ClientRegistration.Builder base(String id, AppProperties.OauthProvider p, ClientAuthenticationMethod method) {
        String clientId = p == null || isBlank(p.clientId()) ? NOT_CONFIGURED : p.clientId();
        String secret = p == null || isBlank(p.clientSecret()) ? NOT_CONFIGURED : p.clientSecret();
        String callback = p == null || isBlank(p.callbackUrl())
                ? "{baseUrl}/api/auth/{registrationId}/callback" : p.callbackUrl();
        return ClientRegistration.withRegistrationId(id)
                .clientId(clientId)
                .clientSecret(secret)
                .clientAuthenticationMethod(method)
                .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
                .redirectUri(callback);
    }

    private static boolean isBlank(String s) {
        return s == null || s.isBlank();
    }

    @Bean
    @Order(1)
    SecurityFilterChain oauthSecurityFilterChain(
            HttpSecurity http, ClientRegistrationRepository repo, OAuthLoginHandler handler, ObjectMapper mapper)
            throws Exception {
        http.securityMatcher(OAUTH_PATHS)
                .csrf(AbstractHttpConfigurer::disable)
                .cors(Customizer.withDefaults())
                .authorizeHttpRequests(a -> a.anyRequest().permitAll())
                .oauth2Login(o -> o
                        .clientRegistrationRepository(repo)
                        .authorizationEndpoint(a -> a.baseUri("/api/auth"))
                        .redirectionEndpoint(r -> r.baseUri("/api/auth/*/callback"))
                        .successHandler((req, res, auth) -> {
                            try {
                                handler.handle(req, res, (OAuth2AuthenticationToken) auth);
                            } catch (ApiException e) {
                                write(res, mapper, e.getStatus(), ErrorBodies.of(e.getStatus(), e.getMessage()));
                            } catch (RuntimeException e) {
                                log.error("OAuth login failed", e);
                                write(res, mapper, HttpStatus.INTERNAL_SERVER_ERROR,
                                        java.util.Map.of("message", "서버 오류가 발생했습니다."));
                            } finally {
                                var session = req.getSession(false);
                                if (session != null) session.invalidate();
                            }
                        })
                        .failureHandler((req, res, ex) -> {
                            log.warn("OAuth authentication failed: {}", ex.getMessage());
                            write(res, mapper, HttpStatus.UNAUTHORIZED, ErrorBodies.bareUnauthorized());
                        }));
        return http.build();
    }

    private static void write(HttpServletResponse res, ObjectMapper mapper, HttpStatus status, Object body)
            throws IOException {
        res.setStatus(status.value());
        res.setContentType(MediaType.APPLICATION_JSON_VALUE);
        res.setCharacterEncoding("UTF-8");
        mapper.writeValue(res.getWriter(), body);
    }
}
