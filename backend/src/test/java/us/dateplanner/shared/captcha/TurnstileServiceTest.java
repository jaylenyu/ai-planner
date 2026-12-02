package us.dateplanner.shared.captcha;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.time.Duration;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import us.dateplanner.common.ApiException;
import us.dateplanner.config.AppProperties;
import us.dateplanner.config.SecurityProperties;
import us.dateplanner.shared.redis.RedisService;

class TurnstileServiceTest {

    RedisService redis = mock(RedisService.class);
    MockRestServiceServer server;
    RestClient client;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        client = builder.build();
        when(redis.get(anyString())).thenReturn(Optional.empty());
    }

    private TurnstileService service(String secret) {
        return service(secret, false);
    }

    private TurnstileService service(String secret, boolean required) {
        AppProperties props = mock(AppProperties.class);
        when(props.turnstileSecretKey()).thenReturn(secret);
        SecurityProperties sec = new SecurityProperties(null, null, null, new SecurityProperties.Turnstile(required), null, null);
        return new TurnstileService(props, sec, redis, client);
    }

    @Test
    void requiredWithoutSecretKeyFailsStartup() {
        assertThatThrownBy(() -> service("", true))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("TURNSTILE_SECRET_KEY");
        assertThatThrownBy(() -> service(null, true)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> service("   ", true)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void requiredWithKeyStartsAndRejectsMissingOrFailedTokens() {
        TurnstileService required = service("sec", true);
        assertThat(required.isRequired()).isTrue();
        assertThatThrownBy(() -> required.verify(null, "ip")).isInstanceOf(ApiException.class)
                .hasMessage("CAPTCHA 토큰이 필요합니다.");
        assertThatThrownBy(() -> required.verify("", "ip")).isInstanceOf(ApiException.class)
                .hasMessage("CAPTCHA 토큰이 필요합니다.");

        server.expect(requestTo(TurnstileService.VERIFY_URL))
                .andRespond(withSuccess("{\"success\":false}", MediaType.APPLICATION_JSON));
        assertThatThrownBy(() -> required.verify("bad", "ip")).isInstanceOf(ApiException.class)
                .hasMessage("CAPTCHA 검증에 실패했습니다. 다시 시도해주세요.");
    }

    @Test
    void notRequiredWithoutKeyStillBypasses() {
        TurnstileService dev = service("", false);
        assertThat(dev.isRequired()).isFalse();
        assertThat(dev.isEnabled()).isFalse();
        dev.verify(null, "ip");
    }

    @Test
    void bypassWhenSecretMissing() {
        service("").verify("", "1.1.1.1");
        service(null).verify(null, null);
        verify(redis, never()).get(anyString());
    }

    @Test
    void missingTokenIs400() {
        assertThatThrownBy(() -> service("sec").verify("", "ip"))
                .isInstanceOf(ApiException.class).hasMessage("CAPTCHA 토큰이 필요합니다.");
    }

    @Test
    void alreadyUsedTokenIs400() {
        when(redis.get(anyString())).thenReturn(Optional.of("1"));
        assertThatThrownBy(() -> service("sec").verify("tok", "ip"))
                .isInstanceOf(ApiException.class).hasMessage("CAPTCHA 토큰이 이미 사용되었습니다.");
    }

    @Test
    void successPostsFormAndMarksTokenUsedFor5Minutes() {
        server.expect(requestTo(TurnstileService.VERIFY_URL))
                .andExpect(method(HttpMethod.POST))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_FORM_URLENCODED))
                .andExpect(content().string("secret=sec&response=tok&remoteip=9.9.9.9"))
                .andRespond(withSuccess("{\"success\":true}", MediaType.APPLICATION_JSON));

        service("sec").verify("tok", "9.9.9.9");

        server.verify();
        verify(redis).set(org.mockito.ArgumentMatchers.startsWith("captcha_used:"), org.mockito.ArgumentMatchers.eq("1"),
                org.mockito.ArgumentMatchers.eq(Duration.ofSeconds(300)));
    }

    @Test
    void remoteIpOmittedWhenAbsent() {
        server.expect(requestTo(TurnstileService.VERIFY_URL))
                .andExpect(content().string("secret=sec&response=tok"))
                .andRespond(withSuccess("{\"success\":true}", MediaType.APPLICATION_JSON));
        service("sec").verify("tok", null);
        server.verify();
    }

    @Test
    void unsuccessfulResponseIs400AndNotMarkedUsed() {
        server.expect(requestTo(TurnstileService.VERIFY_URL))
                .andRespond(withSuccess("{\"success\":false,\"error-codes\":[\"invalid-input-response\"]}",
                        MediaType.APPLICATION_JSON));
        assertThatThrownBy(() -> service("sec").verify("tok", "ip"))
                .isInstanceOf(ApiException.class).hasMessage("CAPTCHA 검증에 실패했습니다. 다시 시도해주세요.");
        verify(redis, never()).set(anyString(), anyString(), org.mockito.ArgumentMatchers.any(Duration.class));
    }

    @Test
    void transportErrorIs400() {
        server.expect(requestTo(TurnstileService.VERIFY_URL)).andRespond(withServerError());
        assertThatThrownBy(() -> service("sec").verify("tok", "ip"))
                .isInstanceOf(ApiException.class).hasMessage("CAPTCHA 검증에 실패했습니다. 다시 시도해주세요.");
    }

    @Test
    void malformedBodyIs400() {
        server.expect(requestTo(TurnstileService.VERIFY_URL))
                .andRespond(withSuccess("<html>", MediaType.APPLICATION_JSON));
        assertThat(catchApi(() -> service("sec").verify("tok", "ip"))).isEqualTo("CAPTCHA 검증에 실패했습니다. 다시 시도해주세요.");
    }

    private static String catchApi(Runnable r) {
        try {
            r.run();
            return null;
        } catch (ApiException e) {
            return e.getMessage();
        }
    }
}
