package us.dateplanner.security;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Date;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.stereotype.Component;
import us.dateplanner.config.AppProperties;

/** HS256 access-token signing/verification compatible with the NestJS @nestjs/jwt tokens. */
@Component
public class JwtService {

    public static final String TYP_CLAIM = "typ";
    public static final String TYP_ACCESS = "access";
    /** HS256 needs a key at least as long as the hash output (RFC 7518 3.2). */
    static final int MIN_SECRET_BYTES = 32;

    private static final Pattern DURATION = Pattern.compile("^(\\d+)\\s*(ms|s|m|h|d|w)?$");

    private final SecretKey key;
    private final Duration expiresIn;

    public JwtService(AppProperties props) {
        String secret = props.jwt().secret() == null ? "" : props.jwt().secret().trim();
        if (secret.isEmpty()) {
            throw new IllegalStateException("JWT_SECRET is required");
        }
        if (secret.getBytes(StandardCharsets.UTF_8).length < MIN_SECRET_BYTES) {
            throw new IllegalStateException("JWT_SECRET must be at least " + MIN_SECRET_BYTES + " bytes");
        }
        this.key = new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256");
        this.expiresIn = parseDuration(props.jwt().expiresIn());
    }

    /** Claims: sub, nickname, role, adminReadOnly (+ email when present), like AuthService.generateTokenPair. */
    public String issueAccessToken(Map<String, Object> claims, String userId) {
        return issueAccessToken(claims, userId, expiresIn);
    }

    /** Access token (typ=access) with a custom lifetime, e.g. the 10-minute public demo session. */
    public String issueAccessToken(Map<String, Object> claims, String userId, Duration ttl) {
        Map<String, Object> withType = new java.util.LinkedHashMap<>(claims);
        withType.put(TYP_CLAIM, TYP_ACCESS);
        return issueToken(withType, userId, ttl);
    }

    /** Same signing key, custom lifetime (e.g. the 5-minute password_setup verify token). */
    public String issueToken(Map<String, Object> claims, String subject, Duration ttl) {
        Date now = new Date();
        return Jwts.builder()
                .claims(claims)
                .subject(subject)
                .issuedAt(now)
                .expiration(new Date(now.getTime() + ttl.toMillis()))
                .signWith(key, Jwts.SIG.HS256)
                .compact();
    }

    /** Returns the verified claims, or empty when the token is invalid/expired/not HS256. */
    public Optional<Claims> parse(String token) {
        try {
            return Optional.of(Jwts.parser().verifyWith(key).build().parseSignedClaims(token).getPayload());
        } catch (JwtException | IllegalArgumentException e) {
            return Optional.empty();
        }
    }

    /** jsonwebtoken-style duration: "15m", "1h", "7d"; a bare number means seconds. */
    static Duration parseDuration(String value) {
        String v = value == null || value.isBlank() ? "15m" : value.trim().toLowerCase();
        Matcher m = DURATION.matcher(v);
        if (!m.matches()) {
            throw new IllegalStateException("Invalid JWT_EXPIRES_IN: " + value);
        }
        long n = Long.parseLong(m.group(1));
        String unit = m.group(2) == null ? "s" : m.group(2);
        return switch (unit) {
            case "ms" -> Duration.ofMillis(n);
            case "s" -> Duration.ofSeconds(n);
            case "m" -> Duration.ofMinutes(n);
            case "h" -> Duration.ofHours(n);
            case "d" -> Duration.ofDays(n);
            default -> Duration.ofDays(7 * n);
        };
    }
}
