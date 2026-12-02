package us.dateplanner.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import jakarta.servlet.http.Cookie;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.oauth2.core.user.DefaultOAuth2User;
import us.dateplanner.common.ApiException;
import us.dateplanner.config.AppProperties;
import us.dateplanner.entity.User;

class OAuthLoginHandlerTest {

    OAuthAccountService accounts = mock(OAuthAccountService.class);
    AuthService authService = mock(AuthService.class);
    AppProperties props = mock(AppProperties.class);
    OAuthLoginHandler handler;
    MockHttpServletRequest req = new MockHttpServletRequest();
    MockHttpServletResponse res = new MockHttpServletResponse();

    @BeforeEach
    void setUp() {
        when(props.frontendUrl()).thenReturn("https://front.example");
        handler = new OAuthLoginHandler(accounts, authService, props);
    }

    User user() {
        User u = new User();
        u.setId("u1");
        u.setIsSuspended(false);
        return u;
    }

    @Test
    void existingUserRedirectsWithOneTimeCodeNotTokens() throws Exception {
        when(accounts.findOrLinkOrCreate(OAuthProvider.GOOGLE, "g1", "a@b.com")).thenReturn(Optional.of(user()));
        when(authService.createOAuthLoginCode("u1", false, null)).thenReturn("CODE");

        handler.handle(req, res, OAuthProvider.GOOGLE, "g1", "a@b.com");

        assertThat(res.getStatus()).isEqualTo(302);
        assertThat(res.getRedirectedUrl()).isEqualTo("https://front.example/auth/callback?code=CODE");
    }

    @Test
    void newUserRedirectsToSignupCompletionWithEncodedToken() throws Exception {
        when(accounts.findOrLinkOrCreate(OAuthProvider.KAKAO, "k1", null)).thenReturn(Optional.empty());
        when(authService.createOAuthSignupToken(OAuthProvider.KAKAO, "k1", null)).thenReturn("tok+/=");

        handler.handle(req, res, OAuthProvider.KAKAO, "k1", null);

        assertThat(res.getRedirectedUrl()).isEqualTo("https://front.example/auth/oauth/complete?token="
                + URLEncoder.encode("tok+/=", StandardCharsets.UTF_8) + "&provider=kakao");
    }

    @Test
    void suspendedAccountOrCodeFailureRedirectsToOauthLocalConflict() throws Exception {
        User suspended = user();
        suspended.setIsSuspended(true);
        when(accounts.findOrLinkOrCreate(OAuthProvider.NAVER, "n1", "a@b.com")).thenReturn(Optional.of(suspended));
        when(authService.createOAuthLoginCode("u1", true, null)).thenThrow(ApiException.forbidden("정지되었거나 탈퇴한 계정입니다."));

        handler.handle(req, res, OAuthProvider.NAVER, "n1", "a@b.com");

        assertThat(res.getRedirectedUrl()).isEqualTo("https://front.example/login?error=oauth_local_conflict&provider=naver");
    }

    @Test
    void localAccountEmailConflictPropagatesAs401LikePassportStrategyError() {
        when(accounts.findOrLinkOrCreate(OAuthProvider.GOOGLE, "g1", "a@b.com"))
                .thenThrow(ApiException.unauthorized("이 이메일은 이미 사이트 회원가입으로 사용 중입니다."));
        assertThatThrownBy(() -> handler.handle(req, res, OAuthProvider.GOOGLE, "g1", "a@b.com"))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.getStatus()).isEqualTo(HttpStatus.UNAUTHORIZED));
        assertThat(res.getRedirectedUrl()).isNull();
    }

    @Test
    void linkModeLinksProviderAndRedirectsToSettingsClearingCookie() throws Exception {
        req.setCookies(new Cookie(OAuthLoginHandler.LINK_COOKIE, URLEncoder.encode("link+tok=", StandardCharsets.UTF_8)));
        when(authService.verifyOAuthLinkToken("link+tok=", OAuthProvider.GOOGLE)).thenReturn(Optional.of("u9"));

        handler.handle(req, res, OAuthProvider.GOOGLE, "g1", "a@b.com");

        verify(accounts).linkProviderToUser("u9", OAuthProvider.GOOGLE, "g1");
        verify(accounts, never()).findOrLinkOrCreate(any(), anyString(), any());
        assertThat(res.getRedirectedUrl()).isEqualTo("https://front.example/settings?linked=google");
        Cookie cleared = res.getCookie(OAuthLoginHandler.LINK_COOKIE);
        assertThat(cleared).isNotNull();
        assertThat(cleared.getMaxAge()).isZero();
        assertThat(cleared.getPath()).isEqualTo("/");
    }

    @Test
    void linkModeInvalidTokenAlreadyLinkedAndGenericError() throws Exception {
        req.setCookies(new Cookie(OAuthLoginHandler.LINK_COOKIE, "bad"));
        when(authService.verifyOAuthLinkToken("bad", OAuthProvider.KAKAO)).thenReturn(Optional.empty());
        handler.handle(req, res, OAuthProvider.KAKAO, "k", null);
        assertThat(res.getRedirectedUrl()).isEqualTo("https://front.example/settings?linkError=link_token_invalid");

        when(authService.verifyOAuthLinkToken("bad", OAuthProvider.NAVER)).thenReturn(Optional.of("u9"));
        org.mockito.Mockito.doThrow(ApiException.conflict("PROVIDER_ALREADY_LINKED"))
                .when(accounts).linkProviderToUser("u9", OAuthProvider.NAVER, "n");
        MockHttpServletResponse res2 = new MockHttpServletResponse();
        handler.handle(req, res2, OAuthProvider.NAVER, "n", null);
        assertThat(res2.getRedirectedUrl()).isEqualTo("https://front.example/settings?linkError=already_linked");

        org.mockito.Mockito.doThrow(new IllegalStateException("db")).when(accounts)
                .linkProviderToUser("u9", OAuthProvider.GOOGLE, "g");
        when(authService.verifyOAuthLinkToken("bad", OAuthProvider.GOOGLE)).thenReturn(Optional.of("u9"));
        MockHttpServletResponse res3 = new MockHttpServletResponse();
        handler.handle(req, res3, OAuthProvider.GOOGLE, "g", null);
        assertThat(res3.getRedirectedUrl()).isEqualTo("https://front.example/settings?linkError=link_error");
    }

    // ── attribute mapping per provider (passport strategy parity) ──

    private OAuth2AuthenticationToken token(String registrationId, Map<String, Object> attrs, String nameKey) {
        DefaultOAuth2User principal = new DefaultOAuth2User(AuthorityUtils.createAuthorityList("ROLE_USER"), attrs, nameKey);
        return new OAuth2AuthenticationToken(principal, principal.getAuthorities(), registrationId);
    }

    @Test
    void mapsGoogleKakaoAndNaverProfiles() throws Exception {
        when(accounts.findOrLinkOrCreate(any(), anyString(), any())).thenReturn(Optional.empty());
        when(authService.createOAuthSignupToken(any(), anyString(), any())).thenReturn("t");

        handler.handle(req, new MockHttpServletResponse(), token("google", Map.of("sub", "gs", "email", "g@x.com"), "sub"));
        verify(accounts).findOrLinkOrCreate(OAuthProvider.GOOGLE, "gs", "g@x.com");

        handler.handle(req, new MockHttpServletResponse(),
                token("kakao", Map.of("id", 123456L, "kakao_account", Map.of("email", "k@x.com")), "id"));
        verify(accounts).findOrLinkOrCreate(OAuthProvider.KAKAO, "123456", "k@x.com");

        handler.handle(req, new MockHttpServletResponse(), token("kakao", Map.of("id", 7L), "id"));
        verify(accounts).findOrLinkOrCreate(OAuthProvider.KAKAO, "7", null);

        handler.handle(req, new MockHttpServletResponse(), token("naver", Map.of("resultcode", "00",
                "response", Map.of("id", "nid", "email", "n@x.com")), "response"));
        verify(accounts).findOrLinkOrCreate(OAuthProvider.NAVER, "nid", "n@x.com");
    }

    @Test
    void emptyNaverProfileFailsWithServerError() {
        assertThatThrownBy(() -> handler.handle(req, res, token("naver", Map.of("response", Map.of()), "response")))
                .isInstanceOf(IllegalStateException.class).hasMessage("네이버 사용자 정보를 가져올 수 없습니다.");
    }
}
