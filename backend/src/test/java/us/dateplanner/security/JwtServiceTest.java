package us.dateplanner.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.jsonwebtoken.Jwts;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Date;
import java.util.Map;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.Test;
import us.dateplanner.config.AppProperties;

class JwtServiceTest {

    private static final String SECRET = "unit-test-secret-unit-test-secret-1234";

    private static AppProperties props(String secret, String expiresIn) {
        return new AppProperties(null, null, null, new AppProperties.Jwt(secret, expiresIn),
                30, null, null, null, null, null, null, 500, 1.5, true, null, null, null, null, null, null);
    }

    @Test
    void roundTripKeepsSubAndEmail() {
        JwtService svc = new JwtService(props(SECRET, "15m"));
        String token = svc.issueAccessToken(Map.of("email", "a@b.c"), "user-1");
        var claims = svc.parse(token).orElseThrow();
        assertThat(claims.getSubject()).isEqualTo("user-1");
        assertThat(claims.get("email", String.class)).isEqualTo("a@b.c");
    }

    @Test
    void rejectsTokenSignedWithOtherSecretAndExpiredToken() {
        JwtService svc = new JwtService(props(SECRET, "15m"));
        String foreign = Jwts.builder().subject("x")
                .signWith(new SecretKeySpec("another-secret-another-secret-12345".getBytes(StandardCharsets.UTF_8), "HmacSHA256"))
                .compact();
        assertThat(svc.parse(foreign)).isEmpty();
        String expired = Jwts.builder().subject("x").expiration(new Date(System.currentTimeMillis() - 1000))
                .signWith(new SecretKeySpec(SECRET.getBytes(StandardCharsets.UTF_8), "HmacSHA256")).compact();
        assertThat(svc.parse(expired)).isEmpty();
        assertThat(svc.parse("not-a-jwt")).isEmpty();
    }

    @Test
    void secretIsRequired() {
        assertThatThrownBy(() -> new JwtService(props("  ", "15m"))).hasMessageContaining("JWT_SECRET");
    }

    @Test
    void secretShorterThan32BytesIsRejectedAtStartup() {
        assertThatThrownBy(() -> new JwtService(props("a".repeat(31), "15m")))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("at least 32 bytes");
        new JwtService(props("a".repeat(32), "15m")); // exactly 32 bytes is fine
    }

    @Test
    void accessTokensCarryTheAccessTypeAndPurposeTokensDoNot() {
        JwtService svc = new JwtService(props(SECRET, "15m"));
        assertThat(svc.parse(svc.issueAccessToken(Map.of(), "u1")).orElseThrow().get("typ")).isEqualTo("access");
        assertThat(svc.parse(svc.issueToken(Map.of("purpose", "password_setup"), "u1", Duration.ofMinutes(5)))
                .orElseThrow().get("typ")).isNull();
    }

    @Test
    void parsesJsonwebtokenStyleDurations() {
        assertThat(JwtService.parseDuration("15m")).isEqualTo(Duration.ofMinutes(15));
        assertThat(JwtService.parseDuration("1h")).isEqualTo(Duration.ofHours(1));
        assertThat(JwtService.parseDuration("7d")).isEqualTo(Duration.ofDays(7));
        assertThat(JwtService.parseDuration("900")).isEqualTo(Duration.ofSeconds(900));
        assertThat(JwtService.parseDuration(null)).isEqualTo(Duration.ofMinutes(15));
    }
}
