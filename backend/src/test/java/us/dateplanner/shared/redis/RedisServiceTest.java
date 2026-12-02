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
    void disabledWhenHostMissingAndEverythingIsNoOp() {
        RedisService redis = new RedisService(false, new StringRedisTemplate());
        assertThat(redis.isEnabled()).isFalse();
        redis.set("k", "v");
        redis.set("k", "v", Duration.ofSeconds(5));
        assertThat(redis.get("k")).isEmpty();
        assertThat(redis.setIfAbsent("k", "v", Duration.ofSeconds(5))).isFalse();
        assertThat(redis.incr("c")).isZero();
        assertThat(redis.incr("c", 10L)).isZero();
        assertThat(redis.incrAndExpire("c", Duration.ofSeconds(5))).isZero();
        assertThat(redis.expire("k", Duration.ofSeconds(5))).isFalse();
        assertThat(redis.delete("k")).isFalse();
        assertThat(redis.ttl("k")).isEqualTo(-2);
        assertThat(redis.keys("*")).isEmpty();
        assertThat(redis.getJson("k", String.class)).isEmpty();
    }

    @Test
    void unreachableRedisIsDisabledPermanentlyAfterFirstFailure() {
        LettuceConnectionFactory cf = new LettuceConnectionFactory(new RedisStandaloneConfiguration("127.0.0.1", 1));
        cf.afterPropertiesSet();
        StringRedisTemplate template = new StringRedisTemplate(cf);
        RedisService redis = new RedisService(true, template);
        assertThat(redis.isEnabled()).isFalse();
        assertThat(redis.isEnabled()).isFalse();
        assertThat(redis.get("k")).isEmpty();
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
