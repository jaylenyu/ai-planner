package us.dateplanner.db;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.DockerClientFactory;
import org.testcontainers.containers.PostgreSQLContainer;
import us.dateplanner.ai.AiService;
import us.dateplanner.ai.DefaultAiService;
import us.dateplanner.auth.UserSubscriptionCanceller;
import us.dateplanner.common.DefaultSubscriptionAccess;
import us.dateplanner.common.SubscriptionAccess;
import us.dateplanner.payment.PaymentReceiptSender;
import us.dateplanner.plan.ApiBudgetTracker;
import us.dateplanner.shared.redis.RedisService;
import us.dateplanner.workspace.WorkspaceInviteMailer;

/** 모듈 경계 인터페이스가 fallback 이 아니라 실제 구현(ModuleWiringConfig)으로 연결되는지 확인한다. */
@SpringBootTest(properties = {
    "app.jwt.secret=test-secret-test-secret-test-secret-123456",
})
@EnabledIf("dockerAvailable")
class ModuleWiringIT {

    private static PostgreSQLContainer<?> container;

    static boolean dockerAvailable() {
        return DockerClientFactory.instance().isDockerAvailable();
    }

    @DynamicPropertySource
    static void datasource(DynamicPropertyRegistry registry) {
        container = new PostgreSQLContainer<>("postgres:16-alpine");
        container.start();
        registry.add("spring.datasource.url", container::getJdbcUrl);
        registry.add("spring.datasource.username", container::getUsername);
        registry.add("spring.datasource.password", container::getPassword);
    }

    @Autowired SubscriptionAccess subscriptionAccess;
    @Autowired ApiBudgetTracker apiBudgetTracker;
    @Autowired WorkspaceInviteMailer workspaceInviteMailer;
    @Autowired PaymentReceiptSender paymentReceiptSender;
    @Autowired UserSubscriptionCanceller userSubscriptionCanceller;
    @Autowired AiService aiService;
    @Autowired RedisService redisService;

    @Test
    void 경계_인터페이스는_fallback_이_아닌_실제_구현에_연결된다() {
        assertThat(subscriptionAccess).isNotInstanceOf(DefaultSubscriptionAccess.class);
        assertThat(apiBudgetTracker.getClass().getSimpleName()).doesNotContain("Noop");
        assertThat(workspaceInviteMailer.getClass().getSimpleName()).doesNotContain("Logging");
        assertThat(paymentReceiptSender).isNotNull();
        assertThat(userSubscriptionCanceller).isNotNull();
        assertThat(aiService).isInstanceOf(DefaultAiService.class);
    }

    @Test
    void REDIS_HOST_없으면_RedisService는_비활성이다() {
        assertThat(redisService.isEnabled()).isFalse();
    }
}
