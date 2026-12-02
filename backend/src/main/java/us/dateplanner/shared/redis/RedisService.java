package us.dateplanner.shared.redis;

import java.time.Duration;
import java.util.Optional;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import us.dateplanner.config.AppProperties;

/**
 * Port of the NestJS RedisService with a bounded in-memory fallback.
 *
 * <p>When REDIS_HOST is unset (production today), when the first connection attempt fails, or when a single
 * command fails, the call is served by {@link LocalKeyValueStore} (capped key count, per-key TTL, scheduled
 * expiry; single instance only, reset on restart). Login lockout, e-mail code cool-downs and attempt counters
 * therefore keep working instead of silently turning into no-ops (the old fail-open behaviour).
 *
 * <p>{@link #isEnabled()} still means "a real Redis is reachable"; callers that only want a cache (places,
 * alias learning) keep gating on it so they do not fill the in-memory store.
 */
@Service
public class RedisService {

    private static final Logger log = LoggerFactory.getLogger(RedisService.class);

    private static final com.fasterxml.jackson.databind.ObjectMapper JSON =
            new com.fasterxml.jackson.databind.ObjectMapper().findAndRegisterModules();

    static final int DEFAULT_MAX_LOCAL_KEYS = 20_000;

    private final boolean configured;
    private final StringRedisTemplate template;
    private final LocalKeyValueStore local;
    private volatile boolean connected = false;
    private volatile boolean disabled = false;

    @Autowired
    public RedisService(
            AppProperties props,
            StringRedisTemplate template,
            @Value("${app.security.local-store.max-keys:" + DEFAULT_MAX_LOCAL_KEYS + "}") int maxLocalKeys) {
        this(props.redis() != null && props.redis().enabled(), template, new LocalKeyValueStore(maxLocalKeys));
    }

    /** Memory-only instance (tests, tools): no Redis, bounded store, optional clock for TTL tests. */
    public static RedisService inMemory(int maxKeys) {
        return new RedisService(false, null, new LocalKeyValueStore(maxKeys));
    }

    public static RedisService inMemory(int maxKeys, java.util.function.LongSupplier nanoClock) {
        return new RedisService(false, null, new LocalKeyValueStore(maxKeys, nanoClock));
    }

    RedisService(boolean configured, StringRedisTemplate template) {
        this(configured, template, new LocalKeyValueStore(DEFAULT_MAX_LOCAL_KEYS));
    }

    RedisService(boolean configured, StringRedisTemplate template, LocalKeyValueStore local) {
        this.configured = configured;
        this.template = template;
        this.local = local;
        if (!configured) {
            log.warn("REDIS_HOST 미설정 — 상한 있는 인메모리 저장소 사용 (단일 인스턴스, 재시작 시 초기화)");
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
                log.error("Redis 연결 실패, 인메모리 저장소로 대체: {}", e.getMessage());
                disabled = true;
                return false;
            }
        }
    }

    public Optional<String> get(String key) {
        if (!isEnabled()) return Optional.ofNullable(local.get(key));
        try {
            return Optional.ofNullable(template.opsForValue().get(key));
        } catch (DataAccessException e) {
            failed("get", e);
            return Optional.ofNullable(local.get(key));
        }
    }

    public void set(String key, String value) {
        set(key, value, null);
    }

    /** A null TTL means "no expiry" in Redis; the in-memory fallback caps it at 24h. */
    public void set(String key, String value, Duration ttl) {
        if (!isEnabled()) {
            local.set(key, value, ttl);
            return;
        }
        try {
            if (ttl == null) template.opsForValue().set(key, value);
            else template.opsForValue().set(key, value, ttl);
        } catch (DataAccessException e) {
            failed("set", e);
            local.set(key, value, ttl);
        }
    }

    /** SET key value NX EX ttl. False when the key already exists. */
    public boolean setIfAbsent(String key, String value, Duration ttl) {
        if (!isEnabled()) return local.setIfAbsent(key, value, ttl);
        try {
            return Boolean.TRUE.equals(template.opsForValue().setIfAbsent(key, value, ttl));
        } catch (DataAccessException e) {
            failed("setIfAbsent", e);
            return local.setIfAbsent(key, value, ttl);
        }
    }

    /** INCR; a counter created here (no TTL given) lives at most 24h in the in-memory fallback. */
    public long incr(String key) {
        return incr(key, LocalKeyValueStore.MAX_TTL, false);
    }

    /** INCR and, when the counter was just created (value 1), EXPIRE it (NestJS incr(key, ttlSeconds)). */
    public long incr(String key, Duration ttl) {
        return incr(key, ttl, true);
    }

    /** NestJS incr(key, ttlSeconds): INCR, EXPIRE only when the result is 1. */
    public long incr(String key, long ttlSeconds) {
        return incr(key, Duration.ofSeconds(ttlSeconds));
    }

    private long incr(String key, Duration ttl, boolean expireOnCreate) {
        if (!isEnabled()) return local.incr(key, ttl);
        try {
            Long v = template.opsForValue().increment(key);
            long n = v == null ? 0 : v;
            if (n == 1 && expireOnCreate) {
                template.expire(key, ttl);
            }
            return n;
        } catch (DataAccessException e) {
            failed("incr", e);
            return local.incr(key, ttl);
        }
    }

    /** INCR then EXPIRE on every call (sliding TTL, used by alias-learning). */
    public long incrAndExpire(String key, Duration ttl) {
        long v = incr(key, ttl, false);
        if (v > 0) {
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
            set(key, s, ttl);
        } catch (Exception e) {
            log.warn("Redis JSON 직렬화 실패 ({}): {}", key, e.getMessage());
        }
    }

    public boolean expire(String key, Duration ttl) {
        if (!isEnabled()) return local.expire(key, ttl);
        try {
            return Boolean.TRUE.equals(template.expire(key, ttl));
        } catch (DataAccessException e) {
            failed("expire", e);
            return local.expire(key, ttl);
        }
    }

    public boolean delete(String key) {
        if (!isEnabled()) return local.delete(key);
        try {
            return Boolean.TRUE.equals(template.delete(key));
        } catch (DataAccessException e) {
            failed("delete", e);
            return local.delete(key);
        }
    }

    /** Remaining TTL in seconds; -2 when the key does not exist, -1 when no expiry (Redis only). */
    public long ttl(String key) {
        if (!isEnabled()) return local.ttl(key);
        try {
            Long v = template.getExpire(key);
            return v == null ? -2 : v;
        } catch (DataAccessException e) {
            failed("ttl", e);
            return local.ttl(key);
        }
    }

    /** KEYS pattern (kept as in NestJS; alias-learning relies on it). */
    public Set<String> keys(String pattern) {
        if (!isEnabled()) return local.keys(pattern);
        try {
            Set<String> found = template.keys(pattern);
            return found == null ? Set.of() : found;
        } catch (DataAccessException e) {
            failed("keys", e);
            return local.keys(pattern);
        }
    }

    private static void failed(String op, DataAccessException e) {
        log.error("Redis 오류 ({}), 인메모리로 처리: {}", op, e.getMessage());
    }
}
