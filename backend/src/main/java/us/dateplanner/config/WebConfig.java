package us.dateplanner.config;

import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.cfg.CoercionAction;
import com.fasterxml.jackson.databind.cfg.CoercionInputShape;
import com.fasterxml.jackson.databind.type.LogicalType;
import com.fasterxml.jackson.databind.JsonSerializer;
import com.fasterxml.jackson.databind.SerializerProvider;
import com.fasterxml.jackson.databind.module.SimpleModule;
import java.io.IOException;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.List;
import org.springframework.boot.autoconfigure.jackson.Jackson2ObjectMapperBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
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

    /**
     * Request bodies only: class-validator (@IsString/@IsNumber/@IsBoolean, no implicit conversion) rejects a number
     * for a string field, a string for a number and so on, whereas Jackson silently coerces them. A strict copy of the
     * mapper is installed on the HTTP converter; the shared ObjectMapper used for third-party API parsing stays lenient.
     */
    @Override
    public void extendMessageConverters(List<HttpMessageConverter<?>> converters) {
        for (HttpMessageConverter<?> converter : converters) {
            if (converter instanceof MappingJackson2HttpMessageConverter json) {
                ObjectMapper strict = json.getObjectMapper().copy();
                for (CoercionInputShape shape : new CoercionInputShape[] {
                        CoercionInputShape.Integer, CoercionInputShape.Float, CoercionInputShape.Boolean}) {
                    strict.coercionConfigFor(LogicalType.Textual).setCoercion(shape, CoercionAction.Fail);
                }
                for (CoercionInputShape shape : new CoercionInputShape[] {
                        CoercionInputShape.String, CoercionInputShape.EmptyString, CoercionInputShape.Boolean}) {
                    strict.coercionConfigFor(LogicalType.Integer).setCoercion(shape, CoercionAction.Fail);
                    strict.coercionConfigFor(LogicalType.Float).setCoercion(shape, CoercionAction.Fail);
                }
                for (CoercionInputShape shape : new CoercionInputShape[] {
                        CoercionInputShape.String, CoercionInputShape.EmptyString,
                        CoercionInputShape.Integer, CoercionInputShape.Float}) {
                    strict.coercionConfigFor(LogicalType.Boolean).setCoercion(shape, CoercionAction.Fail);
                }
                json.setObjectMapper(strict);
            }
        }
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
