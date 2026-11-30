package us.dateplanner.sentry;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Sentry options (dsn, environment, ignored-errors) live under the {@code sentry.*} keys in application.yml and are
 * applied by sentry-spring-boot-starter; an empty SENTRY_DSN leaves Sentry disabled (Nest: init only when DSN set).
 */
@Configuration(proxyBeanMethods = false)
public class SentryConfig {

    /** The starter picks up this bean as options.beforeSend (Nest: beforeSend: sanitizeSentryEvent). */
    @Bean
    SentryEventSanitizer sentryBeforeSendCallback() {
        return new SentryEventSanitizer();
    }
}
