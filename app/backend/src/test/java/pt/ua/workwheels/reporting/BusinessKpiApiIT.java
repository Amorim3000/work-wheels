package pt.ua.workwheels.reporting;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import com.jayway.jsonpath.JsonPath;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;
import pt.ua.workwheels.fleet.api.VehicleLifecycleHistory;
import pt.ua.workwheels.maintenance.api.RepairTimes;
import pt.ua.workwheels.organization.api.Membership;
import pt.ua.workwheels.organization.api.Role;
import pt.ua.workwheels.organization.api.TenantContext;
import pt.ua.workwheels.support.FleetTestConfiguration;
import pt.ua.workwheels.support.HubFixtures;
import pt.ua.workwheels.support.PostgresTestConfiguration;
import pt.ua.workwheels.support.TestJwtConfiguration;
import pt.ua.workwheels.support.TestTokens;

/**
 * WW-90 through the real filter chain and PostgreSQL with row-level security: the hand-computed
 * fixture of the test design written as lifecycle history and tickets for organizations A and B.
 * Expected values are the test design's, written before the implementation ran.
 */
@SpringBootTest(
        properties =
                "work-wheels.reporting.business-kpis.trips-recorded-since=2025-01-01T00:00:00Z")
@AutoConfigureMockMvc
@Import({PostgresTestConfiguration.class, TestJwtConfiguration.class, FleetTestConfiguration.class})
class BusinessKpiApiIT {
    static final Instant FROM = Instant.parse("2025-12-01T00:00:00Z"); // Lisbon is UTC in December
    static final String PERIOD = "?from=2025-12-01&to=2025-12-03";

    @Autowired private MockMvc mvc;
    @Autowired private JdbcClient jdbc;
    @Autowired private TransactionTemplate tx;
    @Autowired private VehicleLifecycleHistory history;
    @Autowired private RepairTimes repairs;

    private final List<String> subjects = new ArrayList<>();
    private HubFixtures fx;
    private UUID a;
    private UUID b;

    static Instant h(double hours) {
        return FROM.plusSeconds((long) (hours * 3600));
    }

    @BeforeEach
    void fixture() {
        fx = new HubFixtures(jdbc, tx);
        a = fx.clientOrganization("KPI A");
        b = fx.clientOrganization("KPI B");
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
        ticket(v3, a, "REPAIR", "LIGHTS", h(-10), h(3)); // T4: opened before, 13 h
        ticket(v1, a, "REPAIR", "TYRES", h(40), null); // T5: unresolved
        ticket(v4, b, "REPAIR", "BRAKES", h(1), h(2)); // T6: other organization
    }

    @AfterEach
    void forget() {
        subjects.forEach(FleetTestConfiguration.SCENARIO_MEMBERSHIPS::remove);
    }

    private final java.util.Map<UUID, Long> versions = new java.util.HashMap<>();

    private void history(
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

    private UUID ticket(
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
        return id;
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

    private String member(Role role, UUID owner, String... groups) {
        String subject = "kpi-" + UUID.randomUUID().toString().substring(0, 8);
        subjects.add(subject);
        FleetTestConfiguration.SCENARIO_MEMBERSHIPS.put(
                subject,
                List.of(
                        new Membership(
                                subject, role, owner, UUID.randomUUID(), "KPI", "Synthetic")));
        return TestTokens.token(subject, groups);
    }

    private MockHttpServletResponse read(String bearer, String query) throws Exception {
        var request = get("/api/v1/business-kpis" + query);
        if (bearer != null) request.header("Authorization", "Bearer " + bearer);
        return mvc.perform(request).andReturn().getResponse();
    }

    private static <T> T json(MockHttpServletResponse r, String path) throws Exception {
        return JsonPath.read(r.getContentAsString(), path);
    }

    private static double number(MockHttpServletResponse r, String path) throws Exception {
        return ((Number) json(r, path)).doubleValue();
    }

    @Test
    void theManagerOfASeesTheHandComputedValues() throws Exception {
        MockHttpServletResponse r =
                read(
                        member(Role.CLIENT_MANAGER, a, "work-wheels-client-manager"),
                        PERIOD + "&organizationId=" + b);

        assertThat(r.getStatus()).as(r.getContentAsString()).isEqualTo(200);
        assertThat(number(r, "$.utilization.value")).isEqualTo(0.0694);
        assertThat(number(r, "$.utilization.numerator")).isEqualTo(5.0);
        assertThat(number(r, "$.utilization.denominator")).isEqualTo(72.0);
        assertThat(number(r, "$.availability.value")).isEqualTo(0.8333);
        assertThat((String) json(r, "$.availability.rule")).isEqualTo("LITERAL");
        assertThat((Object) json(r, "$.availability.target")).isNull();
        assertThat((String) json(r, "$.availability.targetReason"))
                .isEqualTo("TARGET_NOT_CONFIGURED");
        assertThat((Object) json(r, "$.availability.targetMet")).isNull();
        assertThat(number(r, "$.usesPerVehicleDay.value")).isEqualTo(1.0);
        assertThat(number(r, "$.usesPerVehicleDay.numerator")).isEqualTo(3.0);
        assertThat(number(r, "$.meanTimeToRepair.value")).isEqualTo(14.3);
        assertThat(number(r, "$.meanTimeToRepair.denominator")).isEqualTo(3.0);
    }

    @Test
    void theManagerOfBSeesOnlyBsVehicleAndTicket() throws Exception {
        MockHttpServletResponse r =
                read(member(Role.CLIENT_MANAGER, b, "work-wheels-client-manager"), PERIOD);

        assertThat(r.getStatus()).isEqualTo(200);
        assertThat(number(r, "$.utilization.value")).isEqualTo(1.0);
        assertThat(number(r, "$.utilization.denominator")).isEqualTo(48.0);
        assertThat(number(r, "$.usesPerVehicleDay.value")).isEqualTo(0.0);
        assertThat(number(r, "$.meanTimeToRepair.value")).isEqualTo(1.0);
        assertThat(number(r, "$.meanTimeToRepair.denominator")).isEqualTo(1.0);
    }

    /** Without the application's organization filter, row-level security alone keeps B out. */
    @Test
    void theSourcesAloneReturnNothingOfAnotherOrganization() {
        TenantContext.call(
                TenantContext.Scope.of(a),
                () ->
                        tx.execute(s -> {
                            assertThat(history.latestBefore(h(48)))
                                    .allMatch(c -> a.equals(c.organizationId()));
                            assertThat(history.changesBetween(h(-100), h(48)))
                                    .allMatch(c -> a.equals(c.organizationId()));
                            assertThat(repairs.resolvedBetween(h(0), h(48))).hasSize(3);
                            return 0;
                        }));
    }

    /**
     * FR-006: organization C has a vehicle active and available since 2024-12-01, so the period has
     * active time; it starts before trip recording (2025-01-01), so the trip KPIs are unavailable
     * while availability is still computed.
     */
    @Test
    void aPeriodStartingBeforeTripRecordingShowsTripKpisAsUnavailableNotZero() throws Exception {
        UUID c = fx.clientOrganization("KPI C");
        UUID vehicle = fx.vehicle(c, "AVAILABLE", true, null);
        history(vehicle, c, Instant.parse("2024-12-01T00:00:00Z"), null, "AVAILABLE", null, true);

        MockHttpServletResponse r =
                read(
                        member(Role.CLIENT_MANAGER, c, "work-wheels-client-manager"),
                        "?from=2024-12-30&to=2025-01-02");

        assertThat(r.getStatus()).isEqualTo(200);
        assertThat((Boolean) json(r, "$.utilization.available")).isFalse();
        assertThat((Object) json(r, "$.utilization.value")).isNull();
        assertThat((String) json(r, "$.utilization.reason")).isEqualTo("TRIPS_NOT_RECORDED");
        assertThat((String) json(r, "$.utilization.tripsRecordedSince"))
                .isEqualTo("2025-01-01T00:00:00Z");
        assertThat((String) json(r, "$.usesPerVehicleDay.reason")).isEqualTo("TRIPS_NOT_RECORDED");
        assertThat(number(r, "$.availability.value")).isEqualTo(1.0);
        assertThat(number(r, "$.availability.denominator")).isEqualTo(72.0);
        assertThat((String) json(r, "$.meanTimeToRepair.reason")).isEqualTo("NO_RESOLVED_REPAIR");
    }

    @Test
    void withoutActiveTimeTheTimeKpisAreUnavailableNotZero() throws Exception {
        UUID d = fx.clientOrganization("KPI D");
        UUID vehicle = fx.vehicle(d, "AVAILABLE", false, null);
        history(vehicle, d, h(-72), null, "AVAILABLE", null, false);

        MockHttpServletResponse r =
                read(member(Role.CLIENT_MANAGER, d, "work-wheels-client-manager"), PERIOD);

        assertThat(r.getStatus()).isEqualTo(200);
        for (String kpi : List.of("utilization", "availability", "usesPerVehicleDay")) {
            assertThat((Boolean) json(r, "$." + kpi + ".available")).as(kpi).isFalse();
            assertThat((Object) json(r, "$." + kpi + ".value")).as(kpi).isNull();
            assertThat((String) json(r, "$." + kpi + ".reason"))
                    .as(kpi)
                    .isEqualTo("NO_ACTIVE_TIME");
        }
    }

    @Test
    void otherRolesAndAnonymousAreRefused() throws Exception {
        assertThat(read(member(Role.EMPLOYEE, a, "work-wheels-employee"), PERIOD).getStatus())
                .isEqualTo(403);
        assertThat(read(TestTokens.fleetManager(), PERIOD).getStatus()).isEqualTo(403);
        assertThat(read(null, PERIOD).getStatus()).isEqualTo(401);
    }

    @Test
    void anInvalidPeriodIs422WithTheField() throws Exception {
        MockHttpServletResponse r =
                read(
                        member(Role.CLIENT_MANAGER, a, "work-wheels-client-manager"),
                        "?from=2025-12-03&to=2025-12-01");
        assertThat(r.getStatus()).isEqualTo(422);
        assertThat((String) json(r, "$.code")).isEqualTo("VALIDATION_FAILED");
        assertThat((String) json(r, "$.fields[0].field")).isEqualTo("to");
    }
}
