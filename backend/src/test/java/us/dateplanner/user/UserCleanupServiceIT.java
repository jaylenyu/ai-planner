package us.dateplanner.user;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import jakarta.persistence.EntityManager;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.testcontainers.DockerClientFactory;
import org.testcontainers.containers.PostgreSQLContainer;
import us.dateplanner.config.AppProperties;

/** Runs UserCleanupService against PostgreSQL (Flyway baseline). Same DB availability rules as SchemaValidationIT. */
@SpringBootTest(properties = {"app.jwt.secret=test-secret-test-secret-test-secret-123456"})
@EnabledIf("dbAvailable")
class UserCleanupServiceIT {

    private static final String EXTERNAL_URL = System.getenv("TEST_DATABASE_URL");
    private static final Instant NOW = Instant.parse("2026-06-30T18:00:00Z");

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

    @Autowired EntityManager em;
    @Autowired PlatformTransactionManager txManager;
    @Autowired JdbcTemplate jdbc;
    @Autowired AppProperties realProps;

    private final Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);

    @BeforeEach
    void clean() {
        jdbc.update("DELETE FROM \"OAuthLoginCode\"");
        jdbc.update("DELETE FROM \"PasswordResetToken\"");
        jdbc.update("DELETE FROM \"RefreshToken\"");
        jdbc.update("DELETE FROM \"Plan\"");
        jdbc.update("DELETE FROM \"User\"");
    }

    private UserCleanupService service(boolean enabled) {
        AppProperties props = mock(AppProperties.class);
        when(props.schedulerEnabled()).thenReturn(enabled);
        return new UserCleanupService(em, txManager, props, clock);
    }

    private void user(String id, Instant deletedAt) {
        jdbc.update("INSERT INTO \"User\" (\"id\", \"email\", \"nickname\", \"password\", \"deletedAt\") VALUES (?, ?, 'n', 'x', ?)",
                id, id + "@example.com", deletedAt == null ? null : java.sql.Timestamp.from(deletedAt));
    }

    private void refresh(String id, String userId, Instant expiresAt) {
        jdbc.update("INSERT INTO \"RefreshToken\" (\"id\", \"token\", \"userId\", \"expiresAt\") VALUES (?, ?, ?, ?)",
                id, "t-" + id, userId, java.sql.Timestamp.from(expiresAt));
    }

    private void reset(String id, String userId, Instant expiresAt, boolean used) {
        jdbc.update("INSERT INTO \"PasswordResetToken\" (\"id\", \"token\", \"userId\", \"expiresAt\", \"used\") VALUES (?, ?, ?, ?, ?)",
                id, "t-" + id, userId, java.sql.Timestamp.from(expiresAt), used);
    }

    private void code(String id, String userId, Instant expiresAt) {
        jdbc.update("INSERT INTO \"OAuthLoginCode\" (\"id\", \"code\", \"userId\", \"expiresAt\") VALUES (?, ?, ?, ?)",
                id, "c-" + id, userId, java.sql.Timestamp.from(expiresAt));
    }

    private int count(String table) {
        return jdbc.queryForObject("SELECT count(*) FROM \"" + table + "\"", Integer.class);
    }

    @Test
    void 만료된_토큰과_사용된_리셋토큰만_삭제한다() {
        user("u1", null);
        Instant past = NOW.minus(1, ChronoUnit.HOURS);
        Instant future = NOW.plus(1, ChronoUnit.HOURS);
        refresh("r-old", "u1", past);
        refresh("r-new", "u1", future);
        reset("p-old", "u1", past, false);
        reset("p-used", "u1", future, true);
        reset("p-ok", "u1", future, false);
        code("c-old", "u1", past);
        code("c-new", "u1", future);

        service(true).deleteExpiredTokens();

        assertThat(jdbc.queryForList("SELECT \"id\" FROM \"RefreshToken\"", String.class)).containsExactly("r-new");
        assertThat(jdbc.queryForList("SELECT \"id\" FROM \"PasswordResetToken\"", String.class)).containsExactly("p-ok");
        assertThat(jdbc.queryForList("SELECT \"id\" FROM \"OAuthLoginCode\"", String.class)).containsExactly("c-new");
    }

    @Test
    void 삭제_후_30일_지난_사용자와_그_자식_행만_하드삭제한다() {
        Instant future = NOW.plus(1, ChronoUnit.HOURS);
        user("gone", NOW.minus(31, ChronoUnit.DAYS));
        user("recent", NOW.minus(29, ChronoUnit.DAYS));
        user("active", null);
        for (String u : new String[] {"gone", "recent"}) {
            refresh("r-" + u, u, future);
            reset("p-" + u, u, future, false);
            jdbc.update("INSERT INTO \"Plan\" (\"id\", \"userId\", \"rawInput\", \"mode\", \"updatedAt\") VALUES (?, ?, 'in', 'single', now())",
                    "plan-" + u, u);
            jdbc.update("INSERT INTO \"PlanItem\" (\"id\", \"planId\", \"order\", \"name\", \"lat\", \"lng\", \"type\", \"time\")"
                    + " VALUES (?, ?, 0, 'n', 0, 0, 't', '10:00')", "item-" + u, "plan-" + u);
        }

        service(true).hardDeleteExpiredUsers();

        assertThat(jdbc.queryForList("SELECT \"id\" FROM \"User\" ORDER BY \"id\"", String.class))
                .containsExactly("active", "recent");
        assertThat(jdbc.queryForList("SELECT \"id\" FROM \"Plan\"", String.class)).containsExactly("plan-recent");
        assertThat(jdbc.queryForList("SELECT \"id\" FROM \"PlanItem\"", String.class)).containsExactly("item-recent");
        assertThat(jdbc.queryForList("SELECT \"id\" FROM \"RefreshToken\"", String.class)).containsExactly("r-recent");
        assertThat(jdbc.queryForList("SELECT \"id\" FROM \"PasswordResetToken\"", String.class)).containsExactly("p-recent");
    }

    @Test
    void 한_번에_최대_200명까지만_하드삭제한다() {
        jdbc.update("INSERT INTO \"User\" (\"id\", \"email\", \"nickname\", \"password\", \"deletedAt\")"
                + " SELECT 'bulk-' || g, 'bulk-' || g || '@example.com', 'n', 'x', ?::timestamp - interval '40 days'"
                + " FROM generate_series(1, 205) g", java.sql.Timestamp.from(NOW));

        service(true).hardDeleteExpiredUsers();

        assertThat(count("User")).isEqualTo(5);
    }

    @Test
    void SCHEDULER_ENABLED_false_이면_DB를_건드리지_않는다() {
        user("gone", NOW.minus(40, ChronoUnit.DAYS));
        refresh("r-old", "gone", NOW.minus(1, ChronoUnit.HOURS));

        UserCleanupService disabled = service(false);
        disabled.deleteExpiredTokens();
        disabled.hardDeleteExpiredUsers();

        assertThat(count("User")).isEqualTo(1);
        assertThat(count("RefreshToken")).isEqualTo(1);
    }

    @Test
    void 실제_빈은_기본값으로_스케줄러가_켜져_있다() {
        assertThat(realProps.schedulerEnabled()).isTrue();
    }
}
