package us.dateplanner.shared.redis;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.testcontainers.DockerClientFactory;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.utility.DockerImageName;

class RedisServiceTest {

    @Test
    void withoutRedisHostEveryCallIsServedByTheBoundedInMemoryStore() {
        RedisService redis = new RedisService(false, new StringRedisTemplate());
        assertThat(redis.isEnabled()).isFalse(); // "a real Redis is reachable" stays false (cache users keep gating on it)

        redis.set("k", "v", Duration.ofSeconds(50));
        assertThat(redis.get("k")).contains("v");
        assertThat(redis.ttl("k")).isBetween(49L, 50L);
        assertThat(redis.ttl("missing")).isEqualTo(-2);

        assertThat(redis.setIfAbsent("nx", "x", Duration.ofSeconds(50))).isTrue();
        assertThat(redis.setIfAbsent("nx", "y", Duration.ofSeconds(50))).isFalse();
        assertThat(redis.get("nx")).contains("x");

        assertThat(redis.incr("c", 100L)).isEqualTo(1);
        assertThat(redis.incr("c", 100L)).isEqualTo(2);
        assertThat(redis.ttl("c")).isBetween(99L, 100L); // TTL only set on creation
        assertThat(redis.incr("plain")).isEqualTo(1);
        assertThat(redis.incrAndExpire("slide", Duration.ofSeconds(100))).isEqualTo(1);
        assertThat(redis.expire("k", Duration.ofSeconds(5))).isTrue();
        assertThat(redis.expire("missing", Duration.ofSeconds(5))).isFalse();
        assertThat(redis.ttl("k")).isBetween(4L, 5L);

        redis.set("alias:x", "1");
        redis.set("alias:y", "1");
        assertThat(redis.keys("alias:*")).containsExactlyInAnyOrder("alias:x", "alias:y");
        assertThat(redis.delete("alias:x")).isTrue();
        assertThat(redis.delete("alias:x")).isFalse();

        redis.setJson("j", java.util.Map.of("n", 1), Duration.ofSeconds(100));
        assertThat(redis.getJson("j", java.util.Map.class)).get().extracting(m -> m.get("n")).isEqualTo(1);
    }

    @Test
    void inMemoryEntriesExpireWithTheirTtl() {
        long[] now = {0};
        RedisService redis = RedisService.inMemory(100, () -> now[0]);
        redis.set("lock", "1", Duration.ofSeconds(600));
        redis.incr("cnt", 60L);

        now[0] += Duration.ofSeconds(59).toNanos();
        assertThat(redis.get("lock")).isPresent();
        assertThat(redis.incr("cnt", 60L)).isEqualTo(2);

        now[0] += Duration.ofSeconds(2).toNanos();
        assertThat(redis.get("cnt")).isEmpty(); // counter window over
        assertThat(redis.incr("cnt", 60L)).isEqualTo(1);
        assertThat(redis.ttl("lock")).isBetween(538L, 540L);

        now[0] += Duration.ofSeconds(600).toNanos();
        assertThat(redis.get("lock")).isEmpty();
        assertThat(redis.ttl("lock")).isEqualTo(-2);
        assertThat(redis.setIfAbsent("lock", "again", Duration.ofSeconds(10))).isTrue();
    }

    @Test
    void inMemoryStoreNeverExceedsItsMaxKeysAndNoTtlWritesAreCapped() {
        LocalKeyValueStore store = new LocalKeyValueStore(1_000);
        for (int i = 0; i < 50_000; i++) {
            store.set("key-" + i, "v", Duration.ofMinutes(10));
        }
        store.cleanUp();
        assertThat(store.size()).isLessThanOrEqualTo(1_000);

        RedisService redis = RedisService.inMemory(10);
        redis.set("forever", "1"); // no TTL requested
        assertThat(redis.ttl("forever")).isBetween(86_399L, 86_400L); // capped at 24h in memory
        for (int i = 0; i < 1_000; i++) redis.incr("n" + i);
        assertThat(redis.keys("n*").size()).isLessThanOrEqualTo(10);
    }

    @Test
    void unreachableRedisFallsBackToTheInMemoryStoreInsteadOfDoingNothing() {
        LettuceConnectionFactory cf = new LettuceConnectionFactory(new RedisStandaloneConfiguration("127.0.0.1", 1));
        cf.afterPropertiesSet();
        StringRedisTemplate template = new StringRedisTemplate(cf);
        RedisService redis = new RedisService(true, template);
        assertThat(redis.isEnabled()).isFalse();
        assertThat(redis.isEnabled()).isFalse();

        // this is what keeps login lockouts and e-mail cool-downs alive when Redis is down
        assertThat(redis.incr("login_fail:x", 600L)).isEqualTo(1);
        assertThat(redis.incr("login_fail:x", 600L)).isEqualTo(2);
        assertThat(redis.setIfAbsent("cool", "1", Duration.ofSeconds(60))).isTrue();
        assertThat(redis.setIfAbsent("cool", "1", Duration.ofSeconds(60))).isFalse();
        cf.destroy();
    }

    static boolean dockerAvailable() {
        return DockerClientFactory.instance().isDockerAvailable();
    }

    private static GenericContainer<?> container;
    private static LettuceConnectionFactory cf;
    private static RedisService live;

    @BeforeAll
    static void startRedis() {
        if (!dockerAvailable()) return;
        container = new GenericContainer<>(DockerImageName.parse("redis:7-alpine")).withExposedPorts(6379);
        container.start();
        cf = new LettuceConnectionFactory(new RedisStandaloneConfiguration(container.getHost(), container.getMappedPort(6379)));
        cf.afterPropertiesSet();
        StringRedisTemplate template = new StringRedisTemplate(cf);
        template.afterPropertiesSet();
        live = new RedisService(true, template);
    }

    @AfterAll
    static void stopRedis() {
        if (cf != null) cf.destroy();
        if (container != null) container.stop();
    }

    @Test
    @EnabledIf("dockerAvailable")
    void liveRoundTripTtlIncrNxAndJson() {
        assertThat(live.isEnabled()).isTrue();
        live.set("a", "1", Duration.ofSeconds(100));
        assertThat(live.get("a")).contains("1");
        assertThat(live.ttl("a")).isBetween(90L, 100L);
        assertThat(live.ttl("missing")).isEqualTo(-2);

        assertThat(live.setIfAbsent("nx", "x", Duration.ofSeconds(50))).isTrue();
        assertThat(live.setIfAbsent("nx", "y", Duration.ofSeconds(50))).isFalse();
        assertThat(live.get("nx")).contains("x");

        // incr(key, ttl) only sets the TTL when the counter is created
        assertThat(live.incr("cnt", 100L)).isEqualTo(1);
        assertThat(live.ttl("cnt")).isBetween(90L, 100L);
        live.expire("cnt", Duration.ofSeconds(500));
        assertThat(live.incr("cnt", 100L)).isEqualTo(2);
        assertThat(live.ttl("cnt")).isGreaterThan(400L);

        // incrAndExpire refreshes the TTL on every call (sliding)
        assertThat(live.incrAndExpire("slide", Duration.ofSeconds(100))).isEqualTo(1);
        live.expire("slide", Duration.ofSeconds(10));
        assertThat(live.incrAndExpire("slide", Duration.ofSeconds(100))).isEqualTo(2);
        assertThat(live.ttl("slide")).isGreaterThan(50L);

        live.set("alias:x", "1");
        live.set("alias:y", "1");
        assertThat(live.keys("alias:*")).containsExactlyInAnyOrder("alias:x", "alias:y");
        assertThat(live.delete("alias:x")).isTrue();
        assertThat(live.delete("alias:x")).isFalse();

        live.setJson("j", java.util.Map.of("n", 1), Duration.ofSeconds(100));
        assertThat(live.getJson("j", java.util.Map.class)).get().extracting(m -> m.get("n")).isEqualTo(1);
        live.set("bad", "{not json");
        assertThat(live.getJson("bad", java.util.Map.class)).isEmpty();
    }
}
