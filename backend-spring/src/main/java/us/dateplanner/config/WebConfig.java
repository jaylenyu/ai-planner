package us.dateplanner.config;

import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.databind.JsonSerializer;
import com.fasterxml.jackson.databind.SerializerProvider;
import com.fasterxml.jackson.databind.module.SimpleModule;
import java.io.IOException;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import org.springframework.boot.autoconfigure.jackson.Jackson2ObjectMapperBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.config.annotation.PathMatchConfigurer;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import us.dateplanner.common.NoApiPrefix;

@Configuration
public class WebConfig implements WebMvcConfigurer {

    /** Global "/api" prefix for every @RestController except those marked @NoApiPrefix (GET /health). */
    @Override
    public void configurePathMatch(PathMatchConfigurer configurer) {
        configurer.addPathPrefix("/api", type ->
                AnnotatedElementUtils.hasAnnotation(type, RestController.class)
                        && !AnnotatedElementUtils.hasAnnotation(type, NoApiPrefix.class));
    }

    /** Instants serialize like JS Date#toISOString(): millisecond precision, trailing Z. */
    @Bean
    Jackson2ObjectMapperBuilderCustomizer instantMillisCustomizer() {
        DateTimeFormatter isoMillis = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'").withZone(ZoneOffset.UTC);
        SimpleModule module = new SimpleModule("instant-millis");
        module.addSerializer(Instant.class, new JsonSerializer<>() {
            @Override
            public void serialize(Instant value, JsonGenerator gen, SerializerProvider serializers) throws IOException {
                gen.writeString(isoMillis.format(value));
            }
        });
        return builder -> builder.modulesToInstall(module);
    }
}
