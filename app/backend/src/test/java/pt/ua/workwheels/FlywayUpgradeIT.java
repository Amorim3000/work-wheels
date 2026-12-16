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
 * Migration paths on their own PostgreSQL 18 (no Spring): clean boot, upgrade from the schema
 * before the I2 alignment (V4, rows already present), and the deliberate V5 failure when
 * identifiers collide ignoring case. Development databases that already applied V6 before V5
 * existed are not covered by Flyway and need {@code make reset}.
 */
class FlywayUpgradeIT {
    private static final PostgreSQLContainer POSTGRES =
            new PostgreSQLContainer("postgres:18-alpine");

    static {
        POSTGRES.start();
    }

    @AfterAll
    static void stop() {
        POSTGRES.stop();
    }

    private static Flyway flyway(String schema, String target) {
        return flywayAs(POSTGRES.getUsername(), POSTGRES.getPassword(), schema, target);
    }

    private static Flyway flywayAs(String user, String password, String schema, String target) {
        return Flyway.configure()
                .dataSource(POSTGRES.getJdbcUrl(), user, password)
                .schemas(schema)
                .defaultSchema(schema)
                .target(target)
                .load();
    }

    private static void sql(String schema, String statement) throws Exception {
        try (Connection c =
                        DriverManager.getConnection(
                                POSTGRES.getJdbcUrl(),
                                POSTGRES.getUsername(),
                                POSTGRES.getPassword());
                Statement s = c.createStatement()) {
            s.execute("SET search_path TO " + schema);
            s.execute(statement);
        }
    }

    private static String scalar(String schema, String query) throws Exception {
        try (Connection c =
                        DriverManager.getConnection(
                                POSTGRES.getJdbcUrl(),
                                POSTGRES.getUsername(),
                                POSTGRES.getPassword());
                Statement s = c.createStatement()) {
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
        assertThat(result.migrationsExecuted).isEqualTo(13);
    }

    @Test
    void tripAndLedgerMigrationCreatesTenantProtectedSharedTables() throws Exception {
        var result = flyway("trip_ledger", "latest").migrate();
        assertThat(result.success).isTrue();
        assertThat(scalar("trip_ledger", "SELECT relrowsecurity AND relforcerowsecurity FROM pg_class WHERE relname = 'trip'")).isEqualTo("true");
        assertThat(scalar("trip_ledger", "SELECT relrowsecurity AND relforcerowsecurity FROM pg_class WHERE relname = 'ledger_entry'")).isEqualTo("true");
        assertThat(scalar("trip_ledger", "SELECT count(*) FROM information_schema.columns WHERE table_name = 'trip' AND column_name IN ('actual_end','end_hub_id','full_hub_extension_at')")).isEqualTo("3");
        assertThat(scalar("trip_ledger", "SELECT count(*) FROM pg_indexes WHERE schemaname = 'trip_ledger' AND indexname = 'uq_ledger_trip_kind'")).isEqualTo("1");
    }

    @Test
    void ww35UpgradeBackFillsTheOpeningOfExistingTicketsWithoutInventingChangedValues()
            throws Exception {
        backFillUpgrade("history", POSTGRES.getUsername(), POSTGRES.getPassword());
    }

    /**
     * Review finding M1: FORCE row-level security applies to a schema owner that is not a
     * superuser. The same upgrade, run by such an owner, must back-fill every ticket (or fail),
     * never insert nothing silently.
     */
    @Test
    void ww35TheBackFillAlsoWorksWhenTheMigrationRoleIsNotASuperuser() throws Exception {
        String owner = "ww_owner";
        String password = "ww-owner-test-only";
        sql(
                "public",
                "CREATE ROLE "
                        + owner
                        + " LOGIN NOSUPERUSER NOBYPASSRLS PASSWORD '"
                        + password
                        + "'; CREATE SCHEMA history_owner AUTHORIZATION "
                        + owner);
        assertThat(
                        scalar(
                                "public",
                                "SELECT (rolsuper OR rolbypassrls)::text FROM pg_roles WHERE rolname = '"
                                        + owner
                                        + "'"))
                .isEqualTo("false");

        backFillUpgrade("history_owner", owner, password);
    }

    private void backFillUpgrade(String schema, String user, String password) throws Exception {
        flywayAs(user, password, schema, "9").migrate();
        sql(
                schema,
                """
                INSERT INTO vehicle (id, identifier, type, state, version) VALUES
                  ('00000000-0000-0000-0000-0000000000a1', 'WW-HIST-1', 'ELECTRIC_BIKE', 'MAINTENANCE', 0);
                INSERT INTO maintenance_ticket (id, vehicle_id, kind, priority, blocking, fault_category, description, status,
                  assignee_subject, created_at, deadline, created_by, version) VALUES
                  ('00000000-0000-0000-0000-0000000000b1', '00000000-0000-0000-0000-0000000000a1', 'REPAIR', 'P2', true,
                   'BRAKES', 'never changed', 'OPEN', NULL, '2026-12-01T09:00:00Z', '2026-12-02T09:00:00Z', 'ines.duarte', 0),
                  ('00000000-0000-0000-0000-0000000000b2', '00000000-0000-0000-0000-0000000000a1', 'REPAIR', 'P1', true,
                   'MOTOR', 'assigned and escalated', 'ASSIGNED', 'carlos.mendes', '2026-12-01T10:00:00Z',
                   '2026-12-01T14:00:00Z', 'ines.duarte', 2)\
                """);

        var result = flywayAs(user, password, schema, "latest").migrate();

        assertThat(result.success).isTrue();
        assertThat(result.migrationsExecuted).isEqualTo(3); // V10, V11, and V12
        assertThat(
                        scalar(
                                schema,
                                "SELECT string_agg(event_type || ':' || ticket_version || ':' || actor_subject || ':'"
                                        + " || coalesce(priority, '-') || ':' || coalesce(blocking::text, '-'), ',' ORDER BY occurred_at)"
                                        + " FROM ticket_event"))
                .as("one OPENED row each; initial values only for the ticket that never changed")
                .isEqualTo("OPENED:0:ines.duarte:P2:true,OPENED:0:ines.duarte:-:-");
    }

    @Test
    void upgradeFromTheSchemaBeforeAlignmentKeepsDataAndAppliesV5ToV12() throws Exception {
        flyway("upgrade", "4").migrate();
        sql(
                "upgrade",
                """
                INSERT INTO vehicle (id, identifier, type, state, version) VALUES
                  ('00000000-0000-0000-0000-000000000001', 'WW-OLD-1', 'ELECTRIC_BIKE', 'RESERVED', 3),
                  ('00000000-0000-0000-0000-000000000002', 'WW-OLD-2', 'CARGO_BIKE', 'MAINTENANCE', 0);
                INSERT INTO vehicle_attribute VALUES ('00000000-0000-0000-0000-000000000001', 'model', 'Old');
                INSERT INTO membership (subject, role) VALUES ('sub-1', 'FLEET_MANAGER');
                INSERT INTO organization (id, name, kind) VALUES
                  ('00000000-0000-0000-0000-0000000000c1', 'Client With General', 'CLIENT'),
                  ('00000000-0000-0000-0000-0000000000c2', 'Client Without General', 'CLIENT');
                INSERT INTO department (id, organization_id, name) VALUES
                  ('00000000-0000-0000-0000-0000000000d1', '00000000-0000-0000-0000-0000000000c1', 'Zeta'),
                  ('00000000-0000-0000-0000-0000000000d2', '00000000-0000-0000-0000-0000000000c1', 'General'),
                  ('00000000-0000-0000-0000-0000000000d3', '00000000-0000-0000-0000-0000000000c2', 'Beta'),
                  ('00000000-0000-0000-0000-0000000000d4', '00000000-0000-0000-0000-0000000000c2', 'Alpha')\
                """);

        var result = flyway("upgrade", "latest").migrate();

        assertThat(result.success).isTrue();
        assertThat(result.migrationsExecuted).isEqualTo(8); // V5 to V12
        assertThat(scalar("upgrade", "SELECT count(*) FROM vehicle WHERE active")).isEqualTo("0");
        assertThat(
                        scalar(
                                "upgrade",
                                "SELECT state || ':' || version FROM vehicle WHERE identifier = 'WW-OLD-1'"))
                .isEqualTo("RESERVED:3");
        assertThat(scalar("upgrade", "SELECT state FROM vehicle WHERE identifier = 'WW-OLD-2'"))
                .isEqualTo("MAINTENANCE");
        assertThat(scalar("upgrade", "SELECT count(*) FROM vehicle_attribute")).isEqualTo("1");
        assertThat(scalar("upgrade", "SELECT role FROM membership WHERE subject = 'sub-1'"))
                .isEqualTo("FLEET_MANAGER");
        assertThat(
                        scalar(
                                "upgrade",
                                "SELECT count(*) FROM pg_indexes WHERE schemaname = 'upgrade' AND indexname = 'uq_vehicle_identifier_ci'"))
                .isEqualTo("1");
        assertThat(
                        scalar(
                                "upgrade",
                                "SELECT relrowsecurity::text || relforcerowsecurity::text FROM pg_class WHERE relname = 'vehicle' AND relnamespace = 'upgrade'::regnamespace"))
                .isEqualTo("truetrue");
        // V8: exactly one default department per organization, chosen by rule rather than by UUID
        // order.
        String defaultOf =
                "SELECT name FROM department WHERE is_default AND organization_id = '%s'";
        assertThat(scalar("upgrade", defaultOf.formatted("bf1e5b18-4b4e-42df-874e-899838608531")))
                .isEqualTo("Fleet Operations");
        assertThat(scalar("upgrade", defaultOf.formatted("00000000-0000-0000-0000-0000000000c1")))
                .isEqualTo("General");
        assertThat(scalar("upgrade", defaultOf.formatted("00000000-0000-0000-0000-0000000000c2")))
                .isEqualTo("Alpha");
        assertThat(scalar("upgrade", "SELECT count(*) FROM department WHERE is_default"))
                .isEqualTo("3");
    }

    @Test
    void identifiersCollidingIgnoringCaseFailV5ExplicitlyAndChangeNothing() throws Exception {
        flyway("collision", "4").migrate();
        sql(
                "collision",
                """
                INSERT INTO vehicle (id, identifier, type, state, version) VALUES
                  ('00000000-0000-0000-0000-000000000011', 'WW-1', 'ELECTRIC_BIKE', 'AVAILABLE', 0),
                  ('00000000-0000-0000-0000-000000000012', 'ww-1', 'ELECTRIC_BIKE', 'AVAILABLE', 0)\
                """);

        assertThatThrownBy(() -> flyway("collision", "latest").migrate())
                .isInstanceOf(FlywayException.class)
                .hasMessageContaining("5");

        assertThat(scalar("collision", "SELECT count(*) FROM vehicle")).isEqualTo("2");
        assertThat(
                        scalar(
                                "collision",
                                "SELECT max(version)::text FROM flyway_schema_history WHERE success"))
                .isEqualTo("4");
        assertThat(
                        scalar(
                                "collision",
                                "SELECT count(*) FROM pg_constraint WHERE conname = 'uq_vehicle_identifier' AND connamespace = 'collision'::regnamespace"))
                .isEqualTo("1");
    }

    @Test
    void upgradeToV12KeepsVehiclesAtNoHubAndGivesEveryOrganizationTheDefaultMargin()
            throws Exception {
        flyway("hubs_upgrade", "8").migrate();
        sql(
                "hubs_upgrade",
                """
                INSERT INTO organization (id, name, kind) VALUES
                  ('00000000-0000-0000-0000-0000000000e1', 'Client Before Hubs', 'CLIENT');
                INSERT INTO vehicle (id, identifier, type, state, version, active, organization_id) VALUES
                  ('00000000-0000-0000-0000-000000000021', 'WW-PRE-HUB', 'ELECTRIC_BIKE', 'IN_USE', 2, true,
                   '00000000-0000-0000-0000-0000000000e1')\
                """);

        var result = flyway("hubs_upgrade", "latest").migrate();

        assertThat(result.success).isTrue();
        assertThat(result.migrationsExecuted).isEqualTo(4); // V9 to V12
        assertThat(
                        scalar(
                                "hubs_upgrade",
                                "SELECT coalesce(current_hub_id::text, 'none') || ':' || state || ':' || version FROM vehicle"))
                .isEqualTo("none:IN_USE:2");
        assertThat(scalar("hubs_upgrade", "SELECT DISTINCT hub_margin::text FROM organization"))
                .isEqualTo("0.75");
        assertThat(
                        scalar(
                                "hubs_upgrade",
                                "SELECT relrowsecurity::text || relforcerowsecurity::text FROM pg_class WHERE relname = 'hub' AND relnamespace = 'hubs_upgrade'::regnamespace"))
                .isEqualTo("truetrue");
        // I3: an unallocated vehicle can never be at a hub, and a hub of another organization is
        // refused.
        sql(
                "hubs_upgrade",
                """
                INSERT INTO organization (id, name, kind) VALUES
                  ('00000000-0000-0000-0000-0000000000e2', 'Other Client', 'CLIENT');
                INSERT INTO hub (id, organization_id, name, location, latitude, longitude, physical_capacity) VALUES
                  ('00000000-0000-0000-0000-0000000000f2', '00000000-0000-0000-0000-0000000000e2', 'H', 'L', 0, 0, 5)\
                """);
        assertThatThrownBy(() ->
                        sql(
                                "hubs_upgrade",
                                "UPDATE vehicle SET current_hub_id = '00000000-0000-0000-0000-0000000000f2'"))
                .hasMessageContaining("fk_vehicle_current_hub");
        assertThatThrownBy(() ->
                        sql(
                                "hubs_upgrade",
                                "UPDATE vehicle SET organization_id = NULL, current_hub_id = '00000000-0000-0000-0000-0000000000f2'"))
                .hasMessageContaining("ck_vehicle_hub_requires_allocation");
        // I4 backstop.
        assertThatThrownBy(() ->
                        sql(
                                "hubs_upgrade",
                                "UPDATE hub SET rule_capacity = 6 WHERE id = '00000000-0000-0000-0000-0000000000f2'"))
                .hasMessageContaining("ck_hub_rule_capacity");
    }
}
