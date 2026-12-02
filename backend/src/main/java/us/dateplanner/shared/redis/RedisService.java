package us.dateplanner.shared.redis;

import java.time.Duration;
import java.util.Optional;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import us.dateplanner.config.AppProperties;

/**
 * Port of the NestJS RedisService. REDIS_HOST unset => disabled (every call is a safe no-op).
 * The first use attempts a connection; if that fails Redis is disabled for the rest of the process
 * (same as the NestJS getClient() behaviour). Command errors are logged and answered neutrally.
 */
@Service
public class RedisService {

    private static final Logger log = LoggerFactory.getLogger(RedisService.class);

    private static final com.fasterxml.jackson.databind.ObjectMapper JSON =
            new com.fasterxml.jackson.databind.ObjectMapper().findAndRegisterModules();

    private final boolean configured;
    private final StringRedisTemplate template;
    private volatile boolean connected = false;
    private volatile boolean disabled = false;

    @Autowired
    public RedisService(AppProperties props, StringRedisTemplate template) {
        this(props.redis() != null && props.redis().enabled(), template);
    }

    RedisService(boolean configured, StringRedisTemplate template) {
        this.configured = configured;
        this.template = template;
        if (!configured) {
            log.warn("REDIS_HOST 미설정 — RedisService 비활성화");
        }
    }

    /** True when Redis is configured and reachable (connects lazily on first call). */
    public boolean isEnabled() {
        if (!configured || disabled) {
            return false;
        }
        if (connected) {
            return true;
        }
        synchronized (this) {
            if (connected) {
                return true;
            }
            try {
                template.execute((RedisCallback<String>) c -> c.ping());
                connected = true;
                return true;
            } catch (RuntimeException e) {
                log.error("Redis 연결 실패, 비활성화: {}", e.getMessage());
                disabled = true;
                return false;
            }
        }
    }

    public Optional<String> get(String key) {
        if (!isEnabled()) return Optional.empty();
        try {
            return Optional.ofNullable(template.opsForValue().get(key));
        } catch (DataAccessException e) {
            return failed("get", e, Optional.empty());
        }
    }

    public void set(String key, String value) {
        if (!isEnabled()) return;
        try {
            template.opsForValue().set(key, value);
        } catch (DataAccessException e) {
            failed("set", e, null);
        }
    }

    public void set(String key, String value, Duration ttl) {
        if (!isEnabled()) return;
        try {
            template.opsForValue().set(key, value, ttl);
        } catch (DataAccessException e) {
            failed("set", e, null);
        }
    }

    /** SET key value NX EX ttl. False when the key already exists (or Redis is unavailable). */
    public boolean setIfAbsent(String key, String value, Duration ttl) {
        if (!isEnabled()) return false;
        try {
            return Boolean.TRUE.equals(template.opsForValue().setIfAbsent(key, value, ttl));
        } catch (DataAccessException e) {
            return failed("setIfAbsent", e, false);
        }
    }

    /** INCR; 0 when Redis is unavailable (same as NestJS). */
    public long incr(String key) {
        if (!isEnabled()) return 0;
        try {
            Long v = template.opsForValue().increment(key);
            return v == null ? 0 : v;
        } catch (DataAccessException e) {
            return failed("incr", e, 0L);
        }
    }

    /** INCR and, when the counter was just created (value 1), EXPIRE it (NestJS incr(key, ttlSeconds)). */
    public long incr(String key, Duration ttl) {
        long v = incr(key);
        if (v == 1) {
            expire(key, ttl);
        }
        return v;
    }

    /** NestJS incr(key, ttlSeconds): INCR, EXPIRE only when the result is 1. 0 when disabled. */
    public long incr(String key, long ttlSeconds) {
        return incr(key, Duration.ofSeconds(ttlSeconds));
    }

    /** INCR then EXPIRE on every call (sliding TTL, used by alias-learning). 0 when disabled. */
    public long incrAndExpire(String key, Duration ttl) {
        long v = incr(key);
        if (isEnabled() && v > 0) {
            expire(key, ttl);
        }
        return v;
    }

    /** JSON read; parse failures are logged and answered with empty. */
    public <T> Optional<T> getJson(String key, Class<T> type) {
        Optional<String> raw = get(key);
        if (raw.isEmpty() || raw.get().isEmpty()) return Optional.empty();
        try {
            return Optional.ofNullable(JSON.readValue(raw.get(), type));
        } catch (Exception e) {
            log.warn("Redis JSON 파싱 실패 ({}): {}", key, e.getMessage());
            return Optional.empty();
        }
    }

    public void setJson(String key, Object value, Duration ttl) {
        try {
            String s = JSON.writeValueAsString(value);
            if (ttl == null) set(key, s);
            else set(key, s, ttl);
        } catch (Exception e) {
            log.warn("Redis JSON 직렬화 실패 ({}): {}", key, e.getMessage());
        }
    }

    public boolean expire(String key, Duration ttl) {
        if (!isEnabled()) return false;
        try {
            return Boolean.TRUE.equals(template.expire(key, ttl));
        } catch (DataAccessException e) {
            return failed("expire", e, false);
        }
    }

    public boolean delete(String key) {
        if (!isEnabled()) return false;
        try {
            return Boolean.TRUE.equals(template.delete(key));
        } catch (DataAccessException e) {
            return failed("delete", e, false);
        }
    }

    /** Remaining TTL in seconds; -2 when Redis is unavailable or the key does not exist, -1 when no expiry. */
    public long ttl(String key) {
        if (!isEnabled()) return -2;
        try {
            Long v = template.getExpire(key);
            return v == null ? -2 : v;
        } catch (DataAccessException e) {
            return failed("ttl", e, -2L);
        }
    }

    /** KEYS pattern (kept as in NestJS; alias-learning relies on it). */
    public Set<String> keys(String pattern) {
        if (!isEnabled()) return Set.of();
        try {
            Set<String> found = template.keys(pattern);
            return found == null ? Set.of() : found;
        } catch (DataAccessException e) {
            return failed("keys", e, Set.of());
        }
    }

    private static <T> T failed(String op, DataAccessException e, T fallback) {
        log.error("Redis 오류 ({}): {}", op, e.getMessage());
        return fallback;
    }
}
