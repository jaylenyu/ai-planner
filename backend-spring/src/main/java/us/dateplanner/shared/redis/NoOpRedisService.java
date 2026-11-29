package us.dateplanner.shared.redis;

import java.time.Duration;
import java.util.Optional;
import java.util.Set;
import org.springframework.stereotype.Component;

/** PLACEHOLDER: REDIS_HOST 미설정과 동일하게 동작하는 no-op. 병합 시 삭제 (RedisService 참조). */
@Component
public class NoOpRedisService implements RedisService {
    @Override
    public boolean isEnabled() {
        return false;
    }

    @Override
    public Optional<String> get(String key) {
        return Optional.empty();
    }

    @Override
    public void set(String key, String value) {}

    @Override
    public void set(String key, String value, Duration ttl) {}

    @Override
    public boolean setIfAbsent(String key, String value, Duration ttl) {
        return false;
    }

    @Override
    public long incr(String key) {
        return 0;
    }

    @Override
    public boolean expire(String key, Duration ttl) {
        return false;
    }

    @Override
    public boolean delete(String key) {
        return false;
    }

    @Override
    public Set<String> keys(String pattern) {
        return Set.of();
    }

    @Override
    public long ttl(String key) {
        return -2;
    }

    @Override
    public long incr(String key, long ttlSeconds) {
        return 0;
    }

    @Override
    public long incrAndExpire(String key, Duration ttl) {
        return 0;
    }

    @Override
    public <T> Optional<T> getJson(String key, Class<T> type) {
        return Optional.empty();
    }

    @Override
    public void setJson(String key, Object value, Duration ttl) {}
}
