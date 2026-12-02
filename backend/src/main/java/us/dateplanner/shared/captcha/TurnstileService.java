package us.dateplanner.shared.captcha;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;
import us.dateplanner.common.ApiException;
import us.dateplanner.config.AppProperties;
import us.dateplanner.config.SecurityProperties;
import us.dateplanner.shared.redis.RedisService;

/** Cloudflare Turnstile verification (port of captcha/turnstile.service.ts). */
@Service
public class TurnstileService {

    private static final Logger log = LoggerFactory.getLogger(TurnstileService.class);
    static final String VERIFY_URL = "https://challenges.cloudflare.com/turnstile/v0/siteverify";
    private static final String FAILED = "CAPTCHA 검증에 실패했습니다. 다시 시도해주세요.";

    private final String secretKey;
    private final boolean required;
    private final RedisService redis;
    private final RestClient restClient;

    @Autowired
    public TurnstileService(AppProperties props, SecurityProperties security, RedisService redis) {
        this(props, security, redis, defaultClient());
    }

    /**
     * With {@code app.security.turnstile.required=true} a missing secret key aborts startup (fail-closed); otherwise a
     * missing key bypasses verification (dev/test, and prod until the key is configured).
     */
    TurnstileService(AppProperties props, SecurityProperties security, RedisService redis, RestClient restClient) {
        String key = props.turnstileSecretKey();
        this.secretKey = key == null || key.isBlank() ? null : key;
        this.redis = redis;
        this.restClient = restClient;
        this.required = security.turnstile().required();
        if (this.secretKey == null) {
            if (security.turnstile().required()) {
                throw new IllegalStateException(
                        "app.security.turnstile.required=true 이지만 TURNSTILE_SECRET_KEY 가 설정되지 않았습니다. "
                                + "키를 설정하거나 TURNSTILE_REQUIRED=false 로 두세요.");
            }
            log.warn("TURNSTILE_SECRET_KEY 미설정 — CAPTCHA 검증 우회됨 (dev 모드)");
        }
    }

    /** True when app.security.turnstile.required is on (tokens are then demanded on every protected route). */
    public boolean isRequired() {
        return required;
    }

    /** False when no secret key is configured (verification is bypassed). */
    public boolean isEnabled() {
        return secretKey != null;
    }

    /** Explicit connect/read timeouts (the only intentional behaviour change vs NestJS fetch). */
    private static RestClient defaultClient() {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout((int) Duration.ofSeconds(5).toMillis());
        factory.setReadTimeout((int) Duration.ofSeconds(10).toMillis());
        return RestClient.builder().requestFactory(factory).build();
    }

    public void verify(String token, String ip) {
        if (secretKey == null) return; // dev bypass

        if (token == null || token.isEmpty()) {
            throw ApiException.badRequest("CAPTCHA 토큰이 필요합니다.");
        }

        // 1회용 토큰 중복 사용 방지
        String usedKey = "captcha_used:" + sha256Hex(token);
        if (redis.get(usedKey).isPresent()) {
            throw ApiException.badRequest("CAPTCHA 토큰이 이미 사용되었습니다.");
        }

        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("secret", secretKey);
        form.add("response", token);
        if (ip != null && !ip.isEmpty()) form.add("remoteip", ip);

        Map<?, ?> data;
        try {
            data = restClient.post().uri(VERIFY_URL)
                    .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                    .body(form)
                    .retrieve()
                    .body(Map.class);
        } catch (RuntimeException e) {
            log.error("Turnstile 검증 요청 실패: {}", e.getMessage());
            throw ApiException.badRequest(FAILED);
        }

        if (data == null || !Boolean.TRUE.equals(data.get("success"))) {
            Object codes = data == null ? List.of() : data.get("error-codes");
            log.warn("Turnstile 실패 ({}): {}", ip, codes);
            throw ApiException.badRequest(FAILED);
        }

        // 사용 표시 (5분 TTL)
        redis.set(usedKey, "1", Duration.ofSeconds(300));
    }

    private static String sha256Hex(String s) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
