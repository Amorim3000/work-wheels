package pt.ua.workwheels.support;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.test.context.DynamicPropertyRegistrar;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * Real PostgreSQL (same major version as app/compose.yml) shared by every Spring test in the JVM.
 * Like production (ADR 0016), Flyway migrates as the container's superuser (the schema owner) while
 * the application connects as an ordinary role: a superuser would bypass row-level security and
 * make every tenant-isolation test vacuous.
 */
@TestConfiguration(proxyBeanMethods = false)
public class PostgresTestConfiguration {
    private static final PostgreSQLContainer POSTGRES =
            new PostgreSQLContainer("postgres:18-alpine")
                    // Every distinct Spring context (cached for the whole JVM) holds its own pools;
                    // the default 100 slots run out.
                    .withCommand("postgres", "-c", "max_connections=300");
    private static final String APP_USER = "ww_app";
    private static final String APP_PASSWORD = "ww-app-test-only";

    static {
        POSTGRES.start();
        createApplicationRole();
    }

    private static void createApplicationRole() {
        try (Connection connection =
                        DriverManager.getConnection(
                                POSTGRES.getJdbcUrl(),
                                POSTGRES.getUsername(),
                                POSTGRES.getPassword());
                Statement statement = connection.createStatement()) {
            statement.execute(
                    "CREATE ROLE "
                            + APP_USER
                            + " LOGIN NOSUPERUSER NOBYPASSRLS PASSWORD '"
                            + APP_PASSWORD
                            + "'");
            statement.execute("GRANT USAGE ON SCHEMA public TO " + APP_USER);
            // Tables Flyway creates later are owned by the superuser; the application gets DML
            // only, never DDL.
            statement.execute(
                    "ALTER DEFAULT PRIVILEGES FOR ROLE "
                            + POSTGRES.getUsername()
                            + " IN SCHEMA public GRANT SELECT, INSERT, UPDATE, DELETE ON TABLES TO "
                            + APP_USER);
        } catch (SQLException e) {
            throw new IllegalStateException("Could not create the application database role", e);
        }
    }

    @Bean
    DynamicPropertyRegistrar postgresProperties() {
        return PostgresTestConfiguration::register;
    }

    /**
     * For {@code @DynamicPropertySource} in a test with a real port and the real memberships: there
     * a servlet filter needs the database before the registrar above has run.
     */
    public static void register(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", () -> APP_USER);
        registry.add("spring.datasource.password", () -> APP_PASSWORD);
        // A cached context that no test is using gives its connections back. The maximum stays the
        // default of 10: with all stories together, 32 contexts of 10 exceed the 300 slots.
        registry.add("spring.datasource.hikari.minimum-idle", () -> 1);
        registry.add("spring.datasource.hikari.idle-timeout", () -> 10_000);
        registry.add("spring.flyway.user", POSTGRES::getUsername);
        registry.add("spring.flyway.password", POSTGRES::getPassword);
    }
}
