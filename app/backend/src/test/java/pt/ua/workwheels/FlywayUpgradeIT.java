package pt.ua.workwheels;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.FlywayException;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * Migration paths on their own PostgreSQL 18 (no Spring): clean boot, upgrade from the schema before the I2 alignment
 * (V4, rows already present), and the deliberate V5 failure when identifiers collide ignoring case. Development
 * databases that already applied V6 before V5 existed are not covered by Flyway and need {@code make reset}.
 */
class FlywayUpgradeIT {
    private static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:18-alpine");
    static {
        POSTGRES.start();
    }

    @AfterAll
    static void stop() {
        POSTGRES.stop();
    }

    private static Flyway flyway(String schema, String target) {
        return Flyway.configure().dataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())
                .schemas(schema).defaultSchema(schema).target(target).load();
    }

    private static void sql(String schema, String statement) throws Exception {
        try (Connection c = DriverManager.getConnection(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword()); Statement s = c.createStatement()) {
            s.execute("SET search_path TO " + schema);
            s.execute(statement);
        }
    }

    private static String scalar(String schema, String query) throws Exception {
        try (Connection c = DriverManager.getConnection(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword()); Statement s = c.createStatement()) {
            s.execute("SET search_path TO " + schema);
            ResultSet rs = s.executeQuery(query);
            rs.next();
            return rs.getString(1);
        }
    }

    @Test
    void cleanDatabaseMigratesToTheLatestVersion() {
        var result = flyway("clean_boot", "latest").migrate();
        assertThat(result.success).isTrue();
        assertThat(result.migrationsExecuted).isEqualTo(7);
    }

    @Test
    void upgradeFromTheSchemaBeforeAlignmentKeepsDataAndAppliesV5ToV7() throws Exception {
        flyway("upgrade", "4").migrate();
        sql("upgrade", """
                INSERT INTO vehicle (id, identifier, type, state, version) VALUES
                  ('00000000-0000-0000-0000-000000000001', 'WW-OLD-1', 'ELECTRIC_BIKE', 'RESERVED', 3),
                  ('00000000-0000-0000-0000-000000000002', 'WW-OLD-2', 'CARGO_BIKE', 'MAINTENANCE', 0);
                INSERT INTO vehicle_attribute VALUES ('00000000-0000-0000-0000-000000000001', 'model', 'Old');
                INSERT INTO membership (subject, role) VALUES ('sub-1', 'FLEET_MANAGER')""");

        var result = flyway("upgrade", "latest").migrate();

        assertThat(result.success).isTrue();
        assertThat(result.migrationsExecuted).isEqualTo(3); // V5, V6, V7
        assertThat(scalar("upgrade", "SELECT count(*) FROM vehicle WHERE active")).isEqualTo("0");
        assertThat(scalar("upgrade", "SELECT state || ':' || version FROM vehicle WHERE identifier = 'WW-OLD-1'")).isEqualTo("RESERVED:3");
        assertThat(scalar("upgrade", "SELECT state FROM vehicle WHERE identifier = 'WW-OLD-2'")).isEqualTo("MAINTENANCE");
        assertThat(scalar("upgrade", "SELECT count(*) FROM vehicle_attribute")).isEqualTo("1");
        assertThat(scalar("upgrade", "SELECT role FROM membership WHERE subject = 'sub-1'")).isEqualTo("FLEET_MANAGER");
        assertThat(scalar("upgrade", "SELECT count(*) FROM pg_indexes WHERE schemaname = 'upgrade' AND indexname = 'uq_vehicle_identifier_ci'")).isEqualTo("1");
        assertThat(scalar("upgrade", "SELECT relrowsecurity::text || relforcerowsecurity::text FROM pg_class WHERE relname = 'vehicle' AND relnamespace = 'upgrade'::regnamespace"))
                .isEqualTo("truetrue");
    }

    @Test
    void identifiersCollidingIgnoringCaseFailV5ExplicitlyAndChangeNothing() throws Exception {
        flyway("collision", "4").migrate();
        sql("collision", """
                INSERT INTO vehicle (id, identifier, type, state, version) VALUES
                  ('00000000-0000-0000-0000-000000000011', 'WW-1', 'ELECTRIC_BIKE', 'AVAILABLE', 0),
                  ('00000000-0000-0000-0000-000000000012', 'ww-1', 'ELECTRIC_BIKE', 'AVAILABLE', 0)""");

        assertThatThrownBy(() -> flyway("collision", "latest").migrate()).isInstanceOf(FlywayException.class).hasMessageContaining("5");

        assertThat(scalar("collision", "SELECT count(*) FROM vehicle")).isEqualTo("2");
        assertThat(scalar("collision", "SELECT max(version)::text FROM flyway_schema_history WHERE success")).isEqualTo("4");
        assertThat(scalar("collision", "SELECT count(*) FROM pg_constraint WHERE conname = 'uq_vehicle_identifier' AND connamespace = 'collision'::regnamespace")).isEqualTo("1");
    }
}
