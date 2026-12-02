package us.dateplanner.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Typed view of the environment variables used by the NestJS backend.
 * Values are bound in application.yml (app.*) from the original variable names.
 */
@ConfigurationProperties(prefix = "app")
public record AppProperties(
        String url,
        String frontendUrl,
        String corsOrigin,
        Jwt jwt,
        int refreshTokenExpiresDays,
        String linkTokenSecret,
        String openrouterApiKey,
        String turnstileSecretKey,
        NaverSearch naverSearch,
        String kakaoRestApiKey,
        String tossSecretKey,
        int dailyApiLimit,
        double monthlyApiBudget,
        boolean schedulerEnabled,
        Email email,
        Oauth oauth,
        Redis redis,
        Aws aws,
        Ga4 ga4,
        Sentry sentry) {

    public record Jwt(String secret, String expiresIn) {}

    public record NaverSearch(String clientId, String clientSecret) {}

    public record Email(String from, boolean secure, String supportEmail) {}

    public record OauthProvider(String clientId, String clientSecret, String callbackUrl) {}

    public record Oauth(OauthProvider google, OauthProvider kakao, OauthProvider naver) {}

    /** REDIS_HOST empty means Redis features are disabled (same as the NestJS RedisService). */
    public record Redis(String host, int port, String password, boolean tls) {
        public boolean enabled() {
            return host != null && !host.isBlank();
        }
    }

    public record Aws(String region, String accessKeyId, String secretAccessKey,
                      String cloudwatchLogGroupBackend, String cloudwatchLogGroupFrontend) {}

    public record Ga4(String propertyId, String clientEmail, String privateKey, String credentialsFile) {}

    public record Sentry(String dsn, String org, String project, String authToken) {}
}
