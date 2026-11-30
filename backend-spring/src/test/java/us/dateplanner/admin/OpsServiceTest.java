package us.dateplanner.admin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.ArgumentMatchers.nullable;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import us.dateplanner.config.AppProperties;

class OpsServiceTest {

    static final Instant NOW = Instant.parse("2026-11-15T10:00:00Z");

    AdminRepository repo = mock(AdminRepository.class);
    CloudWatchLogsGateway cw = mock(CloudWatchLogsGateway.class);
    CostExplorerGateway ce = mock(CostExplorerGateway.class);
    SentryClient sentry = mock(SentryClient.class);
    OpenRouterUsageClient openRouter = mock(OpenRouterUsageClient.class);

    private static final class MovableClock extends Clock {
        Instant now = NOW;

        @Override public java.time.ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(java.time.ZoneId zone) { return this; }
        @Override public Instant instant() { return now; }
    }

    MovableClock clock = new MovableClock();

    OpsService service(String region, String sentryOrg, String openrouterKey) {
        AppProperties.Aws aws = new AppProperties.Aws(region, "AK", "SK", "/lg/backend", "/lg/frontend");
        AppProperties.Sentry s = new AppProperties.Sentry("", sentryOrg, "proj-a, proj-b", sentryOrg == null ? "" : "tok");
        AppProperties props = new AppProperties(null, null, null, null, 30, null, openrouterKey, null, null, null,
                null, 500, 1.5, true, null, null, null, aws, null, s);
        return new OpsService(repo, cw, ce, sentry, openRouter, props, clock);
    }

    @BeforeEach
    void stubFallbackQueries() {
        when(repo.recentApiUsage(any(), anyInt())).thenReturn(List.of());
        when(repo.apiUsageBetween(any(), any())).thenReturn(List.of());
    }

    // ------------------------------------------------------------------ logs

    @Test
    void 로그_레벨_추론() {
        assertThat(OpsService.inferLogLevel("uncaught exception at x")).isEqualTo("ERROR");
        assertThat(OpsService.inferLogLevel("NullPointerException")).isEqualTo("INFO");
        assertThat(OpsService.inferLogLevel("FATAL boot")).isEqualTo("ERROR");
        assertThat(OpsService.inferLogLevel("a warning here")).isEqualTo("WARN");
        assertThat(OpsService.inferLogLevel("errors are fine")).isEqualTo("INFO");
        assertThat(OpsService.inferLogLevel("hello")).isEqualTo("INFO");
    }

    @Test
    void 리전이_없으면_CloudWatch를_호출하지_않고_DB_fallback() {
        Map<String, Object> row = Map.of("timestamp", NOW, "cost", 0.05, "endpoint", "/plan", "userAgent", "UA");
        when(repo.recentApiUsage("pl", 25)).thenReturn(List.of(row));

        OpsResponses.Logs res = service("", null, "").getOpsLogs("backend", "pl");

        assertThat(res.configured()).isFalse();
        assertThat(res.available()).isFalse();
        assertThat(res.source()).isEqualTo("fallback");
        assertThat(res.error()).isEqualTo("CloudWatch 로그가 설정되지 않았습니다.");
        assertThat(res.lines()).singleElement().satisfies(l -> {
            assertThat(l.level()).isEqualTo("WARN");
            assertThat(l.message()).isEqualTo("[/plan] UA");
            assertThat(l.timestamp()).isEqualTo("2026-11-15T10:00:00.000Z");
            assertThat(l.raw()).isEqualTo(row);
        });
        verify(cw, never()).filterLogEvents(any(), any(), any(), any(), any(), anyInt());
    }

    @Test
    void CloudWatch_성공시_이벤트를_변환하고_빈_검색어는_필터없음() {
        when(cw.filterLogEvents(any(), any(), any(), any(), any(), anyInt())).thenReturn(List.of(
                new CloudWatchLogsGateway.Event(1_700_000_000_123L, "ERROR boom"),
                new CloudWatchLogsGateway.Event(null, null)));

        OpsResponses.Logs res = service("ap-northeast-2", null, "").getOpsLogs("frontend", "");

        assertThat(res.configured()).isTrue();
        assertThat(res.available()).isTrue();
        assertThat(res.source()).isEqualTo("cloudwatch");
        assertThat(res.container()).isEqualTo("frontend");
        assertThat(res.search()).isEmpty();
        assertThat(res.lines().get(0).timestamp()).isEqualTo("2023-11-14T22:13:20.123Z");
        assertThat(res.lines().get(0).level()).isEqualTo("ERROR");
        assertThat(res.lines().get(1).message()).isEmpty();
        assertThat(res.lines().get(1).timestamp()).isEqualTo("2026-11-15T10:00:00.000Z");
        verify(cw).filterLogEvents("ap-northeast-2", "AK", "SK", "/lg/frontend", null, 50);
    }

    @Test
    void CloudWatch_예외는_fallback_available_false로_메시지를_전달() {
        when(cw.filterLogEvents(any(), any(), any(), any(), any(), anyInt())).thenThrow(new RuntimeException("denied"));

        OpsResponses.Logs res = service("ap-northeast-2", null, "").getOpsLogs("backend", "x");

        assertThat(res.configured()).isTrue();
        assertThat(res.available()).isFalse();
        assertThat(res.source()).isEqualTo("fallback");
        assertThat(res.error()).isEqualTo("denied");
        assertThat(res.lines()).isEmpty();
        verify(cw).filterLogEvents("ap-northeast-2", "AK", "SK", "/lg/backend", "x", 50);
    }

    // ------------------------------------------------------------------ cost

    @Test
    void 리전이_없으면_Cost_Explorer_없이_ApiUsage로_집계() {
        when(repo.apiUsageBetween(Instant.parse("2026-11-01T00:00:00Z"), NOW)).thenReturn(List.of(
                Map.of("endpoint", "/plan/generate", "cost", 0.5, "timestamp", Instant.parse("2026-11-02T01:00:00Z")),
                Map.of("endpoint", "/auth/login", "cost", 0.25, "timestamp", Instant.parse("2026-11-02T05:00:00Z")),
                Map.of("endpoint", "/payment/x", "cost", 1.0, "timestamp", Instant.parse("2026-11-01T05:00:00Z")),
                Map.of("endpoint", "/zzz", "cost", 2.0, "timestamp", Instant.parse("2026-11-03T05:00:00Z"))));

        OpsResponses.Cost res = service("", null, "").getOpsCost(false);

        assertThat(res.configured()).isFalse();
        assertThat(res.available()).isFalse();
        assertThat(res.source()).isEqualTo("fallback");
        assertThat(res.error()).isEqualTo("Cost Explorer가 설정되지 않았습니다.");
        assertThat(res.currency()).isEqualTo("USD");
        assertThat(res.total()).isEqualTo(3.75);
        assertThat(res.monthly()).isEqualTo(3.75);
        assertThat(res.byService()).containsEntry("Plan API", 0.5).containsEntry("Auth", 0.25)
                .containsEntry("Payment", 1.0).containsEntry("Other", 2.0);
        assertThat(res.points()).extracting(OpsResponses.CostPoint::date).containsExactly("2026-11-01", "2026-11-02", "2026-11-03");
        assertThat(res.points().get(1).cost()).isEqualTo(0.75);
        verify(ce, never()).dailyCostByService(any(), any(), any(), any(), any());
    }

    @Test
    void Cost_Explorer_성공은_합산하고_15분_캐시_refresh는_우회() {
        when(ce.dailyCostByService(any(), any(), any(), any(), any())).thenReturn(List.of(
                new CostExplorerGateway.Group("2026-11-02", "EC2", "1.5"),
                new CostExplorerGateway.Group("2026-11-02", "S3", "0.5"),
                new CostExplorerGateway.Group("2026-11-01", "EC2", null)));
        OpsService s = service("ap-northeast-2", null, "");

        OpsResponses.Cost res = s.getOpsCost(false);

        assertThat(res.configured()).isTrue();
        assertThat(res.available()).isTrue();
        assertThat(res.source()).isEqualTo("cost-explorer");
        assertThat(res.error()).isNull();
        assertThat(res.total()).isEqualTo(2.0);
        assertThat(res.byService()).containsEntry("EC2", 1.5).containsEntry("S3", 0.5);
        assertThat(res.points()).extracting(OpsResponses.CostPoint::date).containsExactly("2026-11-01", "2026-11-02");
        verify(ce).dailyCostByService("ap-northeast-2", "AK", "SK", "2026-11-01", "2026-11-16");

        assertThat(s.getOpsCost(false)).isSameAs(res);
        verify(ce, times(1)).dailyCostByService(any(), any(), any(), any(), any());

        s.getOpsCost(true);
        verify(ce, times(2)).dailyCostByService(any(), any(), any(), any(), any());

        clock.now = NOW.plusSeconds(16 * 60);
        s.getOpsCost(false);
        verify(ce, times(3)).dailyCostByService(any(), any(), any(), any(), any());
    }

    @Test
    void Cost_Explorer_예외는_fallback이며_캐시하지_않는다() {
        when(ce.dailyCostByService(any(), any(), any(), any(), any())).thenThrow(new RuntimeException("no ce"));
        OpsService s = service("ap-northeast-2", null, "");

        OpsResponses.Cost res = s.getOpsCost(false);

        assertThat(res.configured()).isTrue();
        assertThat(res.available()).isFalse();
        assertThat(res.source()).isEqualTo("fallback");
        assertThat(res.error()).isEqualTo("no ce");
        s.getOpsCost(false);
        verify(ce, times(2)).dailyCostByService(any(), any(), any(), any(), any());
    }

    // ------------------------------------------------------------------ sentry

    @Test
    void Sentry_설정이_없으면_비활성() {
        OpsResponses.Sentry res = service("", null, "").getOpsSentry();
        assertThat(res.configured()).isFalse();
        assertThat(res.available()).isFalse();
        assertThat(res.error()).isEqualTo("Sentry가 설정되지 않았습니다.");
        assertThat(res.totalCount()).isZero();
        verify(sentry, never()).fetchUnresolvedIssues(any(), any(), anyList());
    }

    @Test
    void Sentry_성공은_lastSeen_내림차순_count_숫자화_5분_캐시() {
        when(sentry.fetchUnresolvedIssues(eq("tok"), eq("org"), anyList())).thenReturn(List.of(
                new SentryClient.Issue("1", "old", "3", "2026-01-01T00:00:00Z", "2026-11-01T00:00:00Z", "http://a"),
                new SentryClient.Issue("2", "new", "12", "2026-01-01T00:00:00Z", "2026-11-10T00:00:00Z", "http://b")));
        OpsService s = service("", "org", "");

        OpsResponses.Sentry res = s.getOpsSentry();

        assertThat(res.configured()).isTrue();
        assertThat(res.available()).isTrue();
        assertThat(res.totalCount()).isEqualTo(2);
        assertThat(res.issues()).extracting(OpsResponses.SentryIssue::id).containsExactly("2", "1");
        assertThat(res.issues().get(0).count()).isEqualTo(12L);
        verify(sentry).fetchUnresolvedIssues("tok", "org", List.of("proj-a", "proj-b"));

        assertThat(s.getOpsSentry()).isSameAs(res);
        verify(sentry, times(1)).fetchUnresolvedIssues(any(), any(), anyList());
        clock.now = NOW.plusSeconds(6 * 60);
        s.getOpsSentry();
        verify(sentry, times(2)).fetchUnresolvedIssues(any(), any(), anyList());
    }

    @Test
    void Sentry_오류와_타임아웃은_available_false_메시지() {
        when(sentry.fetchUnresolvedIssues(any(), any(), anyList()))
                .thenThrow(new SentryClient.SentryTimeoutException())
                .thenThrow(new SentryClient.SentryException("Sentry API 요청에 실패했습니다. (500)"));
        OpsService s = service("", "org", "");

        OpsResponses.Sentry timeout = s.getOpsSentry();
        assertThat(timeout.configured()).isTrue();
        assertThat(timeout.available()).isFalse();
        assertThat(timeout.error()).isEqualTo("Sentry API 요청 시간이 초과되었습니다.");
        assertThat(s.getOpsSentry().error()).isEqualTo("Sentry API 요청에 실패했습니다. (500)");
    }

    // ------------------------------------------------------------------ api usage

    @Test
    void api_usage는_OpenRouter_키가_없으면_호출하지_않는다() {
        when(repo.apiUsageTotalsByDay(any())).thenReturn(Map.of());
        when(repo.topApiUsers(any(), eq(10))).thenReturn(List.of());

        Map<String, Object> res = service("", null, "  ").getApiUsageOverview();

        assertThat(res.get("openrouter")).isEqualTo(new OpsResponses.OpenRouter(false, null, null));
        verify(repo).apiUsageTotalsByDay(Instant.parse("2026-10-16T10:00:00Z"));
        verify(openRouter, never()).fetchUsage(anyString());
    }

    @Test
    void api_usage_OpenRouter_성공_HTTP오류_예외() {
        when(repo.apiUsageTotalsByDay(any())).thenReturn(Map.of());
        when(repo.topApiUsers(any(), anyInt())).thenReturn(List.of());
        when(openRouter.fetchUsage("k")).thenReturn(1.5)
                .thenThrow(new OpenRouterUsageClient.HttpStatusException(401))
                .thenThrow(new IllegalStateException("x"));
        OpsService s = service("", null, "k");

        assertThat(s.getApiUsageOverview().get("openrouter")).isEqualTo(new OpsResponses.OpenRouter(true, 1.5, null));
        assertThat(s.getApiUsageOverview().get("openrouter")).isEqualTo(new OpsResponses.OpenRouter(true, null, "HTTP 401"));
        assertThat(((OpsResponses.OpenRouter) s.getApiUsageOverview().get("openrouter")).error()).contains("IllegalStateException");
    }
}
