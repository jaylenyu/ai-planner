package us.dateplanner.apibudget;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.DataAccessResourceFailureException;
import us.dateplanner.apibudget.ApiBudgetService.DailyLimitCheck;
import us.dateplanner.config.AppProperties;
import us.dateplanner.entity.ApiUsage;
import us.dateplanner.health.ApiBudgetStatusProvider;
import us.dateplanner.repository.ApiUsageRepository;

class ApiBudgetServiceTest {

    static final Instant NOW = Instant.parse("2026-04-16T13:30:00Z");
    static final Instant START_OF_DAY = Instant.parse("2026-04-16T00:00:00Z");

    ApiUsageRepository repo = mock(ApiUsageRepository.class);
    ApiBudgetService service;

    @BeforeEach
    void setUp() {
        service = new ApiBudgetService(repo, props(3, 1.5), Clock.fixed(NOW, ZoneOffset.UTC));
    }

    static AppProperties props(int dailyLimit, double monthlyBudget) {
        return new AppProperties(null, null, null, null, 30, null, null, null, null, null,
                null, dailyLimit, monthlyBudget, true, null, null, null, null, null, null);
    }

    @Test
    void 익명_첫_요청은_IP별_DB_카운트로_캐시를_시딩하고_resetTime은_다음_자정() {
        when(repo.countByIpAddressAndEndpointAndTimestampGreaterThanEqual("1.1.1.1", "daily-limit", START_OF_DAY))
                .thenReturn(2L);

        DailyLimitCheck check = service.checkDailyLimit("anonymous", "1.1.1.1");

        assertThat(check.allowed()).isTrue();
        assertThat(check.used()).isEqualTo(2);
        assertThat(check.limit()).isEqualTo(3);
        assertThat(check.resetTime()).isEqualTo(Instant.parse("2026-04-17T00:00:00Z"));
        verify(repo, never()).countByUserOrIp(anyString(), anyString(), anyString(), any());
        verify(repo, never()).countByEndpointAndTimestampGreaterThanEqual(anyString(), any());
    }

    @Test
    void 캐시에_값이_있으면_DB를_다시_조회하지_않고_한도에서_거부한다() {
        service.incrementDailyCount("anonymous", "1.1.1.1");
        service.incrementDailyCount("anonymous", "1.1.1.1");
        service.incrementDailyCount("anonymous", "1.1.1.1");

        DailyLimitCheck check = service.checkDailyLimit("anonymous", "1.1.1.1");

        assertThat(check.allowed()).isFalse();
        assertThat(check.used()).isEqualTo(3);
        verify(repo, never()).countByIpAddressAndEndpointAndTimestampGreaterThanEqual(anyString(), anyString(), any());
    }

    @Test
    void 로그인_사용자_키는_userId_익명은_IP() {
        when(repo.countByUserOrIp("u1", "1.1.1.1", "daily-limit", START_OF_DAY)).thenReturn(1L);

        assertThat(service.checkDailyLimit("u1", "1.1.1.1").used()).isEqualTo(1);

        service.incrementDailyCount("u1", "9.9.9.9");
        assertThat(service.checkDailyLimit("u1", "2.2.2.2").used()).isEqualTo(2);
    }

    @Test
    void DB_오류는_fail_open() {
        when(repo.countByIpAddressAndEndpointAndTimestampGreaterThanEqual(anyString(), anyString(), any()))
                .thenThrow(new DataAccessResourceFailureException("down"));

        DailyLimitCheck check = service.checkDailyLimit("anonymous", "1.1.1.1");

        assertThat(check.allowed()).isTrue();
        assertThat(check.used()).isZero();
    }

    @Test
    void recordDailyRequest는_캐시를_올리고_daily_limit_행을_저장하며_저장_실패는_삼킨다() {
        service.recordDailyRequest("anonymous", "1.1.1.1", "UA");

        ArgumentCaptor<ApiUsage> saved = ArgumentCaptor.forClass(ApiUsage.class);
        verify(repo).save(saved.capture());
        assertThat(saved.getValue().getEndpoint()).isEqualTo("daily-limit");
        assertThat(saved.getValue().getUserId()).isEqualTo("anonymous");
        assertThat(saved.getValue().getIpAddress()).isEqualTo("1.1.1.1");
        assertThat(saved.getValue().getUserAgent()).isEqualTo("UA");
        assertThat(saved.getValue().getCost()).isZero();
        assertThat(service.checkDailyLimit("anonymous", "1.1.1.1").used()).isEqualTo(1);

        when(repo.save(any())).thenThrow(new DataAccessResourceFailureException("down"));
        service.recordDailyRequest("anonymous", "1.1.1.1", "UA");
        assertThat(service.checkDailyLimit("anonymous", "1.1.1.1").used()).isEqualTo(2);
    }

    @Test
    void trackRequest는_월_사용액을_누적하고_ai_pipeline_행을_저장한다() {
        service.trackRequest("u1", "1.1.1.1", "UA", 0.0123);
        service.trackRequest("u1", "1.1.1.1", "UA", 0.0001);

        ApiBudgetStatusProvider.Status s = service.checkMonthlyBudget();
        assertThat(s.used()).isEqualTo(0.0124);
        assertThat(s.remaining()).isEqualTo(1.4876);
        assertThat(s.budget()).isEqualTo(1.5);
        assertThat(s.withinBudget()).isTrue();

        ArgumentCaptor<ApiUsage> saved = ArgumentCaptor.forClass(ApiUsage.class);
        verify(repo, times(2)).save(saved.capture());
        assertThat(saved.getAllValues()).allSatisfy(u -> assertThat(u.getEndpoint()).isEqualTo("ai-pipeline"));
    }

    @Test
    void 예산을_넘기면_withinBudget_false_remaining은_0() {
        service.trackRequest("u1", "ip", "UA", 1.6);

        ApiBudgetStatusProvider.Status s = service.checkMonthlyBudget();
        assertThat(s.withinBudget()).isFalse();
        assertThat(s.remaining()).isZero();
    }

    @Test
    void 시작_시_이번_달_누적비용을_로드하고_3개월_지난_행을_정리한다() {
        when(repo.sumCostSince(Instant.parse("2026-04-01T00:00:00Z"))).thenReturn(0.75);

        service.onStartup();

        assertThat(service.checkMonthlyBudget().used()).isEqualTo(0.75);
        verify(repo).deleteOlderThan(Instant.parse("2026-01-16T13:30:00Z"));
    }

    @Test
    void 월_사용액_로드가_실패하면_0으로_시작한다() {
        when(repo.sumCostSince(any())).thenThrow(new DataAccessResourceFailureException("down"));

        service.onStartup();

        assertThat(service.checkMonthlyBudget().used()).isZero();
    }

    @Test
    void 자정_리셋은_일일_카운터만_비운다() {
        service.trackRequest("u1", "ip", "UA", 0.5);
        service.incrementDailyCount("anonymous", "1.1.1.1");

        service.resetDailyCache();

        when(repo.countByIpAddressAndEndpointAndTimestampGreaterThanEqual(anyString(), anyString(), any())).thenReturn(0L);
        assertThat(service.checkDailyLimit("anonymous", "1.1.1.1").used()).isZero();
        assertThat(service.checkMonthlyBudget().used()).isEqualTo(0.5);
    }

    @Test
    void 달이_바뀌면_월_사용액을_0으로_되돌린다() {
        java.util.concurrent.atomic.AtomicReference<Instant> now =
                new java.util.concurrent.atomic.AtomicReference<>(Instant.parse("2026-03-31T23:59:00Z"));
        Clock movable = new Clock() {
            public java.time.ZoneId getZone() { return ZoneOffset.UTC; }
            public Clock withZone(java.time.ZoneId zone) { return this; }
            public Instant instant() { return now.get(); }
        };
        ApiBudgetService svc = new ApiBudgetService(repo, props(3, 1.5), movable);
        svc.trackRequest("u1", "ip", "UA", 0.5);

        svc.checkMonthRollover();
        assertThat(svc.checkMonthlyBudget().used()).isEqualTo(0.5);

        now.set(Instant.parse("2026-04-01T00:00:00Z"));
        svc.checkMonthRollover();
        assertThat(svc.checkMonthlyBudget().used()).isZero();
    }

    @Test
    void getUsageStats는_userId가_없으면_전체_있으면_해당_사용자() {
        when(repo.countByEndpointAndTimestampGreaterThanEqual("daily-limit", START_OF_DAY)).thenReturn(4L);
        when(repo.countByEndpoint("daily-limit")).thenReturn(40L);
        when(repo.countByUserIdAndEndpointAndTimestampGreaterThanEqual("u1", "daily-limit", START_OF_DAY))
                .thenReturn(1L);
        when(repo.countByUserIdAndEndpoint("u1", "daily-limit")).thenReturn(7L);
        service.trackRequest("u1", "ip", "UA", 0.25);

        ApiBudgetService.UsageStats all = service.getUsageStats(null);
        assertThat(all.daily().used()).isEqualTo(4);
        assertThat(all.daily().limit()).isEqualTo(3);
        assertThat(all.totalRequests()).isEqualTo(40);
        assertThat(all.monthly().used()).isEqualTo(0.25);
        assertThat(all.monthly().budget()).isEqualTo(1.5);
        assertThat(all.monthly().remaining()).isEqualTo(1.25);

        ApiBudgetService.UsageStats mine = service.getUsageStats("u1");
        assertThat(mine.daily().used()).isEqualTo(1);
        assertThat(mine.totalRequests()).isEqualTo(7);
    }
}
