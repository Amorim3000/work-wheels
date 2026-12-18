package pt.ua.workwheels.seed;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;
import pt.ua.workwheels.organization.api.TenantContext;
import pt.ua.workwheels.support.PostgresTestConfiguration;
import pt.ua.workwheels.support.TestJwtConfiguration;

/**
 * Loading twice against real PostgreSQL leaves the same rows (idempotency), and the loader runs on
 * startup when enabled.
 */
@SpringBootTest(properties = "work-wheels.seed.synthetic.enabled=true")
@Import({PostgresTestConfiguration.class, TestJwtConfiguration.class})
class SyntheticDataLoaderIT {
    @Autowired private SyntheticDataLoader loader;
    @Autowired private JdbcClient jdbc;
    @Autowired private TransactionTemplate tx;
    @Autowired private pt.ua.workwheels.fleet.api.FleetApi fleet;
    @Autowired private pt.ua.workwheels.fleet.application.VehicleService vehicles;
    @Autowired private pt.ua.workwheels.fleet.application.VehicleAllocationService allocation;

    /**
     * The vehicle table is under row-level security (ADR 0016): direct SQL needs the explicit
     * system scope inside a transaction.
     */
    private <T> T system(Supplier<T> work) {
        return TenantContext.system(() -> tx.execute(status -> work.get()));
    }

    private long count(String sql) {
        return system(() -> jdbc.sql(sql).query(Long.class).single());
    }

    @Test
    void runningTwiceKeepsTheSameRowCounts() {
        loader.load();
        long orgs = count("SELECT count(*) FROM organization");
        long depts = count("SELECT count(*) FROM department");
        long vehicles = count("SELECT count(*) FROM vehicle");
        long attributes = count("SELECT count(*) FROM vehicle_attribute");

        loader.load();

        assertThat(count("SELECT count(*) FROM organization")).isEqualTo(orgs);
        assertThat(count("SELECT count(*) FROM department")).isEqualTo(depts);
        assertThat(count("SELECT count(*) FROM vehicle")).isEqualTo(vehicles);
        assertThat(count("SELECT count(*) FROM vehicle_attribute")).isEqualTo(attributes);
        assertThat(count("SELECT count(*) FROM vehicle WHERE identifier LIKE 'bike-%'"))
                .isGreaterThanOrEqualTo(SyntheticDataset.VEHICLE_COUNT);
        assertThat(
                        count(
                                "SELECT count(*) FROM organization WHERE id IN ('bf1e5b18-4b4e-42df-874e-899838608531','c5a995de-49f9-4541-9e48-57186f68e851','7d2f4c9e-5b1a-4f6e-9c3d-1e8a0b7c4d22')"))
                .isEqualTo(3);
        assertThat(
                        count(
                                "SELECT count(*) FROM department WHERE organization_id IN (SELECT id FROM organization WHERE name IN ('Work Wheels','Hospital da Ria','Universidade de Aveiro'))"))
                .isEqualTo(6);
    }

    /**
     * A vehicle belongs to the dataset by the organization it was registered into (its history).
     */
    @Test
    void refusesToAdoptAVehicleRegisteredIntoAnotherOrganization() {
        loader.load();
        String identifier = "seed-origin-" + UUID.randomUUID().toString().substring(0, 8);
        var attributes = java.util.Map.of("model", "M");
        register(identifier, attributes, SyntheticDataset.HOSPITAL);

        assertThatThrownBy(() -> register(identifier, attributes, SyntheticDataset.UNIVERSITY))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining(identifier);
    }

    @Test
    void refusesToAdoptAVehicleRegisteredInThePoolAndAllocatedLater() {
        String identifier = "seed-pool-" + UUID.randomUUID().toString().substring(0, 8);
        var attributes = java.util.Map.of("model", "M");
        register(identifier, attributes, null);
        loader.load();
        system(() ->
                jdbc.sql("UPDATE vehicle SET organization_id = ? WHERE identifier = ?")
                        .params(SyntheticDataset.HOSPITAL, identifier)
                        .update());

        assertThatThrownBy(() -> register(identifier, attributes, SyntheticDataset.HOSPITAL))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining(identifier);
    }

    /** WW-91 removal (and WW-13 later) move a seeded vehicle; a restart keeps it as it is now. */
    @Test
    void restartsAfterASeededVehicleWasRetiredRemovedOrReallocatedAndTouchesNothing() {
        loader.load();
        UUID removed = seededVehicleAtAHub(0);
        String restore = restoreStatement(removed);
        TenantContext.system(() -> {
            vehicles.retire(removed, version(removed), "ops.test");
            vehicles.confirmRemoval(removed, version(removed), "ops.test");
            return null;
        });
        UUID moved = seededVehicleAtAHub(1);
        UUID owner =
                system(() ->
                        jdbc.sql("SELECT organization_id FROM vehicle WHERE id = ?")
                                .param(moved)
                                .query(UUID.class)
                                .single());
        UUID hub =
                system(() ->
                        jdbc.sql("SELECT current_hub_id FROM vehicle WHERE id = ?")
                                .param(moved)
                                .query(UUID.class)
                                .single());
        // What a reallocation back to the pool leaves behind (WW-13 does not exist yet).
        system(() ->
                jdbc.sql(
                                "UPDATE vehicle SET current_hub_id = NULL, organization_id = NULL WHERE id = ?")
                        .param(moved)
                        .update());
        String removedBefore = row(removed);
        String movedBefore = row(moved);
        try {
            loader.load();
            loader.load();

            assertThat(row(removed)).isEqualTo(removedBefore).startsWith("RETIRED/false/-/-");
            assertThat(row(moved)).isEqualTo(movedBefore);
        } finally {
            // Other tests share this database and expect the seed as loaded.
            system(() -> jdbc.sql(restore).update());
            system(() ->
                    jdbc.sql(
                                    "UPDATE vehicle SET organization_id = ?, current_hub_id = ? WHERE id = ?")
                            .params(owner, hub, moved)
                            .update());
        }
    }

    /**
     * WW-13 makes it legitimate for a vehicle the seed left in the pool to belong to a client: a
     * restart keeps it there, also after it is retired and removed (WW-91).
     */
    @Test
    void restartsAfterSeededPoolVehiclesWereAllocatedByTheProduct() {
        loader.load();
        // Only the seed's own pool vehicles, so that the allocation picks among them.
        List<UUID> others =
                system(() ->
                        jdbc.sql(
                                        "UPDATE vehicle SET state = 'RESERVED' WHERE organization_id IS NULL AND state = 'AVAILABLE' AND identifier !~ '^bike-[0-9]{3}$' RETURNING id")
                                .query(UUID.class)
                                .list());
        List<String> restore = List.of();
        try {
            var allocated =
                    TenantContext.system(() ->
                            allocation.allocate(SyntheticDataset.HOSPITAL, 2, null, "ops.test"));
            UUID kept = allocated.vehicleIds().getFirst();
            UUID removed = allocated.vehicleIds().getLast();
            // The pool as the seed left it: allocated vehicles go back with these statements.
            restore =
                    allocated.vehicleIds().stream()
                            .map(id ->
                                    "UPDATE vehicle SET state = 'AVAILABLE', active = false, organization_id = NULL WHERE id = '"
                                            + id
                                            + "'")
                            .toList();
            TenantContext.system(() -> {
                vehicles.retire(removed, version(removed), "ops.test");
                vehicles.confirmRemoval(removed, version(removed), "ops.test");
                return null;
            });
            String keptBefore = row(kept);
            String removedBefore = row(removed);

            loader.load();
            loader.load();

            assertThat(row(kept))
                    .isEqualTo(keptBefore)
                    .startsWith("AVAILABLE/false/" + SyntheticDataset.HOSPITAL + "/-/");
            assertThat(row(removed)).isEqualTo(removedBefore).startsWith("RETIRED/false/-/-");
        } finally {
            restore.forEach(sql -> system(() -> jdbc.sql(sql).update()));
            others.forEach(id ->
                    system(() ->
                            jdbc.sql("UPDATE vehicle SET state = 'AVAILABLE' WHERE id = ?")
                                    .param(id)
                                    .update()));
        }
    }

    /**
     * A vehicle that existed before the history (V19) starts with a BASELINE entry, which holds the
     * organization it had then: allocating it later does not change what dataset it belongs to.
     */
    @Test
    void aVehicleOlderThanTheHistoryKeepsItsOriginWhenAllocated() {
        UUID id = UUID.randomUUID();
        String identifier = "seed-baseline-" + id.toString().substring(0, 8);
        system(() -> {
            jdbc.sql(
                            "INSERT INTO vehicle (id, identifier, type, state, version, active) VALUES (?, ?, 'ELECTRIC_BIKE', 'AVAILABLE', 0, false)")
                    .params(id, identifier)
                    .update();
            jdbc.sql(
                            "INSERT INTO vehicle_attribute (vehicle_id, attribute_name, attribute_value) VALUES (?, 'model', 'M')")
                    .param(id)
                    .update();
            jdbc.sql(
                            "INSERT INTO vehicle_lifecycle_change (vehicle_id, vehicle_version, changed_at, actor_kind, cause, to_state, to_active)"
                                    + " VALUES (?, 0, now(), 'SYSTEM', 'BASELINE', 'AVAILABLE', false)")
                    .param(id)
                    .update();
            // What the allocation writes, for this one vehicle.
            jdbc.sql("UPDATE vehicle SET organization_id = ?, version = 1 WHERE id = ?")
                    .params(SyntheticDataset.HOSPITAL, id)
                    .update();
            return jdbc.sql(
                            "INSERT INTO vehicle_lifecycle_change (vehicle_id, vehicle_version, organization_id, changed_at, actor_kind, cause, from_state, to_state, from_active, to_active)"
                                    + " VALUES (?, 1, ?, now(), 'SYSTEM', 'ALLOCATED', 'AVAILABLE', 'AVAILABLE', false, false)")
                    .params(id, SyntheticDataset.HOSPITAL)
                    .update();
        });
        var attributes = java.util.Map.of("model", "M");

        try {
            register(identifier, attributes, null);

            assertThatThrownBy(() -> register(identifier, attributes, SyntheticDataset.HOSPITAL))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining(identifier);
        } finally {
            system(() ->
                    jdbc.sql(
                                    "UPDATE vehicle SET organization_id = NULL, state = 'RESERVED' WHERE id = ?")
                            .param(id)
                            .update());
        }
    }

    private String restoreStatement(UUID id) {
        return system(() ->
                jdbc.sql(
                                "SELECT format('UPDATE vehicle SET state = %L, active = %L, organization_id = %L, current_hub_id = %L WHERE id = %L', state, active, organization_id, current_hub_id, id) FROM vehicle WHERE id = ?")
                        .param(id)
                        .query(String.class)
                        .single());
    }

    private void register(
            String identifier, java.util.Map<String, String> attributes, UUID organization) {
        TenantContext.system(() ->
                fleet.registerIfAbsent(
                        identifier, "ELECTRIC_BIKE", attributes, organization, null));
    }

    private UUID seededVehicleAtAHub(int offset) {
        return system(() ->
                jdbc.sql(
                                "SELECT id FROM vehicle WHERE identifier ~ '^bike-[0-9]{3}$' AND current_hub_id IS NOT NULL AND state = 'AVAILABLE' ORDER BY identifier DESC OFFSET ? LIMIT 1")
                        .param(offset)
                        .query(UUID.class)
                        .single());
    }

    private long version(UUID id) {
        return system(() ->
                jdbc.sql("SELECT version FROM vehicle WHERE id = ?")
                        .param(id)
                        .query(Long.class)
                        .single());
    }

    private String row(UUID id) {
        return system(() ->
                jdbc.sql(
                                "SELECT state || '/' || active || '/' || coalesce(organization_id::text, '-') || '/' || coalesce(current_hub_id::text, '-') || '/' || version FROM vehicle WHERE id = ?")
                        .param(id)
                        .query(String.class)
                        .single());
    }

    @Test
    void refusesToAdoptADepartmentWhoseIdHoldsOtherContent() {
        loader.load();
        UUID id = SyntheticDataset.RESEARCH_LOGISTICS;
        system(() ->
                jdbc.sql("UPDATE department SET name = 'Edited by a user' WHERE id = ?")
                        .param(id)
                        .update());
        try {
            assertThatThrownBy(loader::load)
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining(id.toString());
        } finally {
            system(() ->
                    jdbc.sql("UPDATE department SET name = 'Research Logistics' WHERE id = ?")
                            .param(id)
                            .update());
        }
    }

    private UUID defaultDepartmentOf(UUID organization) {
        // single() fails unless there is exactly one: the V8 rule, asked of the database.
        return system(() ->
                jdbc.sql("SELECT id FROM department WHERE organization_id = ? AND is_default")
                        .param(organization)
                        .query(UUID.class)
                        .single());
    }

    @Test
    void everyLoadedOrganizationEndsWithExactlyOneDefaultDepartment() {
        loader.load();
        String loaded = "('Work Wheels','Hospital da Ria','Universidade de Aveiro')";
        assertThat(count("SELECT count(*) FROM organization WHERE name IN " + loaded)).isEqualTo(3);
        assertThat(
                        count(
                                "SELECT count(*) FROM organization o WHERE o.name IN "
                                        + loaded
                                        + " AND (SELECT count(*) FROM department d"
                                        + " WHERE d.organization_id = o.id AND d.is_default) <> 1"))
                .isZero();
    }

    @Test
    void refusesToAdoptADepartmentWhoseDefaultFlagDiffers() {
        loader.load();
        UUID id = SyntheticDataset.FACILITIES;
        system(() ->
                jdbc.sql("UPDATE department SET is_default = false WHERE id = ?")
                        .param(id)
                        .update());
        try {
            assertThatThrownBy(loader::load)
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining(id.toString());
        } finally {
            system(() ->
                    jdbc.sql("UPDATE department SET is_default = true WHERE id = ?")
                            .param(id)
                            .update());
        }
    }

    @Test
    void refusesToAcceptAVehicleWhoseAttributesWereEdited() {
        loader.load();
        String where =
                " WHERE attribute_name = 'model' AND vehicle_id = (SELECT id FROM vehicle WHERE identifier = 'bike-002')";
        String original =
                system(() ->
                        jdbc.sql("SELECT attribute_value FROM vehicle_attribute" + where)
                                .query(String.class)
                                .single());
        system(() ->
                jdbc.sql("UPDATE vehicle_attribute SET attribute_value = 'edited'" + where)
                        .update());
        try {
            assertThatThrownBy(loader::load)
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("bike-002");
        } finally {
            system(() ->
                    jdbc.sql("UPDATE vehicle_attribute SET attribute_value = ?" + where)
                            .param(original)
                            .update());
        }
    }

    // ---- WW-105: real hubs (FR-019, SC-005) --------------------------------------------------

    @Test
    void loadsFourHubsAndPlacesEveryClientVehicleActiveWithinBr11AndBr23() {
        loader.load();
        loader.load(); // idempotent with hubs as well

        assertThat(
                        count(
                                "SELECT count(*) FROM hub WHERE id::text LIKE '4b6f2c1e-9a3d-4e57-8b21-6c0d9e3f1a0%'"))
                .isEqualTo(4);
        String seeded = "identifier ~ '^bike-[0-9]{3}$'"; // the seed's own identifiers only
        assertThat(
                        count(
                                "SELECT count(*) FROM vehicle WHERE "
                                        + seeded
                                        + " AND organization_id IS NOT NULL AND (current_hub_id IS NULL OR NOT active)"))
                .as("every client vehicle placed and active")
                .isZero();
        assertThat(
                        count(
                                "SELECT count(*) FROM vehicle WHERE "
                                        + seeded
                                        + " AND organization_id IS NULL AND (current_hub_id IS NOT NULL OR active)"))
                .as("the operator's pool stays at no hub and inactive")
                .isZero();
        assertThat(
                        count(
                                "SELECT count(*) FROM vehicle WHERE "
                                        + seeded
                                        + " AND organization_id IS NULL"))
                .isEqualTo(23);
        assertThat(
                        count(
                                "SELECT count(*) FROM hub h WHERE h.id::text LIKE '4b6f2c1e-%' AND"
                                        + " (SELECT count(*) FROM vehicle v WHERE v.current_hub_id = h.id) > coalesce(h.rule_capacity, h.physical_capacity)"))
                .as("no hub over capacity")
                .isZero();
        assertThat(
                        count(
                                "SELECT count(*) FROM vehicle v JOIN hub h ON h.id = v.current_hub_id WHERE v.organization_id <> h.organization_id"))
                .isZero();
        // From the database (SC-005): BR23 over every vehicle of the organization (other tests may
        // add some), and no margin warning for the seed's own vehicles (3C >= 4F).
        String seededOrgs =
                " FROM organization o WHERE o.id IN ('"
                        + SyntheticDataset.HOSPITAL
                        + "', '"
                        + SyntheticDataset.UNIVERSITY
                        + "')) t";
        String c =
                "(SELECT coalesce(sum(coalesce(h.rule_capacity, h.physical_capacity)), 0) FROM hub h"
                        + " WHERE h.organization_id = o.id) AS c, ";
        assertThat(
                        count(
                                "SELECT count(*) FROM (SELECT "
                                        + c
                                        + "(SELECT count(*) FROM vehicle v WHERE v.organization_id = o.id) AS f"
                                        + seededOrgs
                                        + " WHERE t.c < t.f"))
                .as("BR23 on every seeded organization")
                .isZero();
        assertThat(
                        count(
                                "SELECT count(*) FROM (SELECT "
                                        + c
                                        + "(SELECT count(*) FROM vehicle v WHERE v.organization_id = o.id AND "
                                        + seeded.replace("identifier", "v.identifier")
                                        + ") AS f"
                                        + seededOrgs
                                        + " WHERE 3 * t.c < 4 * t.f"))
                .as("no margin warning for the seeded fleet")
                .isZero();
        assertThat(
                        count(
                                "SELECT count(*) FROM hub WHERE id::text LIKE '4b6f2c1e-%' AND physical_capacity < (SELECT count(*) FROM vehicle v WHERE v.current_hub_id = hub.id)"))
                .isZero();
    }

    @Test
    void vehiclesAddedLaterBelowTheMarginDoNotStopTheLoad() {
        // CI 2026-12-11: other tests allocate vehicles to the seeded Hospital. 70 places for 48 + 6
        // is under the 0.75 margin (a warning), not under BR23, so the seed must still load.
        loader.load();
        // Other ITs share this database and leave vehicles in the Hospital (CI 2026-12-18: 65
        // present,
        // six more broke BR23). Add up to six, never past the places: the property under test is
        // that
        // vehicles within BR23 never stop the load, whatever the other classes left behind.
        long free =
                count(
                        "SELECT (SELECT sum(coalesce(rule_capacity, physical_capacity)) FROM hub WHERE organization_id = '"
                                + SyntheticDataset.HOSPITAL
                                + "') - (SELECT count(*) FROM vehicle WHERE organization_id = '"
                                + SyntheticDataset.HOSPITAL
                                + "')");
        assertThat(free).as("free Hospital places before the extra vehicles").isPositive();
        java.util.List<UUID> extra = new java.util.ArrayList<>();
        try {
            for (int i = 0; i < Math.min(6, free); i++) {
                UUID id = UUID.randomUUID();
                extra.add(id);
                system(() ->
                        jdbc.sql(
                                        "INSERT INTO vehicle (id, identifier, type, state, organization_id, version, active)"
                                                + " VALUES (?, ?, 'ELECTRIC_BIKE', 'AVAILABLE', ?, 0, false)")
                                .params(id, "extra-" + id, SyntheticDataset.HOSPITAL)
                                .update());
            }
            assertThatCode(loader::load).doesNotThrowAnyException();
        } finally {
            extra.forEach(id ->
                    system(() -> jdbc.sql("DELETE FROM vehicle WHERE id = ?").param(id).update()));
        }
    }

    @Test
    void refusesAHubWhoseFixedIdHoldsOtherContent() {
        loader.load();
        UUID id = SyntheticDataset.HUBS.get(0).id();
        system(() ->
                jdbc.sql("UPDATE hub SET name = 'Renamed by a user' WHERE id = ?")
                        .param(id)
                        .update());
        try {
            assertThatThrownBy(loader::load)
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining(id.toString());
        } finally {
            String name = SyntheticDataset.HUBS.get(0).name();
            system(() ->
                    jdbc.sql("UPDATE hub SET name = ? WHERE id = ?").params(name, id).update());
        }
    }

    // ---- Restart after legitimate changes, and refusal without partial writes -----------------

    @Test
    void restartsAfterTheHubCapacityWasLegitimatelyChanged() {
        // Physical capacity is changed through the hub API (WW-105) and the rule capacity through
        // WW-23: neither is identity, and neither may stop the application from starting again.
        loader.load();
        SyntheticDataset.HubSpec hub = SyntheticDataset.HUBS.get(0);
        system(() ->
                jdbc.sql("UPDATE hub SET physical_capacity = ?, rule_capacity = ? WHERE id = ?")
                        .params(hub.physicalCapacity() + 5, hub.physicalCapacity(), hub.id())
                        .update());
        try {
            assertThatCode(loader::load).doesNotThrowAnyException();
        } finally {
            system(() ->
                    jdbc.sql(
                                    "UPDATE hub SET physical_capacity = ?, rule_capacity = NULL WHERE id = ?")
                            .params(hub.physicalCapacity(), hub.id())
                            .update());
        }
    }

    @Test
    void restartsAfterAVehicleLeftItsHub() {
        // A trip (WW-87), a relocation (WW-33) or a withdrawal (WW-91) takes a vehicle off its hub
        // or deactivates it: operational state, not seed identity.
        loader.load();
        String identifier =
                SyntheticDataset.vehicles(SyntheticDataset.SEED).stream()
                        .filter(v -> v.hubId() != null)
                        .findFirst()
                        .orElseThrow()
                        .identifier();
        String where = " WHERE identifier = '" + identifier + "'";
        UUID hub =
                system(() ->
                        jdbc.sql("SELECT current_hub_id FROM vehicle" + where)
                                .query(UUID.class)
                                .single());
        system(() ->
                jdbc.sql("UPDATE vehicle SET current_hub_id = NULL, active = false" + where)
                        .update());
        try {
            assertThatCode(loader::load).doesNotThrowAnyException();
        } finally {
            system(() ->
                    jdbc.sql("UPDATE vehicle SET current_hub_id = ?, active = true" + where)
                            .param(hub)
                            .update());
        }
    }

    @Test
    void refusesADatabaseLoadedWithTheOlderProfile() {
        // synthetic-inventory-100 stored the hub as a hub_id attribute and placed nothing.
        loader.load();
        String vehicle = "(SELECT id FROM vehicle WHERE identifier = 'bike-003')";
        system(() ->
                jdbc.sql(
                                "INSERT INTO vehicle_attribute (vehicle_id, attribute_name, attribute_value)"
                                        + " VALUES ("
                                        + vehicle
                                        + ", 'hub_id', 'hub-003')")
                        .update());
        try {
            assertThatThrownBy(loader::load)
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("bike-003")
                    .hasMessageContaining("fresh or reset database");
        } finally {
            system(() ->
                    jdbc.sql(
                                    "DELETE FROM vehicle_attribute WHERE attribute_name = 'hub_id' AND vehicle_id = "
                                            + vehicle)
                            .update());
        }
    }

    @Test
    void aRefusedLoadLeavesNoPartialWrites() {
        // The refusal is found at the vehicles, after organizations, departments and hubs: the
        // whole load is one transaction, so the department the load would recreate stays absent.
        loader.load();
        SyntheticDataset.Dept dept =
                SyntheticDataset.DEPARTMENTS.stream()
                        .filter(d -> d.id().equals(SyntheticDataset.RESEARCH_LOGISTICS))
                        .findFirst()
                        .orElseThrow();
        String where =
                " WHERE attribute_name = 'model' AND vehicle_id = (SELECT id FROM vehicle WHERE identifier = 'bike-002')";
        String original =
                system(() ->
                        jdbc.sql("SELECT attribute_value FROM vehicle_attribute" + where)
                                .query(String.class)
                                .single());
        system(() -> jdbc.sql("DELETE FROM department WHERE id = ?").param(dept.id()).update());
        system(() ->
                jdbc.sql("UPDATE vehicle_attribute SET attribute_value = 'edited'" + where)
                        .update());
        try {
            assertThatThrownBy(loader::load).isInstanceOf(IllegalStateException.class);
            assertThat(count("SELECT count(*) FROM department WHERE id = '" + dept.id() + "'"))
                    .isZero();
        } finally {
            system(() ->
                    jdbc.sql("UPDATE vehicle_attribute SET attribute_value = ?" + where)
                            .param(original)
                            .update());
            system(() ->
                    jdbc.sql(
                                    "INSERT INTO department (id, organization_id, name, is_default, quota) VALUES (?, ?, ?, ?, 0) ON CONFLICT DO NOTHING")
                            .params(dept.id(), dept.organizationId(), dept.name(), dept.isDefault())
                            .update());
        }
    }

    @Test
    void aDepartmentTheLoadCreatesStartsWithTheOrganizationsAllocatedVehicles() {
        // WW-23 initial-quota rule (XD-07): quota = F at creation, F read across organizations.
        loader.load();
        UUID dept = SyntheticDataset.RESEARCH_LOGISTICS;
        system(() -> jdbc.sql("DELETE FROM department WHERE id = ?").param(dept).update());

        loader.load();

        assertThat(count("SELECT quota FROM department WHERE id = '" + dept + "'"))
                .isEqualTo(
                        count(
                                "SELECT count(*) FROM vehicle WHERE organization_id = '"
                                        + SyntheticDataset.UNIVERSITY
                                        + "'"))
                .isPositive();
    }

    @Test
    void everyLoadedClientOrganizationHasTheDefaultRulesOfUse() {
        // WW-23 T009: the loader initializes the rules of every client organization it writes.
        loader.load();
        assertThat(
                        count(
                                "SELECT count(*) FROM use_rules WHERE organization_id IN ('"
                                        + SyntheticDataset.HOSPITAL
                                        + "','"
                                        + SyntheticDataset.UNIVERSITY
                                        + "')"))
                .isEqualTo(2);
        assertThat(
                        count(
                                "SELECT count(*) FROM use_rules WHERE organization_id = '"
                                        + SyntheticDataset.WORK_WHEELS
                                        + "'"))
                .as("the operator does not book, so it has no rules row")
                .isZero();
    }

    @Test
    void restartsAfterRulesQuotaAndRestrictionsWereLegitimatelyChangedAndKeepsThem() {
        // WW-23: a client manager's rules, quotas and restrictions are operational settings; a
        // restart must neither fail on them nor overwrite them.
        loader.load();
        UUID hospital = SyntheticDataset.HOSPITAL;
        UUID dept = SyntheticDataset.REHABILITATION;
        system(() -> {
            jdbc.sql(
                            "UPDATE use_rules SET max_duration_minutes = 45, version = version + 3 WHERE organization_id = ?")
                    .param(hospital)
                    .update();
            jdbc.sql("UPDATE department SET quota = 0 WHERE id = ?").param(dept).update();
            return jdbc.sql(
                            "INSERT INTO department_vehicle_type_restriction (department_id, organization_id, vehicle_type)"
                                    + " VALUES (?, ?, 'CARGO_BIKE')")
                    .params(dept, hospital)
                    .update();
        });
        try {
            loader.load();

            assertThat(
                            count(
                                    "SELECT max_duration_minutes FROM use_rules WHERE organization_id = '"
                                            + hospital
                                            + "'"))
                    .isEqualTo(45);
            assertThat(count("SELECT quota FROM department WHERE id = '" + dept + "'")).isZero();
            assertThat(
                            count(
                                    "SELECT count(*) FROM department_vehicle_type_restriction WHERE department_id = '"
                                            + dept
                                            + "'"))
                    .isEqualTo(1);
        } finally {
            system(() -> {
                jdbc.sql("DELETE FROM department_vehicle_type_restriction WHERE department_id = ?")
                        .param(dept)
                        .update();
                return jdbc.sql(
                                "UPDATE use_rules SET max_duration_minutes = 120 WHERE organization_id = ?")
                        .param(hospital)
                        .update();
            });
        }
    }

    @Test
    void aRefusedLoadCreatesNoRulesRowEither() {
        // Atomicity of the load (WW-105) extends to the WW-23 rows written in it.
        loader.load();
        UUID university = SyntheticDataset.UNIVERSITY;
        String where =
                " WHERE attribute_name = 'model' AND vehicle_id = (SELECT id FROM vehicle WHERE identifier = 'bike-002')";
        String original =
                system(() ->
                        jdbc.sql("SELECT attribute_value FROM vehicle_attribute" + where)
                                .query(String.class)
                                .single());
        system(() ->
                jdbc.sql("DELETE FROM use_rules WHERE organization_id = ?")
                        .param(university)
                        .update());
        system(() ->
                jdbc.sql("UPDATE vehicle_attribute SET attribute_value = 'edited'" + where)
                        .update());
        try {
            assertThatThrownBy(loader::load).isInstanceOf(IllegalStateException.class);
            assertThat(
                            count(
                                    "SELECT count(*) FROM use_rules WHERE organization_id = '"
                                            + university
                                            + "'"))
                    .isZero();
        } finally {
            system(() ->
                    jdbc.sql("UPDATE vehicle_attribute SET attribute_value = ?" + where)
                            .param(original)
                            .update());
            loader.load();
        }
    }
}
