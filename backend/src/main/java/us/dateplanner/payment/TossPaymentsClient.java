package us.dateplanner.payment;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;
import us.dateplanner.common.ApiException;

/**
 * Toss Payments REST client: POST /v1/payments/confirm and GET /v1/payments/orders/{orderId}. Compared with NestJS
 * it adds explicit connect/read timeouts (Node fetch had none), the order lookup used to verify webhooks, and
 * sanitized error messages.
 */
@Component
public class TossPaymentsClient {

    private static final Logger log = LoggerFactory.getLogger(TossPaymentsClient.class);
    private static final ObjectMapper MAPPER = new ObjectMapper();

    static final String BASE_URL = "https://api.tosspayments.com";
    static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(3);
    static final Duration READ_TIMEOUT = Duration.ofSeconds(10);
    static final String DEFAULT_ERROR = "토스 결제 승인에 실패했습니다.";
    static final int MAX_ERROR_LENGTH = 100;

    private final RestClient restClient;

    public TossPaymentsClient() {
        this(BASE_URL, CONNECT_TIMEOUT, READ_TIMEOUT);
    }

    TossPaymentsClient(String baseUrl, Duration connectTimeout, Duration readTimeout) {
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(
                HttpClient.newBuilder().connectTimeout(connectTimeout).build());
        factory.setReadTimeout(readTimeout);
        this.restClient = RestClient.builder().baseUrl(baseUrl).requestFactory(factory).build();
    }

    /** Test seam for MockRestServiceServer. */
    TossPaymentsClient(RestClient restClient) {
        this.restClient = restClient;
    }

    /** Returns the parsed Toss response. Non-2xx becomes 400 with a sanitized message (never the raw Toss body). */
    public Map<String, Object> confirm(String secretKey, String paymentKey, String orderId, Number amount) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("paymentKey", paymentKey);
        body.put("orderId", orderId);
        body.put("amount", amount);
        try {
            return restClient.post()
                    .uri("/v1/payments/confirm")
                    .header(HttpHeaders.AUTHORIZATION, basic(secretKey))
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(body)
                    .retrieve()
                    .body(new ParameterizedTypeReference<Map<String, Object>>() {});
        } catch (RestClientResponseException e) {
            String text = e.getResponseBodyAsString();
            log.warn("Toss confirm failed: status={} order={} body={}", e.getStatusCode().value(), orderId, text);
            throw new ApiException(HttpStatus.BAD_REQUEST, sanitizedMessage(text));
        }
    }

    /**
     * GET /v1/payments/orders/{orderId}: the authoritative state of a payment. Empty when Toss has no such payment
     * (404); any other failure is a 502 so the caller (the webhook) can ask Toss to retry.
     */
    public Optional<Map<String, Object>> lookupByOrderId(String secretKey, String orderId) {
        try {
            return Optional.ofNullable(restClient.get()
                    .uri("/v1/payments/orders/{orderId}", orderId)
                    .header(HttpHeaders.AUTHORIZATION, basic(secretKey))
                    .retrieve()
                    .body(new ParameterizedTypeReference<Map<String, Object>>() {}));
        } catch (RestClientResponseException e) {
            if (e.getStatusCode().value() == 404) {
                return Optional.empty();
            }
            log.warn("Toss lookup failed: status={} order={}", e.getStatusCode().value(), orderId);
            throw new ApiException(HttpStatus.BAD_GATEWAY, "결제 상태를 확인하지 못했습니다.");
        } catch (RuntimeException e) {
            log.warn("Toss lookup error: order={} cause={}", orderId, e.toString());
            throw new ApiException(HttpStatus.BAD_GATEWAY, "결제 상태를 확인하지 못했습니다.");
        }
    }

    private static String basic(String secretKey) {
        return "Basic " + Base64.getEncoder().encodeToString((secretKey + ":").getBytes(StandardCharsets.UTF_8));
    }

    /** Only Toss's human-readable "message" (length-capped) reaches the client; code, traceId etc. stay in the log. */
    static String sanitizedMessage(String body) {
        if (body == null || body.isBlank()) {
            return DEFAULT_ERROR;
        }
        try {
            JsonNode message = MAPPER.readTree(body).get("message");
            if (message != null && message.isTextual() && !message.asText().isBlank()) {
                String m = message.asText().strip();
                return m.length() > MAX_ERROR_LENGTH ? m.substring(0, MAX_ERROR_LENGTH) + "…" : m;
            }
        } catch (Exception ignored) {
            // not JSON
        }
        return DEFAULT_ERROR;
    }
}
