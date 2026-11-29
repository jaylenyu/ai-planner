package us.dateplanner.shared.redis;

import java.time.Duration;
import java.util.Optional;
import java.util.Set;

/**
 * PLACEHOLDER (spring-ai-io 워크트리 전용): 다른 에이전트가 같은 경로에 실제 구현을 제공한다.
 * 병합 시 이 파일은 상대 구현으로 교체하고 {@link NoOpRedisService} 는 삭제할 것.
 * 공개 API 는 합의된 시그니처로 고정.
 */
public interface RedisService {
    boolean isEnabled();

    Optional<String> get(String key);

    void set(String key, String value);

    void set(String key, String value, Duration ttl);

    boolean setIfAbsent(String key, String value, Duration ttl);

    long incr(String key);

    boolean expire(String key, Duration ttl);

    boolean delete(String key);

    Set<String> keys(String pattern);

    long ttl(String key);

    /** INCR 후 결과가 1일 때만 EXPIRE */
    long incr(String key, long ttlSeconds);

    /** INCR 후 매번 EXPIRE (슬라이딩) */
    long incrAndExpire(String key, Duration ttl);

    <T> Optional<T> getJson(String key, Class<T> type);

    void setJson(String key, Object value, Duration ttl);
}
