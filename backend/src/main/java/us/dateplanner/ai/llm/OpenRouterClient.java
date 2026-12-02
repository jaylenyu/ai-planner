package us.dateplanner.ai.llm;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import us.dateplanner.config.AppProperties;

/**
 * OpenRouter /chat/completions 호출 (NestJS 의 openai SDK 사용부 대체).
 * 변경점(허용): connect/read timeout 추가.
 */
@Component
public class OpenRouterClient {
    static final String MODEL = "openai/gpt-4o-mini";
    static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(5);
    static final Duration READ_TIMEOUT = Duration.ofSeconds(30);

    private static final ObjectMapper MAPPER = new ObjectMapper();

    public record Usage(long promptTokens, long completionTokens) {}

    /** choices[0] 의 message.content / finish_reason (없으면 null) 과 usage (없으면 null) */
    public record ChatCompletion(String content, String finishReason, Usage usage) {}

    private final String apiKey;
    private final RestClient http;

    @Autowired
    public OpenRouterClient(AppProperties props) {
        this(props.openrouterApiKey(), defaultRestClient());
    }

    OpenRouterClient(String apiKey, RestClient http) {
        this.apiKey = apiKey == null ? "" : apiKey;
        this.http = http;
    }

    static RestClient defaultRestClient() {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(CONNECT_TIMEOUT);
        factory.setReadTimeout(READ_TIMEOUT);
        return RestClient.builder().baseUrl("https://openrouter.ai/api/v1").requestFactory(factory).build();
    }

    public boolean hasApiKey() {
        return !apiKey.isEmpty();
    }

    /** temperature 0.1, max_tokens 200 고정. HTTP 오류/타임아웃/파싱 실패 시 예외. */
    public ChatCompletion chat(String systemPrompt, String userContent) {
        Map<String, Object> body = Map.of(
                "model", MODEL,
                "temperature", 0.1,
                "messages", List.of(
                        Map.of("role", "system", "content", systemPrompt),
                        Map.of("role", "user", "content", userContent)),
                "max_tokens", 200);

        String json = http.post()
                .uri("/chat/completions")
                .header("Authorization", "Bearer " + apiKey)
                .header("HTTP-Referer", "https://date-planner.us")
                .header("X-Title", "AI Itinerary Planner")
                .contentType(MediaType.APPLICATION_JSON)
                .body(body)
                .retrieve()
                .body(String.class);

        try {
            JsonNode root = MAPPER.readTree(json);
            JsonNode choice = root.path("choices").path(0);
            String content = textOrNull(choice.path("message").path("content"));
            String finishReason = textOrNull(choice.path("finish_reason"));
            JsonNode u = root.path("usage");
            Usage usage = u.isObject()
                    ? new Usage(u.path("prompt_tokens").asLong(0), u.path("completion_tokens").asLong(0))
                    : null;
            return new ChatCompletion(content, finishReason, usage);
        } catch (java.io.IOException e) {
            throw new IllegalStateException("OpenRouter 응답 파싱 실패: " + e.getMessage(), e);
        }
    }

    private static String textOrNull(JsonNode n) {
        return n.isMissingNode() || n.isNull() ? null : n.asText();
    }
}
