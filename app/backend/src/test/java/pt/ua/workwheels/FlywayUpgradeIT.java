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
import pt.ua.workwheels.organization.api.RuleDefaults;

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

    private static final String BASELINES =
            "SELECT string_agg(to_state || '/' || to_active || '/' || vehicle_version || ':' || actor_kind, ','"
                    + " ORDER BY vehicle_id) FROM vehicle_lifecycle_change WHERE cause = 'BASELINE' AND from_state IS NULL";

    private static Flyway flywayAs(String user, String password, String schema, String target) {
        return Flyway.configure()
                .dataSource(POSTGRES.getJdbcUrl(), user, password)
                .schemas(schema)
                .defaultSchema(schema)
                .target(target)
                .load();
    }

    /**
     * Flyway as a schema owner that is not a superuser: row-level security then applies to the
     * migration as it does in the deployment (V7 FORCEs it on the owner), unlike the container's
     * superuser, which bypasses it.
     */
    private static Flyway flywayAsOwner(String schema, String target) throws Exception {
        sql(
                "public",
                """
                DO $$ BEGIN
                  IF NOT EXISTS (SELECT FROM pg_roles WHERE rolname = 'ww_owner') THEN
                    CREATE ROLE ww_owner LOGIN NOSUPERUSER NOBYPASSRLS PASSWORD 'owner';
                  END IF;
                END $$;
                GRANT CREATE ON DATABASE test TO ww_owner\
                """);
        return Flyway.configure()
                .dataSource(POSTGRES.getJdbcUrl(), "ww_owner", "owner")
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
        assertThat(result.migrationsExecuted).isEqualTo(30);
    }

    @Test
    void gpsMigrationUpgradesTheIntegratedV26Schema() throws Exception {
        assertThat(flyway("gps_upgrade", "26").migrate().migrationsExecuted).isEqualTo(26);
        var result = flyway("gps_upgrade", "latest").migrate();
        assertThat(result.success).isTrue();
        assertThat(result.migrationsExecuted).isEqualTo(4); // V27 to V30
        assertThat(
                        scalar(
                                "gps_upgrade",
                                "SELECT count(*) FROM information_schema.columns WHERE table_schema = 'gps_upgrade' AND table_name = 'vehicle_telemetry_state' AND column_name IN ('latitude', 'longitude', 'position_since')"))
                .isEqualTo("3");
    }

    /** WW-118: S on the trip, the recovery ticket's trip, and one deposit outcome per trip. */
    @Test
    void overdueRecoveryMigrationUpgradesTheV27Schema() throws Exception {
        assertThat(flyway("recovery_upgrade", "27").migrate().migrationsExecuted).isEqualTo(27);
        var result = flyway("recovery_upgrade", "latest").migrate();
        assertThat(result.success).isTrue();
        assertThat(
                        scalar(
                                "recovery_upgrade",
                                "SELECT count(*) FROM pg_indexes WHERE schemaname = 'recovery_upgrade' AND indexname IN ('uq_ticket_recovery_trip', 'uq_ledger_deposit_outcome')"))
                .isEqualTo("2");
        assertThat(
                        scalar(
                                "recovery_upgrade",
                                "SELECT count(*) FROM information_schema.columns WHERE table_schema = 'recovery_upgrade' AND ((table_name = 'trip' AND column_name = 'overtime_stopped_at') OR (table_name = 'maintenance_ticket' AND column_name = 'trip_id'))"))
                .isEqualTo("2");
    }

    /** WW-90 (ADR 0013): existing organizations get the 90 % availability target by default. */
    @Test
    void availabilityTargetMigrationDefaultsExistingRulesToNinetyPercent() throws Exception {
        assertThat(flyway("target_upgrade", "27").migrate().migrationsExecuted).isEqualTo(27);
        var result = flyway("target_upgrade", "latest").migrate();
        assertThat(result.success).isTrue();
        assertThat(scalar("target_upgrade", "SELECT column_default FROM information_schema.columns WHERE table_schema = 'target_upgrade' AND table_name = 'use_rules' AND column_name = 'availability_target_percent'"))
                .isEqualTo("90");
    }

    /** WW-28 AC6: one alert per vehicle, kind and reading; a dismissal names who dismissed it. */
    @Test
    void telemetryAlertMigrationUpgradesTheV27Schema() throws Exception {
        assertThat(flyway("alert_upgrade", "27").migrate().migrationsExecuted).isEqualTo(27);
        var result = flyway("alert_upgrade", "latest").migrate();
        assertThat(result.success).isTrue();
        assertThat(scalar("alert_upgrade", "SELECT count(*) FROM pg_constraint c JOIN pg_namespace n ON n.oid = c.connamespace WHERE n.nspname = 'alert_upgrade' AND c.conname IN ('uq_telemetry_alert_reading', 'ck_telemetry_alert_dismissal')"))
                .isEqualTo("2");
    }

    @Test
    void tripAndLedgerMigrationCreatesTenantProtectedSharedTables() throws Exception {
        var result = flyway("trip_ledger", "latest").migrate();
        assertThat(result.success).isTrue();
        assertThat(
                        scalar(
                                "trip_ledger",
                                "SELECT relrowsecurity AND relforcerowsecurity FROM pg_class WHERE relname = 'trip'"))
                .isEqualTo("t");
        assertThat(
                        scalar(
                                "trip_ledger",
                                "SELECT relrowsecurity AND relforcerowsecurity FROM pg_class WHERE relname = 'ledger_entry'"))
                .isEqualTo("t");
        assertThat(
                        scalar(
                                "trip_ledger",
                                "SELECT count(*) FROM information_schema.columns WHERE table_schema = 'trip_ledger' AND table_name = 'trip' AND column_name IN ('actual_end','end_hub_id','full_hub_extension_at')"))
                .isEqualTo("3");
        assertThat(
                        scalar(
                                "trip_ledger",
                                "SELECT count(*) FROM pg_indexes WHERE schemaname = 'trip_ledger' AND indexname = 'uq_ledger_trip_kind'"))
                .isEqualTo("1");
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
        String owner = "ww_owner_hist";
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
        assertThat(result.migrationsExecuted).isEqualTo(21); // V10 to V30
        assertThat(
                        scalar(
                                schema,
                                "SELECT string_agg(event_type || ':' || ticket_version || ':' || actor_subject || ':'"
                                        + " || coalesce(priority, '-') || ':' || coalesce(blocking::text, '-'), ',' ORDER BY occurred_at)"
                                        + " FROM ticket_event"))
                .as("one OPENED row each; initial values only for the ticket that never changed")
                .isEqualTo("OPENED:0:ines.duarte:P2:true,OPENED:0:ines.duarte:-:-");
        // V19 (WW-91): the back-fill also sees the vehicles under a non-superuser owner.
        assertThat(scalar(schema, BASELINES)).isEqualTo("MAINTENANCE/false/0:SYSTEM");
    }

    @Test
    void upgradeFromTheSchemaBeforeAlignmentKeepsDataAndAppliesV5ToV27() throws Exception {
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
        assertThat(result.migrationsExecuted).isEqualTo(26); // V5 to V30
        assertThat(scalar("upgrade", "SELECT count(*) FROM vehicle WHERE active")).isEqualTo("0");
        assertThat(
                        scalar(
                                "upgrade",
                                "SELECT state || ':' || version FROM vehicle WHERE identifier = 'WW-OLD-1'"))
                .isEqualTo("RESERVED:3");
        assertThat(scalar("upgrade", "SELECT state FROM vehicle WHERE identifier = 'WW-OLD-2'"))
                .isEqualTo("MAINTENANCE");
        assertThat(scalar("upgrade", "SELECT count(*) FROM vehicle_attribute")).isEqualTo("1");
        // V19 (WW-91): one BASELINE per vehicle with its values at the upgrade, no invented past.
        assertThat(scalar("upgrade", BASELINES))
                .isEqualTo("RESERVED/false/3:SYSTEM,MAINTENANCE/false/0:SYSTEM");
        assertThat(
                        scalar(
                                "upgrade",
                                "SELECT relrowsecurity::text || relforcerowsecurity::text FROM pg_class WHERE relname = 'vehicle_lifecycle_change' AND relnamespace = 'upgrade'::regnamespace"))
                .isEqualTo("truetrue");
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

    /**
     * WW-33 (V20): existing vehicles and relocation tickets opened before it are kept as they are:
     * no vehicle is in transit, no route is invented, and the transit rules hold from then on.
     */
    @Test
    void upgradeToV20KeepsVehiclesAndOldRelocationTicketsAndAddsTheTransitRules() throws Exception {
        flyway("relocation_upgrade", "19").migrate();
        sql(
                "relocation_upgrade",
                """
                INSERT INTO organization (id, name, kind) VALUES
                  ('00000000-0000-0000-0000-0000000000a9', 'Client Before Relocations', 'CLIENT');
                INSERT INTO hub (id, organization_id, name, location, latitude, longitude, physical_capacity) VALUES
                  ('00000000-0000-0000-0000-0000000000f9', '00000000-0000-0000-0000-0000000000a9', 'H', 'L', 0, 0, 5);
                INSERT INTO vehicle (id, identifier, type, state, version, active, organization_id, current_hub_id) VALUES
                  ('00000000-0000-0000-0000-000000000091', 'WW-PRE-RELOC', 'ELECTRIC_BIKE', 'AVAILABLE', 4, true,
                   '00000000-0000-0000-0000-0000000000a9', '00000000-0000-0000-0000-0000000000f9');
                INSERT INTO maintenance_ticket (id, vehicle_id, organization_id, kind, priority, blocking, fault_category,
                  description, status, created_at, deadline, created_by) VALUES
                  ('00000000-0000-0000-0000-0000000000b9', '00000000-0000-0000-0000-000000000091',
                   '00000000-0000-0000-0000-0000000000a9', 'RELOCATION', 'P3', false, 'RELOCATION', 'old', 'OPEN',
                   '2026-12-01T09:00:00Z', '2026-12-08T09:00:00Z', 'ines.duarte')\
                """);

        var result = flyway("relocation_upgrade", "latest").migrate();

        assertThat(result.success).isTrue();
        assertThat(result.migrationsExecuted).isEqualTo(11); // V20 to V30
        assertThat(
                        scalar(
                                "relocation_upgrade",
                                "SELECT state || ':' || version || ':' || (current_hub_id IS NOT NULL)::text"
                                        + " || ':' || (relocating_to_hub_id IS NULL)::text FROM vehicle"))
                .isEqualTo("AVAILABLE:4:true:true");
        assertThat(scalar("relocation_upgrade", "SELECT count(*) FROM relocation_route"))
                .isEqualTo("0");
        assertThat(
                        scalar(
                                "relocation_upgrade",
                                "SELECT relrowsecurity::text || relforcerowsecurity::text FROM pg_class WHERE relname = 'relocation_route' AND relnamespace = 'relocation_upgrade'::regnamespace"))
                .isEqualTo("truetrue");
        // In transit means at no hub.
        assertThatThrownBy(() ->
                        sql(
                                "relocation_upgrade",
                                "UPDATE vehicle SET relocating_to_hub_id = current_hub_id"))
                .hasMessageContaining("ck_vehicle_transit");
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

        var result = flyway("hubs_upgrade", "12").migrate();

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

    @Test
    void upgradeToV13BackfillsEveryDepartmentQuotaWithItsOrganizationsAllocatedVehicles()
            throws Exception {
        // WW-23 foundation (XD-07): quota = F at migration time, read across organizations even
        // though V7 forces row-level security on the owner that runs the migration.
        flywayAsOwner("quota_upgrade", "12").migrate();
        String ownerSql =
                """
                SET app.cross_organization = 'on';
                INSERT INTO organization (id, name, kind) VALUES
                  ('00000000-0000-0000-0000-0000000000c1', 'Client With Vehicles', 'CLIENT'),
                  ('00000000-0000-0000-0000-0000000000c2', 'Client Without Vehicles', 'CLIENT');
                INSERT INTO department (id, organization_id, name, is_default) VALUES
                  ('00000000-0000-0000-0000-0000000000d1', '00000000-0000-0000-0000-0000000000c1', 'General', true),
                  ('00000000-0000-0000-0000-0000000000d2', '00000000-0000-0000-0000-0000000000c1', 'Cardiology', false),
                  ('00000000-0000-0000-0000-0000000000d3', '00000000-0000-0000-0000-0000000000c2', 'General', true);
                INSERT INTO vehicle (id, identifier, type, state, version, active, organization_id) VALUES
                  ('00000000-0000-0000-0000-000000000031', 'WW-Q-1', 'ELECTRIC_BIKE', 'AVAILABLE', 0, false, '00000000-0000-0000-0000-0000000000c1'),
                  ('00000000-0000-0000-0000-000000000032', 'WW-Q-2', 'CARGO_BIKE', 'RETIRED', 0, false, '00000000-0000-0000-0000-0000000000c1'),
                  ('00000000-0000-0000-0000-000000000033', 'WW-Q-3', 'ELECTRIC_BIKE', 'AVAILABLE', 0, false, NULL)\
                """;
        try (Connection c =
                        DriverManager.getConnection(POSTGRES.getJdbcUrl(), "ww_owner", "owner");
                Statement st = c.createStatement()) {
            st.execute("SET search_path TO quota_upgrade");
            st.execute(ownerSql);
        }

        var result = flywayAsOwner("quota_upgrade", "13").migrate();
        // (V14, V15 and V16 are checked on their own below.)

        assertThat(result.success).isTrue();
        assertThat(
                        scalar(
                                "quota_upgrade",
                                "SELECT string_agg(name || '=' || quota, ',' ORDER BY id) FROM department WHERE organization_id IN ('00000000-0000-0000-0000-0000000000c1', '00000000-0000-0000-0000-0000000000c2')"))
                .isEqualTo("General=2,Cardiology=2,General=0");
        assertThat(
                        scalar(
                                "quota_upgrade",
                                "SELECT is_nullable FROM information_schema.columns WHERE table_schema = 'quota_upgrade' AND table_name = 'department' AND column_name = 'quota'"))
                .isEqualTo("NO");
        assertThatThrownBy(() ->
                        sql(
                                "quota_upgrade",
                                "UPDATE department SET quota = -1 WHERE id = '00000000-0000-0000-0000-0000000000d1'"))
                .hasMessageContaining("ck_department_quota");
    }

    @Test
    void
            upgradeToV14GivesEveryClientOrganizationTheTable31RulesAndTiesRestrictionsToTheirOrganization()
                    throws Exception {
        // WW-23 T007/T008: use_rules backfilled with the RuleDefaults values for client
        // organizations only, row-level security forced on both new tables, and the composite key
        // that keeps a restriction inside its department's organization (finding F-02).
        flywayAsOwner("rules_upgrade", "13").migrate();
        String ownerSql =
                """
                SET app.cross_organization = 'on';
                INSERT INTO organization (id, name, kind) VALUES
                  ('00000000-0000-0000-0000-0000000000a1', 'Client A', 'CLIENT'),
                  ('00000000-0000-0000-0000-0000000000b1', 'Client B', 'CLIENT');
                INSERT INTO department (id, organization_id, name, is_default, quota) VALUES
                  ('00000000-0000-0000-0000-0000000000a2', '00000000-0000-0000-0000-0000000000a1', 'General', true, 0),
                  ('00000000-0000-0000-0000-0000000000b2', '00000000-0000-0000-0000-0000000000b1', 'General', true, 0)\
                """;
        try (Connection c =
                        DriverManager.getConnection(POSTGRES.getJdbcUrl(), "ww_owner", "owner");
                Statement st = c.createStatement()) {
            st.execute("SET search_path TO rules_upgrade");
            st.execute(ownerSql);
        }

        var result = flywayAsOwner("rules_upgrade", "14").migrate();

        assertThat(result.success).isTrue();
        String expected =
                RuleDefaults.MAX_DURATION.toMinutes()
                        + "/"
                        + RuleDefaults.MIN_BATTERY_PERCENT
                        + "/"
                        + RuleDefaults.TURNAROUND.toMinutes()
                        + "/"
                        + RuleDefaults.NO_SHOW.toMinutes()
                        + "/0";
        assertThat(
                        scalar(
                                "rules_upgrade",
                                "SELECT string_agg(DISTINCT max_duration_minutes || '/' || min_battery_percent || '/' || turnaround_minutes || '/' || no_show_minutes || '/' || version, ',') FROM use_rules"))
                .isEqualTo(expected);
        assertThat(
                        scalar(
                                "rules_upgrade",
                                "SELECT count(*) FROM use_rules u JOIN organization o ON o.id = u.organization_id WHERE o.kind = 'CLIENT'"))
                .isEqualTo("2");
        assertThat(
                        scalar(
                                "rules_upgrade",
                                "SELECT count(*) FROM use_rules u JOIN organization o ON o.id = u.organization_id WHERE o.kind = 'OPERATOR'"))
                .as("the operator organization does not book: no rules row")
                .isEqualTo("0");
        assertThat(
                        scalar(
                                "rules_upgrade",
                                "SELECT string_agg(relname || ':' || relrowsecurity || relforcerowsecurity, ',' ORDER BY relname) FROM pg_class WHERE relname IN ('use_rules', 'department_vehicle_type_restriction') AND relnamespace = 'rules_upgrade'::regnamespace"))
                .isEqualTo("department_vehicle_type_restriction:truetrue,use_rules:truetrue");
        // F-02: a restriction claiming organization A for B's department is refused by the key.
        assertThatThrownBy(() ->
                        sql(
                                "rules_upgrade",
                                "INSERT INTO department_vehicle_type_restriction VALUES ('00000000-0000-0000-0000-0000000000b2', '00000000-0000-0000-0000-0000000000a1', 'CARGO_BIKE')"))
                .hasMessageContaining("fk_restriction_department");
        sql(
                "rules_upgrade",
                "INSERT INTO department_vehicle_type_restriction VALUES ('00000000-0000-0000-0000-0000000000a2', '00000000-0000-0000-0000-0000000000a1', 'CARGO_BIKE')");
        assertThatThrownBy(() ->
                        sql(
                                "rules_upgrade",
                                "UPDATE use_rules SET min_battery_percent = 101 WHERE organization_id = '00000000-0000-0000-0000-0000000000a1'"))
                .hasMessageContaining("ck_use_rules_min_battery");
    }

    @Test
    void upgradeToV15GivesEverySubjectWithAMembershipOneActiveAccount() throws Exception {
        // WW-86 foundation: backfill from the distinct membership subjects, as the owner (RLS
        // applies to it, XD-20), and from then on no membership without its account.
        flywayAsOwner("account_upgrade", "14").migrate();
        try (Connection c =
                        DriverManager.getConnection(POSTGRES.getJdbcUrl(), "ww_owner", "owner");
                Statement st = c.createStatement()) {
            st.execute("SET search_path TO account_upgrade");
            st.execute(
                    """
                    INSERT INTO membership (subject, role) VALUES ('sub-admin', 'ADMIN'), ('sub-admin', 'FLEET_MANAGER'),
                      ('sub-cm', 'CLIENT_MANAGER')\
                    """);
        }

        var result = flywayAsOwner("account_upgrade", "15").migrate();

        assertThat(result.success).isTrue();
        assertThat(
                        scalar(
                                "account_upgrade",
                                "SELECT string_agg(subject || ':' || status || ':' || idp_sync, ',' ORDER BY subject) FROM account"))
                .isEqualTo("sub-admin:ACTIVE:NONE,sub-cm:ACTIVE:NONE");
        assertThatThrownBy(() ->
                        sql(
                                "account_upgrade",
                                "INSERT INTO membership (subject, role) VALUES ('no-account', 'ADMIN')"))
                .hasMessageContaining("fk_membership_account");
        assertThatThrownBy(() ->
                        sql(
                                "account_upgrade",
                                "UPDATE account SET status = 'DEACTIVATED' WHERE subject = 'sub-cm'"))
                .hasMessageContaining("ck_account_deactivation");
    }

    @Test
    void v16PutsTheFourOrganizationTablesUnderForcedRowLevelSecurity() throws Exception {
        // WW-22 (FR-014, XD-16): ENABLE and FORCE on each table, so the owner is filtered too.
        flyway("org_rls", "16").migrate();
        assertThat(
                        scalar(
                                "org_rls",
                                "SELECT string_agg(relname || ':' || relrowsecurity || relforcerowsecurity, ',' ORDER BY relname) FROM pg_class WHERE relnamespace = 'org_rls'::regnamespace AND relname IN ('organization', 'department', 'membership', 'invitation')"))
                .isEqualTo(
                        "department:truetrue,invitation:truetrue,membership:truetrue,organization:truetrue");
    }

    @Test
    void v16RefusesDepartmentNamesThatDifferOnlyByCaseAndChangesNothing() throws Exception {
        // DEC-14: the case-insensitive unique index cannot be built over existing case-only
        // duplicates; the migration says so explicitly instead of failing on an index name.
        flyway("dept_case", "15").migrate();
        sql(
                "dept_case",
                """
                INSERT INTO organization (id, name, kind) VALUES ('00000000-0000-0000-0000-0000000000a9', 'Case Client', 'CLIENT');
                INSERT INTO department (id, organization_id, name, quota) VALUES
                  ('00000000-0000-0000-0000-0000000000b1', '00000000-0000-0000-0000-0000000000a9', 'Cardiology', 0),
                  ('00000000-0000-0000-0000-0000000000b2', '00000000-0000-0000-0000-0000000000a9', 'cardiology', 0)\
                """);
        assertThatThrownBy(() -> flyway("dept_case", "latest").migrate())
                .hasMessageContaining("differing only by case");
        assertThat(
                        scalar(
                                "dept_case",
                                "SELECT relrowsecurity::text FROM pg_class WHERE relname = 'department' AND relnamespace = 'dept_case'::regnamespace"))
                .isEqualTo("false");
    }

    private static void asOwner(String schema, String statement) throws Exception {
        try (Connection c =
                        DriverManager.getConnection(POSTGRES.getJdbcUrl(), "ww_owner", "owner");
                Statement st = c.createStatement()) {
            st.execute("SET search_path TO " + schema);
            st.execute("SET app.cross_organization = 'on'");
            st.execute(statement);
        }
    }

    private static final String V17_DATA =
            """
            INSERT INTO organization (id, name, kind) VALUES ('00000000-0000-0000-0000-0000000000e1', 'V17 Client', 'CLIENT');
            INSERT INTO department (id, organization_id, name, quota) VALUES
              ('00000000-0000-0000-0000-0000000000f1', '00000000-0000-0000-0000-0000000000e1', 'General', 0);
            INSERT INTO account (subject) VALUES ('sub-fm-admin'), ('sub-employee');
            INSERT INTO membership (subject, role, organization_id, department_id) VALUES
              ('sub-fm-admin', 'FLEET_MANAGER', 'bf1e5b18-4b4e-42df-874e-899838608531', 'b9d0a4dd-3527-4fdd-88e9-9291c503a0f1'),
              ('sub-fm-admin', 'ADMIN', NULL, NULL),
              ('sub-employee', 'EMPLOYEE', '00000000-0000-0000-0000-0000000000e1', '00000000-0000-0000-0000-0000000000f1')\
            """;

    @Test
    void upgradeToV17GivesEveryAccountItsOrganizationAndAdminFlag() throws Exception {
        // WW-22 follow-up: backfilled as the owner under RLS (XD-20), then enforced on every write.
        flywayAsOwner("acct_org", "16").migrate();
        asOwner("acct_org", V17_DATA);

        assertThat(flywayAsOwner("acct_org", "17").migrate().success).isTrue();

        assertThat(
                        scalar(
                                "acct_org",
                                "SELECT string_agg(subject || ':' || coalesce(organization_id::text, '-') || ':' || holds_admin, ',' ORDER BY subject) FROM account"))
                .isEqualTo(
                        "sub-employee:00000000-0000-0000-0000-0000000000e1:false,"
                                + "sub-fm-admin:bf1e5b18-4b4e-42df-874e-899838608531:true");
        assertThatThrownBy(() ->
                        asOwner(
                                "acct_org",
                                "INSERT INTO membership (subject, role, organization_id, department_id) VALUES ('sub-employee', 'CLIENT_MANAGER', 'bf1e5b18-4b4e-42df-874e-899838608531', 'b9d0a4dd-3527-4fdd-88e9-9291c503a0f1')"))
                .hasMessageContaining("does not belong");
    }

    @Test
    void v17RefusesAnAccountInTwoOrganizationsAndChangesNothing() throws Exception {
        flywayAsOwner("acct_two", "16").migrate();
        asOwner("acct_two", V17_DATA);
        asOwner(
                "acct_two",
                """
                INSERT INTO organization (id, name, kind) VALUES ('00000000-0000-0000-0000-0000000000e2', 'V17 Other', 'CLIENT');
                INSERT INTO membership (subject, role, organization_id) VALUES ('sub-employee', 'CLIENT_MANAGER', '00000000-0000-0000-0000-0000000000e2')\
                """);

        assertThatThrownBy(() -> flywayAsOwner("acct_two", "17").migrate())
                .hasMessageContaining("two organizations");
        assertThat(
                        scalar(
                                "acct_two",
                                "SELECT count(*) FROM information_schema.columns WHERE table_schema = 'acct_two' AND table_name = 'account' AND column_name = 'holds_admin'"))
                .isEqualTo("0");
    }

    @Test
    void upgradeToV18FillsTheEmailOfAcceptedInvitationsOnly() throws Exception {
        // WW-86, Q16 proposal A: the only verified e-mail stored before this story is the one of
        // the invitation the account accepted; nothing else is invented, a known e-mail is kept.
        flywayAsOwner("acct_email", "17").migrate();
        asOwner(
                "acct_email",
                """
                INSERT INTO organization (id, name, kind) VALUES ('00000000-0000-0000-0000-0000000000e1', 'V18 Client', 'CLIENT');
                INSERT INTO account (subject) VALUES ('sub-accepted'), ('sub-never-invited');
                INSERT INTO account (subject, email) VALUES ('sub-known', 'known@example.test');
                INSERT INTO invitation (id, authentik_invitation, email, role, organization_id, invited_by, status, expires_at, accepted_subject, created_at) VALUES
                  ('00000000-0000-0000-0000-0000000001a1', '00000000-0000-0000-0000-0000000001a1', 'old@example.test', 'EMPLOYEE', '00000000-0000-0000-0000-0000000000e1', 'x', 'ACCEPTED', now(), 'sub-accepted', now() - interval '2 days'),
                  ('00000000-0000-0000-0000-0000000001a2', '00000000-0000-0000-0000-0000000001a2', 'new@example.test', 'EMPLOYEE', '00000000-0000-0000-0000-0000000000e1', 'x', 'ACCEPTED', now(), 'sub-accepted', now() - interval '1 day'),
                  ('00000000-0000-0000-0000-0000000001a3', '00000000-0000-0000-0000-0000000001a3', 'other@example.test', 'EMPLOYEE', '00000000-0000-0000-0000-0000000000e1', 'x', 'ACCEPTED', now(), 'sub-known', now()),
                  ('00000000-0000-0000-0000-0000000001a4', '00000000-0000-0000-0000-0000000001a4', 'pending@example.test', 'EMPLOYEE', '00000000-0000-0000-0000-0000000000e1', 'x', 'PENDING', now(), NULL, now())\
                """);

        assertThat(flywayAsOwner("acct_email", "18").migrate().success).isTrue();

        assertThat(
                        scalar(
                                "acct_email",
                                "SELECT string_agg(subject || ':' || coalesce(email, '-'), ',' ORDER BY subject) FROM account"))
                .isEqualTo(
                        "sub-accepted:new@example.test,sub-known:known@example.test,sub-never-invited:-");
    }
}
