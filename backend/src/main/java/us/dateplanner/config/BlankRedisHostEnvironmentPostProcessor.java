package us.dateplanner.config;

import java.util.Map;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.env.EnvironmentPostProcessor;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;

/**
 * {@code .env.production.template} ships {@code REDIS_HOST=} (Redis is optional). NestJS treats a blank host as
 * "Redis disabled"; Spring's {@code ${REDIS_HOST:localhost}} placeholder only falls back when the variable is
 * ABSENT, so a blank value reached Lettuce as an empty host and the context failed to start ("'host' must not be
 * empty"). Keep the Lettuce factory (it connects lazily) on localhost and let {@code app.redis.host} (blank) disable
 * {@code RedisService}.
 */
public class BlankRedisHostEnvironmentPostProcessor implements EnvironmentPostProcessor {

    @Override
    public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
        String host = environment.getProperty("spring.data.redis.host");
        if (host != null && host.isBlank()) {
            environment.getPropertySources().addFirst(
                    new MapPropertySource("blankRedisHost", Map.of("spring.data.redis.host", "localhost")));
        }
    }
}
