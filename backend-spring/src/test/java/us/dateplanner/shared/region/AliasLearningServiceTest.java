package us.dateplanner.shared.region;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import us.dateplanner.shared.redis.RedisService;

class AliasLearningServiceTest {
    private RedisService redis;
    private RegionService region;
    private AliasLearningService service;

    @BeforeEach
    void setUp() {
        redis = mock(RedisService.class);
        region = mock(RegionService.class);
        when(redis.isEnabled()).thenReturn(true);
        service = new AliasLearningService(redis, region);
    }

    @Test
    void 임계치_미만이면_승격하지_않는다() {
        when(redis.incrAndExpire("alias-log:용리단길", Duration.ofDays(30))).thenReturn(4L);
        service.logUnrecognized(List.of("용리단길"), "이태원");
        verify(redis, never()).set(anyString(), anyString());
        verify(region, never()).addDynamicAlias(anyString(), anyString());
    }

    @Test
    void 임계치_도달시_승격하고_메모리에_반영한다() {
        when(redis.incrAndExpire("alias-log:용리단길", Duration.ofDays(30))).thenReturn(5L);
        when(redis.get("alias:용리단길")).thenReturn(Optional.empty());
        service.logUnrecognized(List.of("용리단길"), "이태원");
        verify(redis).set("alias:용리단길", "이태원");
        verify(region).addDynamicAlias("용리단길", "이태원");
    }

    @Test
    void 이미_승격된_alias는_덮어쓰지_않는다() {
        when(redis.incrAndExpire(anyString(), any())).thenReturn(9L);
        when(redis.get("alias:용리단길")).thenReturn(Optional.of("홍대"));
        service.logUnrecognized(List.of("용리단길"), "이태원");
        verify(redis, never()).set(anyString(), anyString());
    }

    @Test
    void 한_글자_토큰과_Redis_비활성은_무시한다() {
        service.logUnrecognized(List.of("가"), "서울");
        verify(redis, never()).incrAndExpire(anyString(), any());
        when(redis.isEnabled()).thenReturn(false);
        service.logUnrecognized(List.of("용리단길"), "서울");
        verify(redis, never()).incrAndExpire(anyString(), any());
    }

    @Test
    void 시작시_alias_키를_복원한다() {
        when(redis.keys("alias:*")).thenReturn(Set.of("alias:용리단길"));
        when(redis.get("alias:용리단길")).thenReturn(Optional.of("이태원"));
        service.loadPersistedAliases();
        verify(region).addDynamicAlias("용리단길", "이태원");
    }

    @Test
    void 복원_중_예외는_삼킨다() {
        when(redis.keys(anyString())).thenThrow(new RuntimeException("down"));
        service.loadPersistedAliases();
    }
}
