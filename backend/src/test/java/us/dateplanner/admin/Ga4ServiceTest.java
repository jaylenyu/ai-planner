package us.dateplanner.admin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import us.dateplanner.config.AppProperties;

class Ga4ServiceTest {

    Ga4Gateway gateway = mock(Ga4Gateway.class);
    Clock clock = Clock.fixed(Instant.parse("2026-11-15T10:00:00Z"), ZoneOffset.UTC);

    Ga4Service service(AppProperties.Ga4 props) {
        return new Ga4Service(gateway, props, clock);
    }

    private static Ga4Gateway.Row row(List<String> dims, String... metrics) {
        return new Ga4Gateway.Row(dims, List.of(metrics));
    }

    @Test
    void 설정이_없으면_호출없이_configured_false() {
        OpsResponses.Ga4 res = service(new AppProperties.Ga4("", "", "", "")).getOverview();
        assertThat(res.configured()).isFalse();
        assertThat(res.available()).isFalse();
        assertThat(res.error()).isEqualTo("GA4가 설정되지 않았습니다.");
        assertThat(res.summary()).isEqualTo(new OpsResponses.Ga4Summary(0, 0, 0));
        assertThat(res.trend()).isEmpty();
        verify(gateway, never()).runReport(any(), any(), any());
    }

    @Test
    void propertyId만_있고_자격증명이_없거나_파일이_비어있으면_미설정(@TempDir Path dir) throws IOException {
        assertThat(service(new AppProperties.Ga4("123", "", "", "")).getOverview().configured()).isFalse();
        Path empty = Files.createFile(dir.resolve("empty.json"));
        assertThat(service(new AppProperties.Ga4("123", "", "", empty.toString())).getOverview().configured()).isFalse();
        assertThat(service(new AppProperties.Ga4("123", "", "", dir.resolve("missing.json").toString())).getOverview().configured()).isFalse();
    }

    @Test
    void 인라인_자격증명으로_overview를_조립하고_캐시한다() {
        when(gateway.runReport(any(), any(), any())).thenAnswer(inv -> {
            Ga4Gateway.Query q = inv.getArgument(2);
            if (q.dimensions().isEmpty()) {
                return List.of(row(List.of(), q.metrics().get(0).equals("bounceRate") ? "0.42" : "7"));
            }
            return switch (q.dimensions().get(0)) {
                case "date" -> List.of(row(List.of("20261114"), "5"), row(List.of("20261115"), "9"));
                case "pagePath" -> List.of(row(List.of(""), "100"), row(List.of("/plan"), "50"));
                default -> List.of(row(List.of(""), "30"), row(List.of("Organic Search"), "20"));
            };
        });
        Ga4Service s = service(new AppProperties.Ga4("123", "sa@x.iam", "line1\\nline2", ""));

        OpsResponses.Ga4 res = s.getOverview();

        assertThat(res.configured()).isTrue();
        assertThat(res.available()).isTrue();
        assertThat(res.error()).isNull();
        assertThat(res.summary()).isEqualTo(new OpsResponses.Ga4Summary(7, 7, 0.42));
        assertThat(res.trend()).containsExactly(new OpsResponses.Ga4TrendPoint("2026-11-14", 5), new OpsResponses.Ga4TrendPoint("2026-11-15", 9));
        assertThat(res.topPages()).containsExactly(new OpsResponses.Ga4TopPage("/", 100), new OpsResponses.Ga4TopPage("/plan", 50));
        assertThat(res.acquisition()).containsExactly(new OpsResponses.Ga4Acquisition("Unassigned", 30),
                new OpsResponses.Ga4Acquisition("Organic Search", 20));
        verify(gateway, times(6)).runReport(
                org.mockito.ArgumentMatchers.eq(new Ga4Gateway.Auth(null, "sa@x.iam", "line1\nline2")),
                org.mockito.ArgumentMatchers.eq("properties/123"), any());

        s.getOverview();
        verify(gateway, times(6)).runReport(any(), any(), any());
    }

    @Test
    void 파일_자격증명이_인라인보다_우선하고_properties_접두사는_유지(@TempDir Path dir) throws IOException {
        Path file = Files.writeString(dir.resolve("key.json"), "{}");
        when(gateway.runReport(any(), any(), any())).thenReturn(List.of());
        service(new AppProperties.Ga4("properties/9", "sa@x", "key", file.toString())).getOverview();
        verify(gateway, times(6)).runReport(
                org.mockito.ArgumentMatchers.eq(new Ga4Gateway.Auth(file.toString(), null, null)),
                org.mockito.ArgumentMatchers.eq("properties/9"), any());
    }

    @Test
    void SDK_예외는_available_false와_빈_데이터() {
        when(gateway.runReport(any(), any(), any())).thenThrow(new RuntimeException("PERMISSION_DENIED"));
        OpsResponses.Ga4 res = service(new AppProperties.Ga4("1", "e", "k", "")).getOverview();
        assertThat(res.configured()).isTrue();
        assertThat(res.available()).isFalse();
        assertThat(res.error()).isEqualTo("PERMISSION_DENIED");
        assertThat(res.summary()).isEqualTo(new OpsResponses.Ga4Summary(0, 0, 0));
        assertThat(res.topPages()).isEmpty();
    }
}
