package us.dateplanner.auth;

import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.oauth2.core.user.OAuth2User;
import org.springframework.stereotype.Component;
import us.dateplanner.config.AppProperties;
import us.dateplanner.entity.User;

/**
 * Behaviour of the NestJS passport strategies' validate() plus AuthController.handleOAuthRedirect().
 * Errors raised while resolving the user (strategy phase) propagate (NestJS answered 401/500 JSON for them);
 * errors raised while building the redirect (controller phase) become the oauth_local_conflict redirect.
 */
@Component
public class OAuthLoginHandler {

    public static final String LINK_COOKIE = "oauth_link_token";
    private static final Logger log = LoggerFactory.getLogger(OAuthLoginHandler.class);

    private final OAuthAccountService oauthAccounts;
    private final AuthService authService;
    private final AppProperties props;

    public OAuthLoginHandler(OAuthAccountService oauthAccounts, AuthService authService, AppProperties props) {
        this.oauthAccounts = oauthAccounts;
        this.authService = authService;
        this.props = props;
    }

    /** Maps the Spring OAuth2 principal to (providerId, email) like the passport strategies, then handles it. */
    public void handle(HttpServletRequest req, HttpServletResponse res, OAuth2AuthenticationToken token) throws IOException {
        OAuthProvider provider = OAuthProvider.fromId(token.getAuthorizedClientRegistrationId())
                .orElseThrow(() -> new IllegalStateException("Unknown provider"));
        Map<String, Object> attrs = ((OAuth2User) token.getPrincipal()).getAttributes();
        String providerId;
        String email;
        switch (provider) {
            case GOOGLE -> {
                providerId = str(attrs.get("sub"));
                email = str(attrs.get("email"));
            }
            case KAKAO -> {
                providerId = str(attrs.get("id"));
                if (providerId == null || providerId.isEmpty()) {
                    throw new IllegalStateException("카카오 사용자 정보를 가져올 수 없습니다.");
                }
                email = str(nested(attrs.get("kakao_account"), "email"));
            }
            default -> {
                Object response = attrs.get("response");
                providerId = str(nested(response, "id"));
                if (providerId == null || providerId.isEmpty()) {
                    throw new IllegalStateException("네이버 사용자 정보를 가져올 수 없습니다.");
                }
                email = str(nested(response, "email"));
            }
        }
        handle(req, res, provider, providerId, email);
    }

    public void handle(HttpServletRequest req, HttpServletResponse res, OAuthProvider provider,
                       String providerId, String email) throws IOException {
        String linkCookie = readLinkCookie(req);

        // ── strategy.validate() ──
        boolean linkMode = linkCookie != null && !linkCookie.isEmpty();
        Optional<User> user = Optional.empty();
        if (!linkMode) {
            user = oauthAccounts.findOrLinkOrCreate(provider, providerId, email);
        }

        // ── controller.handleOAuthRedirect() ──
        try {
            redirect(res, provider, providerId, email, linkMode ? linkCookie : null, user);
        } catch (RuntimeException e) {
            log.warn("{} OAuth conflict: {}", provider.displayName(), e.getMessage());
            res.sendRedirect(frontendUrl() + "/login?error=oauth_local_conflict&provider=" + provider.id());
        }
    }

    private void redirect(HttpServletResponse res, OAuthProvider provider, String providerId, String email,
                          String linkCookie, Optional<User> user) throws IOException {
        if (linkCookie != null) {
            Optional<String> linkUser = authService.verifyOAuthLinkToken(linkCookie, provider);
            clearLinkCookie(res);
            if (linkUser.isEmpty()) {
                res.sendRedirect(frontendUrl() + "/settings?linkError=link_token_invalid");
                return;
            }
            try {
                oauthAccounts.linkProviderToUser(linkUser.get(), provider, providerId);
                res.sendRedirect(frontendUrl() + "/settings?linked=" + provider.id());
            } catch (RuntimeException e) {
                log.warn("OAuth link failed: {}", e.getMessage());
                String errCode = "PROVIDER_ALREADY_LINKED".equals(e.getMessage()) ? "already_linked" : "link_error";
                res.sendRedirect(frontendUrl() + "/settings?linkError=" + errCode);
            }
            return;
        }

        if (user.isEmpty()) {
            String signupToken = authService.createOAuthSignupToken(provider, providerId, email);
            res.sendRedirect(frontendUrl() + "/auth/oauth/complete?token="
                    + URLEncoder.encode(signupToken, StandardCharsets.UTF_8).replace("+", "%20")
                    + "&provider=" + provider.id());
            return;
        }

        // Normal OAuth login flow
        User u = user.get();
        String code = authService.createOAuthLoginCode(
                u.getId(), Boolean.TRUE.equals(u.getIsSuspended()), (Instant) u.getDeletedAt());
        res.sendRedirect(frontendUrl() + "/auth/callback?code=" + code);
    }

    private String frontendUrl() {
        return props.frontendUrl() == null ? "http://localhost:3000" : props.frontendUrl();
    }

    private static String readLinkCookie(HttpServletRequest req) {
        Cookie[] cookies = req.getCookies();
        if (cookies == null) return null;
        for (Cookie c : cookies) {
            if (LINK_COOKIE.equals(c.getName())) {
                return URLDecoder.decode(c.getValue(), StandardCharsets.UTF_8);
            }
        }
        return null;
    }

    private static void clearLinkCookie(HttpServletResponse res) {
        Cookie c = new Cookie(LINK_COOKIE, "");
        c.setPath("/");
        c.setMaxAge(0);
        res.addCookie(c);
    }

    private static Object nested(Object map, String key) {
        return map instanceof Map<?, ?> m ? m.get(key) : null;
    }

    private static String str(Object o) {
        return o == null ? null : String.valueOf(o);
    }
}
