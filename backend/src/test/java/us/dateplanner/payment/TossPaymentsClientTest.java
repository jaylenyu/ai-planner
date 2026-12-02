package us.dateplanner.payment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withBadRequest;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.time.Duration;
import java.util.Base64;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import us.dateplanner.common.ApiException;

class TossPaymentsClientTest {

    @Test
    void confirm은_Basic_인증과_JSON_본문으로_토스에_POST한다() {
        RestClient.Builder builder = RestClient.builder().baseUrl(TossPaymentsClient.BASE_URL);
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        String basic = Base64.getEncoder().encodeToString("sk_test:".getBytes());
        server.expect(requestTo("https://api.tosspayments.com/v1/payments/confirm"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("Authorization", "Basic " + basic))
                .andExpect(jsonPath("$.paymentKey").value("pk"))
                .andExpect(jsonPath("$.orderId").value("o-1"))
                .andExpect(content().string("{\"paymentKey\":\"pk\",\"orderId\":\"o-1\",\"amount\":3900}"))
                .andRespond(withSuccess("{\"paymentKey\":\"pk\",\"method\":\"카드\",\"status\":\"DONE\"}",
                        MediaType.APPLICATION_JSON));

        Map<String, Object> res = new TossPaymentsClient(builder.build()).confirm("sk_test", "pk", "o-1", 3900L);

        assertThat(res).containsEntry("method", "카드").containsEntry("status", "DONE");
        server.verify();
    }

    @Test
    void 토스가_4xx를_주면_message만_담은_400() {
        RestClient.Builder builder = RestClient.builder().baseUrl(TossPaymentsClient.BASE_URL);
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo("https://api.tosspayments.com/v1/payments/confirm"))
                .andRespond(withBadRequest().body("{\"code\":\"ALREADY_PROCESSED_PAYMENT\",\"message\":\"이미 처리된 결제 입니다.\",\"traceId\":\"secret-trace\"}"));

        assertThatThrownBy(() -> new TossPaymentsClient(builder.build()).confirm("sk", "pk", "o", 1L))
                .isInstanceOfSatisfying(ApiException.class, e -> {
                    assertThat(e.getStatus().value()).isEqualTo(400);
                    assertThat(e.getMessage()).isEqualTo("이미 처리된 결제 입니다.");
                });
    }

    @Test
    void message가_없거나_JSON이_아니거나_너무_길면_정제한다() {
        assertThat(TossPaymentsClient.sanitizedMessage("{\"code\":\"X\"}")).isEqualTo("토스 결제 승인에 실패했습니다.");
        assertThat(TossPaymentsClient.sanitizedMessage("<html>stack trace</html>")).isEqualTo("토스 결제 승인에 실패했습니다.");
        assertThat(TossPaymentsClient.sanitizedMessage("{\"message\":\"" + "가".repeat(300) + "\"}")).hasSize(101);
    }

    @Test
    void lookupByOrderId는_주문번호로_GET하고_404는_empty_그_외_오류는_502() {
        RestClient.Builder builder = RestClient.builder().baseUrl(TossPaymentsClient.BASE_URL);
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        String basic = Base64.getEncoder().encodeToString("sk_test:".getBytes());
        server.expect(requestTo("https://api.tosspayments.com/v1/payments/orders/o-1"))
                .andExpect(method(HttpMethod.GET))
                .andExpect(header("Authorization", "Basic " + basic))
                .andRespond(withSuccess("{\"orderId\":\"o-1\",\"status\":\"CANCELED\"}", MediaType.APPLICATION_JSON));
        server.expect(requestTo("https://api.tosspayments.com/v1/payments/orders/o-2"))
                .andRespond(org.springframework.test.web.client.response.MockRestResponseCreators.withResourceNotFound());
        server.expect(requestTo("https://api.tosspayments.com/v1/payments/orders/o-3"))
                .andRespond(org.springframework.test.web.client.response.MockRestResponseCreators.withServerError());
        TossPaymentsClient client = new TossPaymentsClient(builder.build());

        assertThat(client.lookupByOrderId("sk_test", "o-1")).get()
                .satisfies(m -> assertThat(m).containsEntry("status", "CANCELED"));
        assertThat(client.lookupByOrderId("sk_test", "o-2")).isEmpty();
        assertThatThrownBy(() -> client.lookupByOrderId("sk_test", "o-3"))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.getStatus().value()).isEqualTo(502));
    }

    @Test
    void 빈_오류_본문이면_기본_메시지() {
        RestClient.Builder builder = RestClient.builder().baseUrl(TossPaymentsClient.BASE_URL);
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo("https://api.tosspayments.com/v1/payments/confirm"))
                .andRespond(withBadRequest());

        assertThatThrownBy(() -> new TossPaymentsClient(builder.build()).confirm("sk", "pk", "o", 1L))
                .hasMessage("토스 결제 승인에 실패했습니다.");
    }

    @Test
    void 응답이_read_timeout을_넘기면_예외로_끊는다() throws Exception {
        HttpServer slow = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        slow.createContext("/", exchange -> {
            try {
                Thread.sleep(2000);
                exchange.sendResponseHeaders(200, -1);
            } catch (Exception ignored) {
                // client gave up
            } finally {
                exchange.close();
            }
        });
        slow.start();
        try {
            TossPaymentsClient client = new TossPaymentsClient(
                    "http://127.0.0.1:" + slow.getAddress().getPort(), Duration.ofSeconds(1), Duration.ofMillis(300));
            long start = System.nanoTime();
            assertThatThrownBy(() -> client.confirm("sk", "pk", "o", 1L)).isInstanceOf(ResourceAccessException.class);
            assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofMillis(1800));
        } finally {
            slow.stop(0);
        }
    }
}
