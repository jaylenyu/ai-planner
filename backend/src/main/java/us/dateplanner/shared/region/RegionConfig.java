package us.dateplanner.shared.region;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.ClassPathResource;

/**
 * RegionService 를 Spring 빈으로 노출 (RegionModule 에 해당).
 * regions.json 은 classpath:regions/regions.json (src/main/resources/regions/) 에서 읽는다.
 */
@Configuration
public class RegionConfig {

    @Bean
    public RegionService regionService() {
        try (InputStream in = new ClassPathResource("regions/regions.json").getInputStream()) {
            return new RegionService(in);
        } catch (IOException e) {
            throw new UncheckedIOException("regions.json 로드 실패", e);
        }
    }
}
