package us.dateplanner.security;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.github.benmanes.caffeine.cache.Expiry;
import com.github.benmanes.caffeine.cache.Scheduler;
import java.util.function.LongSupplier;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import us.dateplanner.config.SecurityProperties;

/**
 * In-memory fixed-window counters. At most {@code app.security.rate-limit.max-keys} windows exist at any time and
 * each one disappears when its window ends, so memory is bounded (single instance only, reset on restart).
 */
@Component
public class RateLimiter {

    /** @param retryAfterSeconds seconds until the window ends (only meaningful when denied) */
    public record Decision(boolean allowed, long retryAfterSeconds) {
        static final Decision OK = new Decision(true, 0);
    }

    private record Window(long endNanos, int count) {}

    private final Cache<String, Window> windows;
    private final LongSupplier nanos;

    @Autowired
    public RateLimiter(SecurityProperties props) {
        this(props.rateLimit().maxKeys(), System::nanoTime);
    }

    RateLimiter(int maxKeys, LongSupplier nanos) {
        this.nanos = nanos;
        this.windows = Caffeine.newBuilder()
                .maximumSize(Math.max(1, maxKeys))
                .ticker(nanos::getAsLong)
                .executor(Runnable::run)
                .scheduler(Scheduler.systemScheduler())
                .expireAfter(new Expiry<String, Window>() {
                    @Override
                    public long expireAfterCreate(String key, Window w, long now) {
                        return Math.max(0, w.endNanos() - now);
                    }

                    @Override
                    public long expireAfterUpdate(String key, Window w, long now, long current) {
                        return Math.max(0, w.endNanos() - now);
                    }

                    @Override
                    public long expireAfterRead(String key, Window w, long now, long current) {
                        return current;
                    }
                })
                .build();
    }

    /** Counts one hit for {@code key}; denied when more than {@code limit} hits fall into the current window. */
    public Decision tryAcquire(String key, int limit, int windowSeconds) {
        long now = nanos.getAsLong();
        Decision[] result = new Decision[1];
        windows.asMap().compute(key, (k, w) -> {
            if (w == null || w.endNanos() - now <= 0) {
                result[0] = Decision.OK;
                return new Window(now + windowSeconds * 1_000_000_000L, 1);
            }
            if (w.count() >= limit) {
                result[0] = new Decision(false, Math.max(1, (w.endNanos() - now + 999_999_999L) / 1_000_000_000L));
                return w;
            }
            result[0] = Decision.OK;
            return new Window(w.endNanos(), w.count() + 1);
        });
        return result[0];
    }

    void cleanUp() {
        windows.cleanUp();
    }

    long size() {
        return windows.estimatedSize();
    }
}
