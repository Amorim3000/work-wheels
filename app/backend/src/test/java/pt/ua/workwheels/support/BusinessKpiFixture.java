package pt.ua.workwheels.support;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * WW-90: the hand-computed fixture of specs/WW-90-business-kpis/test-design, written as lifecycle
 * history and tickets (organizations A and B, 48 h from 2025-12-01, when Lisbon is UTC). History
 * and ticket events are append-only, so every call uses new organizations and vehicles.
 */
public final class BusinessKpiFixture {
    public static final Instant FROM = Instant.parse("2025-12-01T00:00:00Z");
    public static final String PERIOD_FROM = "2025-12-01";
    public static final String PERIOD_TO = "2025-12-03";

    private final JdbcClient jdbc;
    private final HubFixtures fx;
    private final Map<UUID, Long> versions = new HashMap<>();

    public BusinessKpiFixture(JdbcClient jdbc, TransactionTemplate tx) {
        this.jdbc = jdbc;
        this.fx = new HubFixtures(jdbc, tx);
    }

    public record Orgs(UUID a, UUID b) {}

    public static Instant h(double hours) {
        return FROM.plusSeconds((long) (hours * 3600));
    }

    public UUID organization(String label) {
        return fx.clientOrganization(label);
    }

    /** Organizations A and B with the test design's vehicles V1..V4 and tickets T1..T6. */
    public Orgs build() {
        UUID a = fx.clientOrganization("KPI A");
        UUID b = fx.clientOrganization("KPI B");
        UUID v1 = fx.vehicle(a, "AVAILABLE", true, null);
        UUID v2 = fx.vehicle(a, "AVAILABLE", true, null);
        UUID v3 = fx.vehicle(a, "AVAILABLE", false, null);
        UUID v4 = fx.vehicle(b, "IN_USE", true, null);
        // V1: active all period. AVAILABLE 0-10, IN_USE 10-12, AVAILABLE 12-30, IN_USE 30-31,
        // MAINTENANCE 31-37, AVAILABLE 37-48.
        history(v1, a, h(-72), null, "AVAILABLE", null, true);
        history(v1, a, h(10), "AVAILABLE", "IN_USE", true, true);
        history(v1, a, h(12), "IN_USE", "AVAILABLE", true, true);
        history(v1, a, h(30), "AVAILABLE", "IN_USE", true, true);
        history(v1, a, h(31), "IN_USE", "MAINTENANCE", true, true);
        history(v1, a, h(37), "MAINTENANCE", "AVAILABLE", true, true);
        // V2: inactive until 24, then AVAILABLE 24-40, RESERVED 40-41, IN_USE 41-43, AVAILABLE
        // 43-48.
        history(v2, a, h(-72), null, "AVAILABLE", null, false);
        history(v2, a, h(24), "AVAILABLE", "AVAILABLE", false, true);
        history(v2, a, h(40), "AVAILABLE", "RESERVED", true, true);
        history(v2, a, h(41), "RESERVED", "IN_USE", true, true);
        history(v2, a, h(43), "IN_USE", "AVAILABLE", true, true);
        // V3: inactive the whole period. V4: organization B, IN_USE the whole period.
        history(v3, a, h(-72), null, "AVAILABLE", null, false);
        history(v4, b, h(-72), null, "IN_USE", null, true);

        UUID campus = fx.hub(a, "Campus", 10);
        UUID station = fx.hub(a, "Station", 10);
        ticket(v1, a, "REPAIR", "BRAKES", h(31), h(37)); // T1: 6 h
        ticket(v2, a, "REPAIR", "COSMETIC", h(20), h(44)); // T2: 24 h
        relocation(v3, a, h(2), h(5), campus, station); // T3: not a fault
        ticket(v3, a, "REPAIR", "LIGHTS", h(-10), h(3)); // T4: opened before the period, 13 h
        ticket(v1, a, "REPAIR", "TYRES", h(40), null); // T5: unresolved
        ticket(v4, b, "REPAIR", "BRAKES", h(1), h(2)); // T6: other organization
        // A has rules of use, so the default availability target of 90 % (V28); B has none, so no
        // target.
        rules(a);
        return new Orgs(a, b);
    }

    /**
     * A rules-of-use row at the defaults; the availability target is left to its column default.
     */
    public void rules(UUID org) {
        fx.system(() ->
                jdbc.sql(
                                "INSERT INTO use_rules (organization_id, max_duration_minutes, min_battery_percent, turnaround_minutes, no_show_minutes, version, updated_at)"
                                        + " VALUES (?, 120, 20, 10, 15, 0, now())")
                        .param(org)
                        .update());
    }

    public void target(UUID org, String percent) {
        fx.system(() ->
                jdbc.sql(
                                "UPDATE use_rules SET availability_target_percent = CAST(? AS numeric) WHERE organization_id = ?")
                        .params(percent, org)
                        .update());
    }

    /** A vehicle of {@code org} in {@code state}, known from {@code since} on, never changed. */
    public UUID vehicleSince(UUID org, Instant since, String state, boolean active) {
        UUID vehicle = fx.vehicle(org, state, active, null);
        history(vehicle, org, since, null, state, null, active);
        return vehicle;
    }

    public void history(
            UUID vehicle,
            UUID org,
            Instant at,
            String from,
            String to,
            Boolean fromActive,
            boolean toActive) {
        long version = versions.merge(vehicle, 1L, Long::sum);
        String cause = from == null ? "BASELINE" : "TEST";
        fx.system(() ->
                jdbc.sql(
                                "INSERT INTO vehicle_lifecycle_change (vehicle_id, vehicle_version, organization_id, changed_at, actor_kind, cause, from_state, to_state, from_active, to_active)"
                                        + " VALUES (?, ?, ?, ?, 'SYSTEM', ?, ?, ?, ?, ?)")
                        .params(
                                vehicle,
                                version,
                                org,
                                Timestamp.from(at),
                                cause,
                                from,
                                to,
                                fromActive,
                                toActive)
                        .update());
    }

    private void ticket(
            UUID vehicle,
            UUID org,
            String kind,
            String category,
            Instant opened,
            Instant resolved) {
        UUID id = UUID.randomUUID();
        fx.system(() -> {
            insertTicket(id, vehicle, org, kind, category, opened, resolved);
            return 0;
        });
    }

    private void relocation(
            UUID vehicle,
            UUID org,
            Instant opened,
            Instant resolved,
            UUID origin,
            UUID destination) {
        UUID id = UUID.randomUUID();
        fx.system(() -> {
            insertTicket(id, vehicle, org, "RELOCATION", "RELOCATION", opened, resolved);
            return jdbc.sql(
                            "INSERT INTO relocation_route (ticket_id, organization_id, origin_hub_id, destination_hub_id) VALUES (?, ?, ?, ?)")
                    .params(id, org, origin, destination)
                    .update();
        });
    }

    private void insertTicket(
            UUID id,
            UUID vehicle,
            UUID org,
            String kind,
            String category,
            Instant opened,
            Instant resolved) {
        jdbc.sql(
                        "INSERT INTO maintenance_ticket (id, vehicle_id, organization_id, kind, priority, blocking, fault_category, description, status, created_at, deadline, created_by)"
                                + " VALUES (?, ?, ?, ?, 'P2', false, ?, 'Synthetic', ?, ?, ?, 'kpi-test')")
                .params(
                        id,
                        vehicle,
                        org,
                        kind,
                        category,
                        resolved == null ? "OPEN" : "RESOLVED",
                        Timestamp.from(opened),
                        Timestamp.from(opened.plus(Duration.ofDays(3))))
                .update();
        jdbc.sql(
                        "INSERT INTO ticket_event (id, ticket_id, ticket_version, event_type, from_status, to_status, actor_subject, occurred_at)"
                                + " VALUES (?, ?, 0, 'OPENED', NULL, 'OPEN', 'kpi-test', ?)")
                .params(UUID.randomUUID(), id, Timestamp.from(opened))
                .update();
        if (resolved != null) {
            jdbc.sql(
                            "INSERT INTO ticket_event (id, ticket_id, ticket_version, event_type, from_status, to_status, actor_subject, occurred_at)"
                                    + " VALUES (?, ?, 1, 'RESOLVED', 'OPEN', 'RESOLVED', 'kpi-test', ?)")
                    .params(UUID.randomUUID(), id, Timestamp.from(resolved))
                    .update();
        }
    }
}
