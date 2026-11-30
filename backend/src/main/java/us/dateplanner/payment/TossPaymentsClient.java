package us.dateplanner.payment;

import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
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
 * POST https://api.tosspayments.com/v1/payments/confirm. The only intentional change from NestJS
 * is the explicit connect/read timeout (Node fetch had none).
 */
@Component
public class TossPaymentsClient {

    static final String BASE_URL = "https://api.tosspayments.com";
    static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(3);
    static final Duration READ_TIMEOUT = Duration.ofSeconds(10);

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

    /** Returns the parsed Toss response. Non-2xx becomes 400 carrying the raw Toss body (as NestJS did). */
    public Map<String, Object> confirm(String secretKey, String paymentKey, String orderId, Number amount) {
        String basic = Base64.getEncoder().encodeToString((secretKey + ":").getBytes(StandardCharsets.UTF_8));
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("paymentKey", paymentKey);
        body.put("orderId", orderId);
        body.put("amount", amount);
        try {
            return restClient.post()
                    .uri("/v1/payments/confirm")
                    .header(HttpHeaders.AUTHORIZATION, "Basic " + basic)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(body)
                    .retrieve()
                    .body(new ParameterizedTypeReference<Map<String, Object>>() {});
        } catch (RestClientResponseException e) {
            String text = e.getResponseBodyAsString();
            throw new ApiException(HttpStatus.BAD_REQUEST,
                    text == null || text.isEmpty() ? "토스 결제 승인에 실패했습니다." : text);
        }
    }
}
