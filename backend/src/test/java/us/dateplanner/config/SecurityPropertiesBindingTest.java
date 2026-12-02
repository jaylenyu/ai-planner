package us.dateplanner.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;
import us.dateplanner.shared.captcha.TurnstileService;
import us.dateplanner.shared.redis.RedisService;

/** Loads the real application.yml: the documented defaults must bind and the Turnstile switch must gate startup. */
class SecurityPropertiesBindingTest {

    @Configuration
    @EnableConfigurationProperties({AppProperties.class, SecurityProperties.class})
    static class Props {}

    private ApplicationContextRunner runner() {
        return new ApplicationContextRunner()
                .withInitializer(new ConfigDataApplicationContextInitializer())
                .withUserConfiguration(Props.class)
                .withBean(RedisService.class, () -> mock(RedisService.class))
                .withBean(TurnstileService.class);
    }

    @Test
    void applicationYmlDefaultsBind() {
        runner().withPropertyValues("app.jwt.secret=x").run(ctx -> {
            SecurityProperties p = ctx.getBean(SecurityProperties.class);
            assertThat(p.clientIp().trustForwardedFor()).isTrue(); // on by default (peer-gated, rightmost hop)
            assertThat(p.clientIp().trustedHops()).isEqualTo(1);
            assertThat(p.turnstile().required()).isFalse();
            assertThat(p.localStore().maxKeys()).isEqualTo(20_000);
            assertThat(p.loginLock().maxFails()).isEqualTo(5);
            assertThat(p.loginLock().lockSeconds()).isEqualTo(600);
            assertThat(p.rateLimit().enabled()).isTrue();
            assertThat(p.rateLimit().rules()).containsKeys("login", "admin-login", "request-code", "verify-code",
                    "forgot-password", "reset-password", "register", "email-check", "oauth-exchange");
            SecurityProperties.Rule login = p.rateLimit().rules().get("login");
            assertThat(login.windowSeconds()).isEqualTo(60);
            assertThat(login.ipLimit()).isEqualTo(20);
            assertThat(login.emailLimit()).isEqualTo(10);
            assertThat(login.globalLimit()).isZero();
            assertThat(p.rateLimit().rules().get("request-code").globalLimit()).isEqualTo(300);
        });
    }

    @Test
    void rulesCanBeOverriddenPerKey() {
        runner().withPropertyValues("app.security.rate-limit.rules.login.ip-limit=7",
                "app.security.rate-limit.max-keys=123").run(ctx -> {
            SecurityProperties p = ctx.getBean(SecurityProperties.class);
            assertThat(p.rateLimit().rules().get("login").ipLimit()).isEqualTo(7);
            assertThat(p.rateLimit().rules().get("login").windowSeconds()).isEqualTo(60); // untouched yml value
            assertThat(p.rateLimit().maxKeys()).isEqualTo(123);
        });
    }

    @Test
    void turnstileRequiredWithoutSecretKeyAbortsStartupWithAClearMessage() {
        runner().withPropertyValues("app.security.turnstile.required=true").run(ctx -> {
            assertThat(ctx).hasFailed();
            assertThat(ctx.getStartupFailure()).rootCause()
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("TURNSTILE_SECRET_KEY");
        });
    }

    @Test
    void turnstileRequiredWithSecretKeyStarts() {
        runner().withPropertyValues("app.security.turnstile.required=true", "app.turnstile-secret-key=secret")
                .run(ctx -> assertThat(ctx).hasNotFailed());
    }

    @Test
    void turnstileNotRequiredStartsWithoutKeyLikeBefore() {
        runner().run(ctx -> assertThat(ctx).hasNotFailed());
    }
}
