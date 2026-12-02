package us.dateplanner.config;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class DatabaseUrlConversionTest {

    @Test
    void convertsPrismaStyleUrl() {
        var p = DatabaseUrlEnvironmentPostProcessor.convert(
                "postgresql://planner:p%40ss%3Aword@db.internal:6543/aiplanner?schema=public&connection_limit=5&sslmode=require");
        assertThat(p).containsEntry("spring.datasource.url",
                "jdbc:postgresql://db.internal:6543/aiplanner?currentSchema=public&sslmode=require");
        assertThat(p).containsEntry("spring.datasource.username", "planner");
        assertThat(p).containsEntry("spring.datasource.password", "p@ss:word");
    }

    @Test
    void defaultsPortAndAcceptsPostgresScheme() {
        var p = DatabaseUrlEnvironmentPostProcessor.convert("postgres://u:p@localhost/db");
        assertThat(p).containsEntry("spring.datasource.url", "jdbc:postgresql://localhost:5432/db");
    }

    @Test
    void passesJdbcUrlThrough() {
        var p = DatabaseUrlEnvironmentPostProcessor.convert("jdbc:postgresql://h:5432/x");
        assertThat(p).containsOnlyKeys("spring.datasource.url");
    }
}
