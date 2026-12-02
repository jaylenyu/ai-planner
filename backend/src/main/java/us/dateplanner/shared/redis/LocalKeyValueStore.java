package us.dateplanner.shared.redis;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.github.benmanes.caffeine.cache.Expiry;
import com.github.benmanes.caffeine.cache.Scheduler;
import java.time.Duration;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.LongSupplier;
import java.util.regex.Pattern;

/**
 * Bounded in-memory stand-in for the Redis commands RedisService uses (single instance only; contents are lost
 * on restart). Every entry has a deadline (no-TTL writes get {@link #MAX_TTL}), the entry count is capped by
 * Caffeine's size eviction and expired entries are dropped by Caffeine's own scheduled cleanup, so memory stays
 * bounded without a custom sweeper. Maintenance runs on the calling/scheduler thread (no extra pool).
 */
final class LocalKeyValueStore {

    /** Cap for writes that carry no TTL, so nothing lives forever. */
    static final Duration MAX_TTL = Duration.ofHours(24);

    private record Entry(String value, long expiresAtNanos) {}

    private final Cache<String, Entry> cache;
    private final LongSupplier nanos;

    LocalKeyValueStore(int maxKeys, LongSupplier nanos) {
        this.nanos = nanos;
        this.cache = Caffeine.newBuilder()
                .maximumSize(Math.max(1, maxKeys))
                .ticker(nanos::getAsLong)
                .executor(Runnable::run)
                .scheduler(Scheduler.systemScheduler())
                .expireAfter(new Expiry<String, Entry>() {
                    @Override
                    public long expireAfterCreate(String key, Entry e, long now) {
                        return Math.max(0, e.expiresAtNanos() - now);
                    }

                    @Override
                    public long expireAfterUpdate(String key, Entry e, long now, long current) {
                        return Math.max(0, e.expiresAtNanos() - now);
                    }

                    @Override
                    public long expireAfterRead(String key, Entry e, long now, long current) {
                        return current;
                    }
                })
                .build();
    }

    LocalKeyValueStore(int maxKeys) {
        this(maxKeys, System::nanoTime);
    }

    private long deadline(Duration ttl) {
        Duration d = ttl == null || ttl.compareTo(MAX_TTL) > 0 ? MAX_TTL : ttl;
        return nanos.getAsLong() + Math.max(0, d.toNanos());
    }

    private boolean live(Entry e) {
        return e != null && e.expiresAtNanos() - nanos.getAsLong() > 0;
    }

    String get(String key) {
        Entry e = cache.getIfPresent(key);
        return live(e) ? e.value() : null;
    }

    void set(String key, String value, Duration ttl) {
        cache.put(key, new Entry(value, deadline(ttl)));
    }

    /** True when the key was created by this call. */
    boolean setIfAbsent(String key, String value, Duration ttl) {
        AtomicBoolean created = new AtomicBoolean();
        cache.asMap().compute(key, (k, old) -> {
            if (live(old)) return old;
            created.set(true);
            return new Entry(value, deadline(ttl));
        });
        return created.get();
    }

    /** Atomic INCR; the TTL is applied only when the counter is created (like INCR + EXPIRE on 1). */
    long incr(String key, Duration ttlOnCreate) {
        long[] result = new long[1];
        cache.asMap().compute(key, (k, old) -> {
            if (!live(old)) {
                result[0] = 1;
                return new Entry("1", deadline(ttlOnCreate));
            }
            long v;
            try {
                v = Long.parseLong(old.value()) + 1;
            } catch (NumberFormatException e) {
                v = 1;
            }
            result[0] = v;
            return new Entry(Long.toString(v), old.expiresAtNanos());
        });
        return result[0];
    }

    boolean expire(String key, Duration ttl) {
        boolean[] found = new boolean[1];
        cache.asMap().computeIfPresent(key, (k, old) -> {
            if (!live(old)) return null;
            found[0] = true;
            return new Entry(old.value(), deadline(ttl));
        });
        return found[0];
    }

    boolean delete(String key) {
        Entry old = cache.asMap().remove(key);
        return live(old);
    }

    /** Remaining seconds (rounded up), -2 when absent. */
    long ttl(String key) {
        Entry e = cache.getIfPresent(key);
        if (!live(e)) return -2;
        long remaining = e.expiresAtNanos() - nanos.getAsLong();
        return (remaining + 999_999_999L) / 1_000_000_000L;
    }

    /** Glob match with {@code *} only (all RedisService callers use prefix patterns). */
    Set<String> keys(String pattern) {
        Pattern p = Pattern.compile(globToRegex(pattern));
        Set<String> out = new HashSet<>();
        for (Map.Entry<String, Entry> e : cache.asMap().entrySet()) {
            if (live(e.getValue()) && p.matcher(e.getKey()).matches()) out.add(e.getKey());
        }
        return out;
    }

    /** Forces pending eviction/expiry work now (tests; production relies on Caffeine's scheduler). */
    void cleanUp() {
        cache.cleanUp();
    }

    long size() {
        return cache.estimatedSize();
    }

    private static String globToRegex(String glob) {
        StringBuilder sb = new StringBuilder();
        for (String part : glob.split("\\*", -1)) {
            if (sb.length() > 0) sb.append(".*");
            sb.append(Pattern.quote(part));
        }
        return sb.toString();
    }
}
