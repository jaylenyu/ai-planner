package us.dateplanner.security;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import us.dateplanner.config.SecurityProperties;

class RateLimiterTest {

    @Test
    void allowsUpToTheLimitThenDeniesWithTheRemainingWindowAsRetryAfter() {
        long[] now = {0};
        RateLimiter rl = new RateLimiter(100, () -> now[0]);
        for (int i = 0; i < 3; i++) assertThat(rl.tryAcquire("k", 3, 60).allowed()).isTrue();

        now[0] += Duration.ofSeconds(20).toNanos();
        RateLimiter.Decision denied = rl.tryAcquire("k", 3, 60);
        assertThat(denied.allowed()).isFalse();
        assertThat(denied.retryAfterSeconds()).isEqualTo(40);

        // other keys are independent
        assertThat(rl.tryAcquire("other", 3, 60).allowed()).isTrue();
    }

    @Test
    void windowResetsAfterItEnds() {
        long[] now = {0};
        RateLimiter rl = new RateLimiter(100, () -> now[0]);
        for (int i = 0; i < 3; i++) rl.tryAcquire("k", 3, 60);
        assertThat(rl.tryAcquire("k", 3, 60).allowed()).isFalse();

        now[0] += Duration.ofSeconds(60).toNanos() + 1;
        assertThat(rl.tryAcquire("k", 3, 60).allowed()).isTrue();
    }

    @Test
    void deniedRequestsDoNotExtendTheWindow() {
        long[] now = {0};
        RateLimiter rl = new RateLimiter(100, () -> now[0]);
        rl.tryAcquire("k", 1, 60);
        for (int i = 0; i < 100; i++) {
            now[0] += Duration.ofMillis(100).toNanos();
            assertThat(rl.tryAcquire("k", 1, 60).allowed()).isFalse();
        }
        now[0] += Duration.ofSeconds(50).toNanos(); // 60 s after the first hit
        assertThat(rl.tryAcquire("k", 1, 60).allowed()).isTrue();
    }

    @Test
    void neverHoldsMoreWindowsThanMaxKeys() {
        RateLimiter rl = new RateLimiter(1_000, System::nanoTime);
        for (int i = 0; i < 100_000; i++) {
            rl.tryAcquire("ip-" + i, 5, 3600);
        }
        rl.cleanUp();
        assertThat(rl.size()).isLessThanOrEqualTo(1_000);
    }

    @Test
    void expiredWindowsAreDroppedSoMemoryReturnsToZero() {
        long[] now = {0};
        RateLimiter rl = new RateLimiter(10_000, () -> now[0]);
        for (int i = 0; i < 5_000; i++) rl.tryAcquire("ip-" + i, 5, 60);
        now[0] += Duration.ofSeconds(61).toNanos();
        rl.cleanUp();
        assertThat(rl.size()).isZero();
    }

    @Test
    void concurrentCallersNeverExceedTheLimit() throws Exception {
        RateLimiter rl = new RateLimiter(100, System::nanoTime);
        int threads = 64;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch go = new CountDownLatch(1);
        AtomicInteger allowed = new AtomicInteger();
        List<Future<?>> fs = new ArrayList<>();
        for (int i = 0; i < threads; i++) {
            fs.add(pool.submit(() -> {
                go.await();
                if (rl.tryAcquire("k", 10, 60).allowed()) allowed.incrementAndGet();
                return null;
            }));
        }
        go.countDown();
        for (Future<?> f : fs) f.get();
        pool.shutdown();
        assertThat(allowed.get()).isEqualTo(10);
    }

    @Test
    void disabledSwitchAndMissingRuleLetEverythingThrough() throws Exception {
        SecurityProperties off = new SecurityProperties(null,
                new SecurityProperties.RateLimit(false, 100,
                        Map.of("login", new SecurityProperties.Rule(60, 1, 0, 0))),
                null, null, null, null);
        RateLimitFilter filter = new RateLimitFilter(
                new RateLimiter(100, System::nanoTime),
                new ClientIpResolver(new SecurityProperties(new SecurityProperties.ClientIp(false, 1), null, null, null, null, null)),
                off, new ObjectMapper());
        for (int i = 0; i < 5; i++) {
            MockHttpServletRequest req = new MockHttpServletRequest("POST", "/api/auth/login");
            req.setContent("{}".getBytes());
            MockHttpServletResponse res = new MockHttpServletResponse();
            filter.doFilter(req, res, new MockFilterChain());
            assertThat(res.getStatus()).isEqualTo(200);
        }
    }
}
