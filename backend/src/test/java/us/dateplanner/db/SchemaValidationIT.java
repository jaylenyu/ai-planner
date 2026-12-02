package us.dateplanner.db;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.testcontainers.DockerClientFactory;
import org.testcontainers.containers.PostgreSQLContainer;
import us.dateplanner.ai.AiService;
import us.dateplanner.entity.Role;
import us.dateplanner.entity.User;
import us.dateplanner.repository.UserRepository;

/**
 * Applies V1__baseline.sql to a real PostgreSQL via Flyway and boots with ddl-auto=validate, so every
 * entity mapping is checked against the Prisma-generated schema.
 * Uses TEST_DATABASE_URL (jdbc url, with TEST_DATABASE_USER/PASSWORD) if set, else Testcontainers;
 * skipped when neither is available.
 */
@SpringBootTest(properties = {
    "app.jwt.secret=test-secret-test-secret-test-secret-123456",
    "spring.flyway.clean-disabled=false",
})
@EnabledIf("dbAvailable")
class SchemaValidationIT {

    private static final String EXTERNAL_URL = System.getenv("TEST_DATABASE_URL");
    private static PostgreSQLContainer<?> container;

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
        container = new PostgreSQLContainer<>("postgres:16-alpine");
        container.start();
        registry.add("spring.datasource.url", container::getJdbcUrl);
        registry.add("spring.datasource.username", container::getUsername);
        registry.add("spring.datasource.password", container::getPassword);
    }

    // The AI module provides the real bean; the schema check only needs the context to start.
    @MockitoBean AiService aiService;

    @Autowired JdbcTemplate jdbc;
    @Autowired UserRepository users;

    @Test
    void flywayAppliedBaselineAndHibernateValidated() {
        List<Map<String, Object>> tables = jdbc.queryForList(
                "SELECT table_name FROM information_schema.tables WHERE table_schema = current_schema() AND table_type = 'BASE TABLE'");
        assertThat(tables).extracting(t -> t.get("table_name")).contains(
                "User", "RefreshToken", "PasswordResetToken", "Plan", "PlanItem", "Category", "Subscription",
                "Workspace", "WorkspaceMember", "WorkspaceInvite", "Payment", "PlanMemo", "Notification", "ApiUsage");
    }

    @Test
    void userRoundTripUsesEnumDefaultsAndTimestamps() {
        User u = new User();
        u.setEmail("schema-check@example.com");
        u.setNickname("nick");
        u.setRole(Role.ADMIN);
        User saved = users.saveAndFlush(u);
        User loaded = users.findById(saved.getId()).orElseThrow();
        assertThat(loaded.getRole()).isEqualTo(Role.ADMIN);
        assertThat(loaded.getCreatedAt()).isNotNull();
        assertThat(loaded.getEmailVerified()).isFalse();
        assertThat(loaded.getInAppNotificationsEnabled()).isTrue();
        users.delete(loaded);
    }
}
