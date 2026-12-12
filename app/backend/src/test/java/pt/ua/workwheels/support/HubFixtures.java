package pt.ua.workwheels.support;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;
import pt.ua.workwheels.organization.api.TenantContext;
import pt.ua.workwheels.organization.api.TenantContext.Scope;

/**
 * WW-105 fixtures written straight to the tables under the explicit system scope. Allocation
 * (WW-13), trips (WW-87) and rule capacity (WW-23) have no product operation yet, so tests put
 * vehicles and rules in place this way; every assertion then reads persisted rows. Synthetic data
 * only: random ids and fictitious names.
 */
public class HubFixtures {
    private final JdbcClient jdbc;
    private final TransactionTemplate tx;

    public HubFixtures(JdbcClient jdbc, TransactionTemplate tx) {
        this.jdbc = jdbc;
        this.tx = tx;
    }

    public <T> T system(Supplier<T> work) {
        return in(Scope.ALL, work);
    }

    public <T> T in(Scope scope, Supplier<T> work) {
        return TenantContext.call(scope, () -> tx.execute(status -> work.get()));
    }

    public UUID clientOrganization(String label) {
        UUID id = UUID.randomUUID();
        system(() ->
                jdbc.sql("INSERT INTO organization (id, name, kind) VALUES (?, ?, 'CLIENT')")
                        .params(id, label + " " + id.toString().substring(0, 8))
                        .update());
        return id;
    }

    public UUID hub(UUID organization, String name, int physical, Integer rule) {
        UUID id = UUID.randomUUID();
        system(() ->
                jdbc.sql(
                                "INSERT INTO hub (id, organization_id, name, location, latitude, longitude, physical_capacity, rule_capacity)"
                                        + " VALUES (?, ?, ?, 'Synthetic place', 40.63, -8.65, ?, ?)")
                        .params(id, organization, name, physical, rule)
                        .update());
        return id;
    }

    public UUID hub(UUID organization, String name, int physical) {
        return hub(organization, name, physical, null);
    }

    /** One vehicle row; {@code organization} and {@code hub} may be null. */
    public UUID vehicle(UUID organization, String state, boolean active, UUID hub) {
        return vehicle(null, organization, state, active, hub);
    }

    public UUID vehicle(
            String identifier, UUID organization, String state, boolean active, UUID hub) {
        UUID id = UUID.randomUUID();
        String name = identifier != null ? identifier : "WW-HUB-" + id.toString().substring(0, 13);
        system(() -> {
            jdbc.sql(
                            "INSERT INTO vehicle (id, identifier, type, state, organization_id, version, active, current_hub_id)"
                                    + " VALUES (?, ?, 'ELECTRIC_BIKE', ?, ?, 0, ?, ?)")
                    .params(id, name, state, organization, active, hub)
                    .update();
            return jdbc.sql(
                            "INSERT INTO vehicle_attribute (vehicle_id, attribute_name, attribute_value) VALUES (?, 'model', 'Synthetic')")
                    .param(id)
                    .update();
        });
        return id;
    }

    public List<UUID> vehicles(int n, UUID organization, UUID hub) {
        List<UUID> ids = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            ids.add(vehicle(organization, "AVAILABLE", true, hub));
        }
        return ids;
    }

    public void setRule(UUID hub, Integer rule) {
        system(() ->
                jdbc.sql("UPDATE hub SET rule_capacity = ? WHERE id = ?")
                        .params(rule, hub)
                        .update());
    }

    public int occupancy(UUID hub) {
        return system(() ->
                jdbc.sql("SELECT count(*) FROM vehicle WHERE current_hub_id = ?")
                        .param(hub)
                        .query(Integer.class)
                        .single());
    }

    public int physical(UUID hub) {
        return system(() ->
                jdbc.sql("SELECT physical_capacity FROM hub WHERE id = ?")
                        .param(hub)
                        .query(Integer.class)
                        .single());
    }

    public Integer rule(UUID hub) {
        return system(() ->
                jdbc.sql("SELECT rule_capacity FROM hub WHERE id = ?")
                        .param(hub)
                        .query(Integer.class)
                        .optional()
                        .orElse(null));
    }

    public long version(UUID hub) {
        return system(() ->
                jdbc.sql("SELECT version FROM hub WHERE id = ?")
                        .param(hub)
                        .query(Long.class)
                        .single());
    }

    public long sumEffective(UUID organization) {
        return system(() ->
                jdbc.sql(
                                "SELECT coalesce(sum(coalesce(rule_capacity, physical_capacity)), 0) FROM hub WHERE organization_id = ?")
                        .param(organization)
                        .query(Long.class)
                        .single());
    }

    public long hubCount(UUID organization) {
        return system(() ->
                jdbc.sql("SELECT count(*) FROM hub WHERE organization_id = ?")
                        .param(organization)
                        .query(Long.class)
                        .single());
    }

    /** The hub label of the vehicle's latest telemetry, or null when none was stored. */
    public String telemetryHubLabel(UUID vehicle) {
        return system(() ->
                jdbc.sql("SELECT hub_id FROM vehicle_telemetry_state WHERE vehicle_id = ?")
                        .param(vehicle)
                        .query(String.class)
                        .optional()
                        .orElse(null));
    }

    public UUID currentHub(UUID vehicle) {
        return system(() ->
                jdbc.sql("SELECT current_hub_id FROM vehicle WHERE id = ?")
                        .param(vehicle)
                        .query(UUID.class)
                        .optional()
                        .orElse(null));
    }

    /**
     * I1–I4 on persisted rows for one organization (data-model.md), read in a fresh operator-scope
     * transaction.
     */
    public void assertInvariants(UUID organization) {
        system(() -> {
            assertThat(
                            jdbc.sql(
                                            "SELECT count(*) FROM hub h WHERE h.organization_id = ? AND"
                                                    + " (SELECT count(*) FROM vehicle v WHERE v.current_hub_id = h.id) > coalesce(h.rule_capacity, h.physical_capacity)")
                                    .param(organization)
                                    .query(Long.class)
                                    .single())
                    .as("I1: no hub above its effective capacity")
                    .isZero();
            long c =
                    jdbc.sql(
                                    "SELECT coalesce(sum(coalesce(rule_capacity, physical_capacity)), 0) FROM hub WHERE organization_id = ?")
                            .param(organization)
                            .query(Long.class)
                            .single();
            long f =
                    jdbc.sql("SELECT count(*) FROM vehicle WHERE organization_id = ?")
                            .param(organization)
                            .query(Long.class)
                            .single();
            long hubs =
                    jdbc.sql("SELECT count(*) FROM hub WHERE organization_id = ?")
                            .param(organization)
                            .query(Long.class)
                            .single();
            if (hubs > 0) {
                assertThat(c).as("I2: C >= F").isGreaterThanOrEqualTo(f);
            }
            assertThat(
                            jdbc.sql(
                                            "SELECT count(*) FROM vehicle v JOIN hub h ON h.id = v.current_hub_id"
                                                    + " WHERE v.organization_id IS DISTINCT FROM h.organization_id")
                                    .query(Long.class)
                                    .single())
                    .as("I3: vehicles only at hubs of their organization")
                    .isZero();
            assertThat(
                            jdbc.sql(
                                            "SELECT count(*) FROM hub WHERE rule_capacity < 0 OR rule_capacity > physical_capacity")
                                    .query(Long.class)
                                    .single())
                    .as("I4: 0 <= rule <= physical")
                    .isZero();
            return null;
        });
    }

    public List<UUID> namedHubs(UUID organization, String name) {
        return system(() ->
                jdbc.sql("SELECT id FROM hub WHERE organization_id = ? AND name = ?")
                        .params(organization, name)
                        .query(UUID.class)
                        .list());
    }
}
