package us.dateplanner.config;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

/** REDIS_HOST= (blank, as in .env.production.template) must not crash Lettuce's host validation. */
class BlankRedisHostTest {

    private final BlankRedisHostEnvironmentPostProcessor processor = new BlankRedisHostEnvironmentPostProcessor();

    @Test
    void blankHostFallsBackToLocalhostSoTheContextStarts() {
        MockEnvironment env = new MockEnvironment().withProperty("spring.data.redis.host", "");
        processor.postProcessEnvironment(env, null);
        assertThat(env.getProperty("spring.data.redis.host")).isEqualTo("localhost");
    }

    @Test
    void configuredOrAbsentHostIsLeftAlone() {
        MockEnvironment configured = new MockEnvironment().withProperty("spring.data.redis.host", "redis");
        processor.postProcessEnvironment(configured, null);
        assertThat(configured.getProperty("spring.data.redis.host")).isEqualTo("redis");

        MockEnvironment absent = new MockEnvironment();
        processor.postProcessEnvironment(absent, null);
        assertThat(absent.getProperty("spring.data.redis.host")).isNull();
    }
}
