package us.dateplanner.admin;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Duration;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

@Component
class HttpOpenRouterUsageClient implements OpenRouterUsageClient {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final RestClient http;

    HttpOpenRouterUsageClient() {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(5));
        factory.setReadTimeout(Duration.ofSeconds(5));
        this.http = RestClient.builder().baseUrl("https://openrouter.ai/api/v1").requestFactory(factory).build();
    }

    @Override
    public double fetchUsage(String apiKey) {
        Double usage = http.get().uri("/auth/key").header("Authorization", "Bearer " + apiKey)
                .exchange((req, res) -> {
                    if (!res.getStatusCode().is2xxSuccessful()) {
                        throw new HttpStatusException(res.getStatusCode().value());
                    }
                    JsonNode node = MAPPER.readTree(res.getBody()).path("data").path("usage");
                    if (!node.isNumber()) {
                        throw new IllegalStateException("data.usage is missing");
                    }
                    return node.asDouble();
                });
        return usage;
    }
}
