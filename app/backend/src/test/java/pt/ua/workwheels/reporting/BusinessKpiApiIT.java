package pt.ua.workwheels.reporting;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import com.jayway.jsonpath.JsonPath;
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
import pt.ua.workwheels.support.BusinessKpiFixture;
import pt.ua.workwheels.support.FleetTestConfiguration;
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
    private BusinessKpiFixture kpiFixture;
    private UUID a;
    private UUID b;

    static Instant h(double hours) {
        return BusinessKpiFixture.h(hours);
    }

    @BeforeEach
    void fixture() {
        kpiFixture = new BusinessKpiFixture(jdbc, tx);
        BusinessKpiFixture.Orgs orgs = kpiFixture.build();
        a = orgs.a();
        b = orgs.b();
    }

    @AfterEach
    void forget() {
        subjects.forEach(FleetTestConfiguration.SCENARIO_MEMBERSHIPS::remove);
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
        // PO Q-01 (19 Dec): serviceable time, 66 h of 72 h; Q-03: A has the 90 % default target.
        assertThat(number(r, "$.availability.value")).isEqualTo(0.9167);
        assertThat(number(r, "$.availability.numerator")).isEqualTo(66.0);
        assertThat((String) json(r, "$.availability.rule")).isEqualTo("SERVICEABLE");
        assertThat(number(r, "$.availability.target")).isEqualTo(0.9);
        assertThat((Object) json(r, "$.availability.targetReason")).isNull();
        assertThat((Boolean) json(r, "$.availability.targetMet")).isTrue();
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
        // B has no rules of use, so no target: "target unavailable", never 0 % or a miss.
        assertThat((Object) json(r, "$.availability.target")).isNull();
        assertThat((String) json(r, "$.availability.targetReason"))
                .isEqualTo("TARGET_NOT_CONFIGURED");
        assertThat((Object) json(r, "$.availability.targetMet")).isNull();
    }

    @Test
    void aConfiguredTargetIsComparedAndAnEmptyOneIsUnavailable() throws Exception {
        String manager = member(Role.CLIENT_MANAGER, a, "work-wheels-client-manager");
        kpiFixture.target(a, "95");
        MockHttpServletResponse above = read(manager, PERIOD);
        assertThat(number(above, "$.availability.target")).isEqualTo(0.95);
        assertThat((Boolean) json(above, "$.availability.targetMet")).isFalse();

        kpiFixture.target(a, null);
        MockHttpServletResponse none = read(manager, PERIOD);
        assertThat((Object) json(none, "$.availability.target")).isNull();
        assertThat((String) json(none, "$.availability.targetReason"))
                .isEqualTo("TARGET_NOT_CONFIGURED");
        assertThat((Object) json(none, "$.availability.targetMet")).isNull();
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
        UUID c = kpiFixture.organization("KPI C");
        kpiFixture.vehicleSince(c, Instant.parse("2024-12-01T00:00:00Z"), "AVAILABLE", true);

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
        UUID d = kpiFixture.organization("KPI D");
        kpiFixture.vehicleSince(d, h(-72), "AVAILABLE", false);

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
