package us.dateplanner.sentry;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import io.sentry.Breadcrumb;
import io.sentry.Sentry;
import io.sentry.SentryEvent;
import io.sentry.protocol.Request;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import us.dateplanner.common.ApiException;
import us.dateplanner.common.GlobalExceptionHandler;

@WebMvcTest(controllers = SentryReportingTest.Boom.class)
@AutoConfigureMockMvc(addFilters = false)
@Import({GlobalExceptionHandler.class, SentryExceptionReporter.class, SentryReportingTest.Boom.class})
class SentryReportingTest {

    @RestController
    static class Boom {
        @GetMapping("/boom")
        String boom() {
            throw new IllegalStateException("kaboom");
        }

        @GetMapping("/bad")
        String bad() {
            throw ApiException.badRequest("nope");
        }
    }

    private final List<SentryEvent> events = new CopyOnWriteArrayList<>();
    private final SentryEventSanitizer sanitizer = new SentryEventSanitizer();

    @Autowired MockMvc mvc;

    @BeforeEach
    void initSentry() {
        Sentry.init(options -> {
            options.setDsn("https://key@localhost.invalid/1");
            options.setEnvironment("test");
            options.setIgnoredErrors(List.of("(?s).*ChunkLoadError.*", "(?s).*ResizeObserver.*"));
            options.setBeforeSend((event, hint) -> {
                SentryEvent sanitized = sanitizer.execute(event, hint);
                events.add(sanitized);
                return null; // never send
            });
        });
    }

    @AfterEach
    void closeSentry() {
        Sentry.close();
    }

    @Test
    void 처리되지_않은_예외는_보고되고_응답은_기존_500_형태_그대로다() throws Exception {
        mvc.perform(get("/api/boom?code=secret&x=1"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.message").value("서버 오류가 발생했습니다."))
                .andExpect(jsonPath("$.statusCode").doesNotExist());

        assertThat(events).hasSize(1);
        SentryEvent event = events.get(0);
        assertThat(event.getThrowable()).isInstanceOf(IllegalStateException.class);
        assertThat(event.getExtras()).containsEntry("method", "GET");
        assertThat(event.getExtras().get("path")).isEqualTo("/api/boom?code=[Filtered]&x=1");
    }

    @Test
    void 원본_필터처럼_4xx_HttpException도_보고하고_응답_본문은_바꾸지_않는다() throws Exception {
        mvc.perform(get("/api/bad"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("nope"))
                .andExpect(jsonPath("$.error").value("Bad Request"))
                .andExpect(jsonPath("$.statusCode").value(400));

        assertThat(events).hasSize(1);
        assertThat(events.get(0).getThrowable()).isInstanceOf(ApiException.class);
    }

    @Test
    void 존재하지_않는_경로_404도_원본처럼_보고한다() throws Exception {
        mvc.perform(get("/api/nothing-here"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("Cannot GET /api/nothing-here"));

        assertThat(events).hasSize(1);
    }

    @Test
    void ignoredErrors_패턴에_맞는_메시지는_보고하지_않는다() {
        Sentry.captureException(new RuntimeException("ChunkLoadError: Loading chunk 5 failed"));
        Sentry.captureException(new RuntimeException("ResizeObserver loop limit exceeded"));
        Sentry.captureException(new RuntimeException("real problem"));

        assertThat(events).hasSize(1);
        assertThat(events.get(0).getThrowable()).hasMessage("real problem");
    }

    @Test
    void DSN이_없으면_Sentry는_비활성이고_캡처해도_아무일도_없다() {
        Sentry.close();
        Sentry.init(options -> options.setDsn(""));

        assertThat(Sentry.isEnabled()).isFalse();
        Sentry.captureException(new RuntimeException("ignored"));
        assertThat(events).isEmpty();
    }

    @Test
    void sanitizer는_결제_비밀번호_캡차_필드도_가린다() {
        SentryEvent event = new SentryEvent();
        event.setExtras(Map.of("newPassword", "a", "currentPassword", "b", "verifyToken", "c",
                "paymentKey", "d", "captchaToken", "e", "keep", "ok"));
        Request request = new Request();
        request.setUrl("https://x.example/pay?paymentKey=pk_live&orderId=o1&captchaToken=zz");
        event.setRequest(request);

        SentryEvent out = sanitizer.execute(event, new io.sentry.Hint());

        assertThat(out.getExtras()).containsEntry("newPassword", "[Filtered]")
                .containsEntry("currentPassword", "[Filtered]").containsEntry("verifyToken", "[Filtered]")
                .containsEntry("paymentKey", "[Filtered]").containsEntry("captchaToken", "[Filtered]")
                .containsEntry("keep", "ok");
        assertThat(out.getRequest().getUrl()).isEqualTo("https://x.example/pay?paymentKey=[Filtered]&orderId=o1&captchaToken=[Filtered]");
    }

    @Test
    @SuppressWarnings("unchecked")
    void sanitizer는_민감_필드와_쿼리_토큰을_가린다() {
        SentryEvent event = new SentryEvent();
        event.setExtras(Map.of(
                "Authorization", "Bearer abc",
                "nested", Map.of("password", "pw", "ok", "/cb?token=abc&a=1"),
                "list", List.of("/x?access_token=zzz")));
        Request request = new Request();
        request.setUrl("https://api.example.com/auth/cb?code=123&state=s");
        request.setQueryString("refresh_token=r1&a=2");
        request.setCookies("sid=1");
        request.setHeaders(Map.of("cookie", "sid=1", "accept", "json"));
        event.setRequest(request);
        Breadcrumb crumb = new Breadcrumb("GET /y?password=p");
        crumb.setData("token", "t");
        event.addBreadcrumb(crumb);

        SentryEvent out = sanitizer.execute(event, new io.sentry.Hint());

        assertThat(out.getExtras()).containsEntry("Authorization", "[Filtered]");
        assertThat((Map<Object, Object>) out.getExtras().get("nested"))
                .containsEntry("password", "[Filtered]")
                .containsEntry("ok", "/cb?token=[Filtered]&a=1");
        assertThat(out.getExtras().get("list")).isEqualTo(List.of("/x?access_token=[Filtered]"));
        assertThat(out.getRequest().getUrl()).isEqualTo("https://api.example.com/auth/cb?code=[Filtered]&state=s");
        assertThat(out.getRequest().getQueryString()).isEqualTo("refresh_token=[Filtered]&a=2");
        assertThat(out.getRequest().getCookies()).isEqualTo("[Filtered]");
        assertThat(out.getRequest().getHeaders()).containsEntry("cookie", "[Filtered]").containsEntry("accept", "json");
        assertThat(out.getBreadcrumbs().get(0).getMessage()).isEqualTo("GET /y?password=[Filtered]");
        assertThat(out.getBreadcrumbs().get(0).getData()).containsEntry("token", "[Filtered]");
    }
}
