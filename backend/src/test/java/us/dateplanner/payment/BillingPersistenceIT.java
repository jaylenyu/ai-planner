package us.dateplanner.payment;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.DockerClientFactory;
import org.testcontainers.containers.PostgreSQLContainer;
import us.dateplanner.apibudget.ApiBudgetService;
import us.dateplanner.entity.ApiUsage;
import us.dateplanner.entity.Role;
import us.dateplanner.entity.User;
import us.dateplanner.payment.PaymentDtos.ConfirmPaymentRequest;
import us.dateplanner.payment.PaymentDtos.PreparePaymentResponse;
import us.dateplanner.payment.PaymentDtos.SubscriptionStatusResponse;
import us.dateplanner.repository.ApiUsageRepository;
import us.dateplanner.repository.UserRepository;

/**
 * Runs the real PaymentService / ApiBudgetService against PostgreSQL (Flyway baseline) to check what mocks cannot:
 * fetch-join queries with open-in-view=false, detached-entity saves, JSONB rawResponse, and the ApiUsage queries.
 * Same DB availability rules as SchemaValidationIT.
 */
@SpringBootTest(properties = {"app.jwt.secret=test-secret-test-secret-test-secret-123456"})
@EnabledIf("dbAvailable")
@org.springframework.test.context.ActiveProfiles("test") // explicit profile: enables the keyless Toss mock
class BillingPersistenceIT {

    private static final String EXTERNAL_URL = System.getenv("TEST_DATABASE_URL");

    static boolean dbAvailable() {
        return EXTERNAL_URL != null || DockerClientFactory.instance().isDockerAvailable();
    }

    @DynamicPropertySource
    static void datasource(DynamicPropertyRegistry registry) {
        if (EXTERNAL_URL != null) {
            registry.add("spring.datasource.url", () -> EXTERNAL_URL);
            registry.add("spring.datasource.username", () -> System.getenv().getOrDefault("TEST_DATABASE_USER", "postgres"));
            registry.add("spring.datasource.password", () -> System.getenv().getOrDefault("TEST_DATABASE_PASSWORD", ""));
            return;
        }
        PostgreSQLContainer<?> container = new PostgreSQLContainer<>("postgres:16-alpine");
        container.start();
        registry.add("spring.datasource.url", container::getJdbcUrl);
        registry.add("spring.datasource.username", container::getUsername);
        registry.add("spring.datasource.password", container::getPassword);
    }

    @Autowired PaymentService paymentService;
    @Autowired ApiBudgetService budget;
    @Autowired UserRepository users;
    @Autowired ApiUsageRepository usage;
    @Autowired JdbcTemplate jdbc;

    @Test
    void prepare_confirm_status_흐름이_실제_DB에서_동작한다() {
        User u = new User();
        u.setEmail("billing-it@example.com");
        u.setNickname("nick");
        u.setRole(Role.USER);
        String userId = users.saveAndFlush(u).getId();

        PreparePaymentResponse prepared = paymentService.prepare(userId);
        assertThat(prepared.subscription().status()).isEqualTo("inactive");
        assertThat(prepared.orderId()).startsWith("sub_");
        // a second prepare reuses the open READY row instead of creating another one
        assertThat(paymentService.prepare(userId).orderId()).isEqualTo(prepared.orderId());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM \"Payment\" WHERE \"userId\" = ?", Long.class, userId)).isEqualTo(1L);

        SubscriptionStatusResponse confirmed = paymentService.confirm(userId,
                new ConfirmPaymentRequest("pk_it", prepared.orderId(), 3900.0));
        assertThat(confirmed.subscription().status()).isEqualTo("active");
        assertThat(confirmed.hasAccess()).isTrue();
        assertThat(confirmed.subscription().currentPeriodEnd()).isAfter(Instant.now().plus(29, ChronoUnit.DAYS));

        Map<String, Object> row = jdbc.queryForMap(
                "SELECT \"status\", \"paymentKey\", \"rawResponse\"::text AS raw FROM \"Payment\" WHERE \"orderId\" = ?",
                prepared.orderId());
        assertThat(row.get("status")).isEqualTo("DONE");
        assertThat(row.get("paymentKey")).isEqualTo("pk_it");
        assertThat((String) row.get("raw")).contains("\"status\": \"DONE\"");

        // idempotent replay with the same paymentKey
        SubscriptionStatusResponse again = paymentService.confirm(userId,
                new ConfirmPaymentRequest("pk_it", prepared.orderId(), 3900.0));
        assertThat(again.subscription().currentPeriodEnd()).isEqualTo(confirmed.subscription().currentPeriodEnd());

        // a forged cancel webhook cannot be verified against Toss (no TOSS_SECRET_KEY here), so nothing changes
        paymentService.handleWebhook(Map.of("orderId", prepared.orderId(), "status", "CANCELED"));
        assertThat(jdbc.queryForObject("SELECT \"status\" FROM \"Payment\" WHERE \"orderId\" = ?", String.class,
                prepared.orderId())).isEqualTo("DONE");
        assertThat(paymentService.getStatus(userId).subscription().status()).isEqualTo("active");

        paymentService.cancelByUser(userId);
        assertThat(paymentService.getStatus(userId).subscription().cancelledAt()).isNotNull();
        paymentService.resubscribeByUser(userId);
        assertThat(paymentService.getStatus(userId).subscription().cancelledAt()).isNull();

        users.deleteById(userId); // FK cascade removes Subscription and Payment
    }

    @Test
    void ApiUsage_쿼리와_월_누적_로드_정리가_동작한다() {
        usage.deleteAll();
        budget.recordDailyRequest("anonymous", "9.9.9.9", "UA");
        budget.recordDailyRequest("anonymous", "8.8.8.8", "UA");
        budget.trackRequest("anonymous", "9.9.9.9", "UA", 0.125);

        ApiUsage old = new ApiUsage();
        old.setUserId("anonymous");
        old.setIpAddress("7.7.7.7");
        old.setUserAgent("UA");
        old.setEndpoint("ai-pipeline");
        old.setCost(5.0);
        usage.saveAndFlush(old);
        jdbc.update("UPDATE \"ApiUsage\" SET \"timestamp\" = now() - interval '4 months' WHERE \"ipAddress\" = '7.7.7.7'");

        // anonymous seed = that IP's own daily count (Prisma drops `{ userId: undefined }` from the OR, verified by
        // contract-diff against NestJS): 1.1.1.1 has no rows of its own, 8.8.8.8 has one.
        assertThat(budget.checkDailyLimit("anonymous", "1.1.1.1").used()).isZero();
        assertThat(budget.checkDailyLimit("anonymous", "8.8.8.8").used()).isEqualTo(1);
        assertThat(usage.countByUserOrIp("anonymous", "8.8.8.8", "daily-limit", Instant.now().minus(1, ChronoUnit.DAYS)))
                .isEqualTo(2);

        budget.onStartup(); // reload month total (0.125; old row is outside the month) and prune > 3 months
        assertThat(budget.checkMonthlyBudget().used()).isEqualTo(0.125);
        assertThat(usage.count()).isEqualTo(3);
        assertThat(budget.getUsageStats(null).totalRequests()).isEqualTo(2);
    }
}
