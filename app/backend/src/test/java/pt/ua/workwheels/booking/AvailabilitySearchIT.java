package pt.ua.workwheels.booking;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.support.TransactionTemplate;
import pt.ua.workwheels.fleet.api.FleetApi;
import pt.ua.workwheels.organization.api.Role;
import pt.ua.workwheels.support.OrganizationFixtures;
import pt.ua.workwheels.support.OrganizationFixtures.Org;
import pt.ua.workwheels.support.PostgresTestConfiguration;
import pt.ua.workwheels.support.TestJwtConfiguration;
import pt.ua.workwheels.support.TestTokens;

/**
 * WW-29 search against real PostgreSQL and row-level security. A fixed clock makes "now", the
 * 30-day horizon and the freshness boundaries deterministic.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({
    PostgresTestConfiguration.class,
    TestJwtConfiguration.class,
    AvailabilitySearchIT.FixedClock.class
})
class AvailabilitySearchIT {
    private static final Instant NOW = Instant.parse("2026-12-14T09:00:00Z");
    private static final String ELECTRIC = "ELECTRIC_BIKE";
    private static final String CARGO = "CARGO_BIKE";

    @TestConfiguration(proxyBeanMethods = false)
    static class FixedClock {
        @Bean
        @Primary
        Clock fixedClock() {
            return Clock.fixed(NOW, ZoneOffset.UTC);
        }
    }

    @Autowired private MockMvc mvc;
    @Autowired private JdbcClient jdbc;
    @Autowired private TransactionTemplate tx;
    @Autowired private FleetApi fleet;

    private OrganizationFixtures db;
    private Org org;
    private UUID hub;
    private UUID hubNear;
    private UUID hubFar;
    private String employee;
    private String token;

    @BeforeEach
    void setUp() {
        db = new OrganizationFixtures(jdbc, tx);
        org = db.client("Search Org");
        employee = db.member(org.id(), org.defaultDepartment(), Role.EMPLOYEE);
        token = TestTokens.token(employee, "work-wheels-employee");
        hub = hub("Outpatient Clinic", 40.6300, -8.6500);
        hubNear = hub("Main Building", 40.6310, -8.6500);
        hubFar = hub("Warehouse", 40.6400, -8.6500);
        db.system(() -> {
            jdbc.sql("UPDATE department SET quota = 5 WHERE id = ?")
                    .param(org.defaultDepartment())
                    .update();
            jdbc.sql(
                            "INSERT INTO use_rules (organization_id, max_duration_minutes, min_battery_percent,"
                                    + " turnaround_minutes, no_show_minutes, version, updated_at, updated_by)"
                                    + " VALUES (?, 120, 20, 10, 15, 0, now(), NULL)")
                    .param(org.id())
                    .update();
            return null;
        });
    }

    private UUID hub(String name, double latitude, double longitude) {
        UUID id = UUID.randomUUID();
        db.system(() -> {
            jdbc.sql(
                            "INSERT INTO hub (id, organization_id, name, location, latitude, longitude,"
                                    + " physical_capacity, version) VALUES (?, ?, ?, ?, ?, ?, 20, 0)")
                    .params(id, org.id(), name + " " + id, "Aveiro", latitude, longitude)
                    .update();
            return null;
        });
        return id;
    }

    private UUID vehicle(String identifier, String type, UUID atHub) {
        return fleet.registerIfAbsent(
                        identifier + "-" + UUID.randomUUID().toString().substring(0, 8),
                        type,
                        Map.of("model", "Model X"),
                        org.id(),
                        atHub)
                .id();
    }

    private void telemetry(UUID vehicleId, int percent, Instant observedAt) {
        db.system(() -> {
            jdbc.sql(
                            "INSERT INTO vehicle_telemetry_state (vehicle_id, battery_percent, hub_id, locked,"
                                    + " fault_codes, observed_at, received_at)"
                                    + " VALUES (?, ?, ?, false, '{}', ?, ?)")
                    .params(
                            vehicleId,
                            percent,
                            hub.toString(),
                            java.sql.Timestamp.from(observedAt),
                            java.sql.Timestamp.from(NOW))
                    .update();
            return null;
        });
    }

    private void setVehicle(UUID id, boolean active, String state) {
        db.system(() -> {
            jdbc.sql("UPDATE vehicle SET active = ?, state = ? WHERE id = ?")
                    .params(active, state, id)
                    .update();
            return null;
        });
    }

    private ResultActions search(UUID hubId, String type, String start, int minutes)
            throws Exception {
        return mvc.perform(
                get("/api/v1/availability")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .param("hubId", hubId.toString())
                        .param("type", type)
                        .param("start", start)
                        .param("durationMinutes", String.valueOf(minutes)));
    }

    private MockHttpServletRequestBuilder searchRaw() {
        return get("/api/v1/availability").header(HttpHeaders.AUTHORIZATION, "Bearer " + token);
    }

    private String bookingJson(UUID hubId, String type, Instant start, int minutes) {
        return """
        {"hubId":"%s","type":"%s","start":"%s","durationMinutes":%d}
        """
                .formatted(hubId, type, start, minutes);
    }

    private void book(UUID hubId, String type, Instant start, int minutes) throws Exception {
        mvc.perform(
                        post("/api/v1/bookings")
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(bookingJson(hubId, type, start, minutes)))
                .andExpect(status().isCreated());
    }

    @Test
    void listsEligibleVehiclesInBookingRankingWithoutInternalIdsAndHidesInactiveOnes()
            throws Exception {
        UUID best = vehicle("EB-A", ELECTRIC, hub);
        UUID second = vehicle("EB-B", ELECTRIC, hub);
        UUID unknown = vehicle("EB-C", ELECTRIC, hub);
        UUID inactive = vehicle("EB-D", ELECTRIC, hub);
        UUID maintenance = vehicle("EB-E", ELECTRIC, hub);
        UUID retired = vehicle("EB-F", ELECTRIC, hub);
        UUID otherType = vehicle("CB-A", CARGO, hub);
        telemetry(best, 80, NOW.minusSeconds(5));
        telemetry(second, 60, NOW.minusSeconds(5));
        telemetry(inactive, 90, NOW.minusSeconds(5));
        telemetry(maintenance, 90, NOW.minusSeconds(5));
        telemetry(retired, 90, NOW.minusSeconds(5));
        telemetry(otherType, 90, NOW.minusSeconds(5));
        setVehicle(inactive, false, "AVAILABLE");
        setVehicle(maintenance, true, "MAINTENANCE");
        setVehicle(retired, true, "RETIRED");

        Instant start = NOW.plusSeconds(7200);
        String body =
                search(hub, ELECTRIC, start.toString(), 60)
                        .andExpect(status().isOk())
                        .andExpect(header().string("Cache-Control", "no-store"))
                        .andExpect(jsonPath("$.hubId").value(hub.toString()))
                        .andExpect(jsonPath("$.type").value(ELECTRIC))
                        .andExpect(jsonPath("$.start").value(start.toString()))
                        .andExpect(jsonPath("$.end").value(start.plusSeconds(3600).toString()))
                        .andExpect(jsonPath("$.evaluatedAt").isNotEmpty())
                        .andExpect(jsonPath("$.reason").doesNotExist())
                        .andExpect(jsonPath("$.alternatives").doesNotExist())
                        .andExpect(jsonPath("$.vehicles.length()").value(3))
                        .andExpect(jsonPath("$.vehicles[0].identifier").value(identifierOf(best)))
                        .andExpect(jsonPath("$.vehicles[0].batteryPercent").value(80))
                        .andExpect(jsonPath("$.vehicles[0].batteryUnknown").value(false))
                        .andExpect(jsonPath("$.vehicles[0].batteryObservedAt").isNotEmpty())
                        .andExpect(jsonPath("$.vehicles[1].batteryPercent").value(60))
                        .andExpect(
                                jsonPath("$.vehicles[2].identifier").value(identifierOf(unknown)))
                        .andExpect(jsonPath("$.vehicles[2].batteryPercent").doesNotExist())
                        .andExpect(jsonPath("$.vehicles[2].batteryUnknown").value(true))
                        .andExpect(jsonPath("$.vehicles[2].batteryObservedAt").doesNotExist())
                        .andExpect(jsonPath("$.vehicles[0].vehicleId").doesNotExist())
                        .andReturn()
                        .getResponse()
                        .getContentAsString();
        assertThat(body).doesNotContain(best.toString());

        // The same state and the same four inputs: booking accepts and picks the first listed
        // vehicle (BR20/FR-011), then the search reflects the new booking.
        mvc.perform(
                        post("/api/v1/bookings")
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(bookingJson(hub, ELECTRIC, start, 60)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.vehicle.id").value(best.toString()));
        search(hub, ELECTRIC, start.toString(), 60)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.vehicles.length()").value(2));

        // Immediate use needs a fresh, known battery: EB-C never reported and is not listed.
        search(hub, ELECTRIC, "now", 30)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.start").value(NOW.toString()))
                .andExpect(jsonPath("$.end").value(NOW.plusSeconds(1800).toString()))
                .andExpect(jsonPath("$.vehicles.length()").value(2))
                .andExpect(jsonPath("$.vehicles[0].identifier").value(identifierOf(best)))
                .andExpect(jsonPath("$.vehicles[0].batteryPercent").value(80))
                .andExpect(jsonPath("$.vehicles[1].identifier").value(identifierOf(second)))
                .andExpect(jsonPath("$.vehicles[1].batteryPercent").value(60));
    }

    @Test
    void immediateBatteryThresholdAndFreshnessFollowTheBookingRules() throws Exception {
        UUID below = vehicle("EB-19", ELECTRIC, hub);
        UUID equal = vehicle("EB-20", ELECTRIC, hub);
        UUID stale = vehicle("EB-STALE", ELECTRIC, hub);
        UUID never = vehicle("EB-NEVER", ELECTRIC, hub);
        telemetry(below, 19, NOW.minusSeconds(5));
        telemetry(equal, 20, NOW.minusSeconds(5));
        telemetry(stale, 80, NOW.minusSeconds(3600));

        search(hub, ELECTRIC, "now", 30)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.vehicles.length()").value(1))
                .andExpect(jsonPath("$.vehicles[0].identifier").value(identifierOf(equal)))
                .andExpect(jsonPath("$.vehicles[0].batteryPercent").value(20))
                .andExpect(jsonPath("$.vehicles[0].batteryUnknown").value(false));

        // A future start never filters on the battery and never predicts it: 19 is shown as 19,
        // stale and never-reported readings are "unknown" with no number.
        search(hub, ELECTRIC, NOW.plusSeconds(7200).toString(), 60)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.vehicles.length()").value(4))
                .andExpect(jsonPath("$.vehicles[0].identifier").value(identifierOf(equal)))
                .andExpect(jsonPath("$.vehicles[1].identifier").value(identifierOf(below)))
                .andExpect(jsonPath("$.vehicles[1].batteryPercent").value(19))
                .andExpect(jsonPath("$.vehicles[2].identifier").value(identifierOf(never)))
                .andExpect(jsonPath("$.vehicles[2].batteryUnknown").value(true))
                .andExpect(jsonPath("$.vehicles[2].batteryPercent").doesNotExist())
                .andExpect(jsonPath("$.vehicles[2].batteryObservedAt").doesNotExist())
                .andExpect(jsonPath("$.vehicles[3].identifier").value(identifierOf(stale)))
                .andExpect(jsonPath("$.vehicles[3].batteryUnknown").value(true))
                .andExpect(jsonPath("$.vehicles[3].batteryObservedAt").isNotEmpty());
    }

    @Test
    void turnaroundIsTheSameAsBookingElevenOhNineRefusedElevenTenAccepted() throws Exception {
        UUID only = vehicle("EB-TURN", ELECTRIC, hub);
        // Effective quota is min(configured, allocated vehicles). A second allocated vehicle at
        // another hub keeps quota headroom while this hub has no free vehicle, so the trial
        // isolates the turnaround rule instead of the quota precedence.
        vehicle("EB-TURN-ELSEWHERE", ELECTRIC, hubNear);
        Instant bookingStart = NOW.plusSeconds(7200);
        book(hub, ELECTRIC, bookingStart, 60);

        // The booking blocks until 12:10 (11:00 + 60 minutes + 10-minute turnaround).
        Instant nine = bookingStart.plusSeconds(3600 + 540);
        search(hub, ELECTRIC, nine.toString(), 30)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.vehicles").isEmpty())
                .andExpect(jsonPath("$.reason").value("NO_VEHICLE_AVAILABLE"))
                .andExpect(
                        jsonPath("$.alternatives.nextFreeStart.start")
                                .value(bookingStart.plusSeconds(4200).toString()))
                .andExpect(
                        jsonPath("$.alternatives.nextFreeStart.end")
                                .value(bookingStart.plusSeconds(4200 + 1800).toString()))
                .andExpect(jsonPath("$.alternatives.nextFreeStart.vehicleCount").value(1));

        Instant ten = bookingStart.plusSeconds(4200);
        search(hub, ELECTRIC, ten.toString(), 30)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.vehicles.length()").value(1))
                .andExpect(jsonPath("$.vehicles[0].identifier").value(identifierOf(only)));

        // The search also refuses the booked interval and an interval that only touches its
        // turnaround buffer.
        search(hub, ELECTRIC, bookingStart.toString(), 60)
                .andExpect(jsonPath("$.vehicles").isEmpty())
                .andExpect(jsonPath("$.reason").value("NO_VEHICLE_AVAILABLE"));
        search(hub, ELECTRIC, bookingStart.plusSeconds(3599).toString(), 30)
                .andExpect(jsonPath("$.vehicles").isEmpty());
    }

    @Test
    void quotaExceededTakesPrecedenceAndOffersNoOtherHub() throws Exception {
        vehicle("EB-Q1", ELECTRIC, hub);
        vehicle("EB-Q2", ELECTRIC, hub);
        vehicle("EB-Q3", ELECTRIC, hubNear);
        db.system(() -> {
            jdbc.sql("UPDATE department SET quota = 1 WHERE id = ?")
                    .param(org.defaultDepartment())
                    .update();
            return null;
        });
        Instant start = NOW.plusSeconds(3600);
        book(hub, ELECTRIC, start, 60);
        String blockedStart = start.plusSeconds(1800).toString();

        search(hub, ELECTRIC, blockedStart, 30)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.vehicles").isEmpty())
                .andExpect(jsonPath("$.reason").value("QUOTA_EXCEEDED"))
                .andExpect(jsonPath("$.alternatives.otherHubs").isEmpty())
                .andExpect(
                        jsonPath("$.alternatives.nextFreeStart.start")
                                .value(start.plusSeconds(3600).toString()))
                .andExpect(jsonPath("$.alternatives.nextFreeStart.vehicleCount").value(1));

        // Another hub does not help a department-level quota refusal.
        search(hubNear, ELECTRIC, blockedStart, 30)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.reason").value("QUOTA_EXCEEDED"))
                .andExpect(jsonPath("$.alternatives.otherHubs").isEmpty());

        // Adjacent unbuffered intervals do not count towards quota, and the vehicle's turnaround
        // has elapsed: the same search now lists a vehicle.
        search(hub, ELECTRIC, start.plusSeconds(4200).toString(), 30)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.vehicles.length()").value(2));
    }

    @Test
    void ineligibleMaintenanceInactiveRetiredInUseAndRelocatingVehiclesAreNeverOffered()
            throws Exception {
        UUID free = vehicle("EB-FREE", ELECTRIC, hub);
        UUID maintenance = vehicle("EB-MAINT", ELECTRIC, hub);
        UUID inactive = vehicle("EB-OFF", ELECTRIC, hub);
        UUID retired = vehicle("EB-RET", ELECTRIC, hub);
        UUID inUse = vehicle("EB-USE", ELECTRIC, hub);
        UUID relocating = vehicle("EB-MOVE", ELECTRIC, hub);
        setVehicle(inactive, false, "AVAILABLE");
        setVehicle(retired, true, "RETIRED");
        setVehicle(inUse, true, "IN_USE");
        setVehicle(maintenance, true, "MAINTENANCE");
        db.system(() -> {
            jdbc.sql(
                            "UPDATE vehicle SET current_hub_id = NULL, relocating_to_hub_id = ? WHERE id = ?")
                    .params(hubNear, relocating)
                    .update();
            return null;
        });

        Instant start = NOW.plusSeconds(7200);
        search(hub, ELECTRIC, start.toString(), 60)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.vehicles.length()").value(1))
                .andExpect(jsonPath("$.vehicles[0].identifier").value(identifierOf(free)));

        // A type the department may not use is an empty 200, not a refusal with suggestions.
        db.system(() -> {
            jdbc.sql(
                            "INSERT INTO department_vehicle_type_restriction (department_id, organization_id,"
                                    + " vehicle_type) VALUES (?, ?, ?)")
                    .params(org.defaultDepartment(), org.id(), ELECTRIC)
                    .update();
            return null;
        });
        search(hub, ELECTRIC, start.toString(), 60)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.vehicles").isEmpty())
                .andExpect(jsonPath("$.reason").value("NO_VEHICLE_AVAILABLE"))
                .andExpect(jsonPath("$.alternatives").doesNotExist());

        mvc.perform(
                        get("/api/v1/availability/options")
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.eligibleTypes.length()").value(1))
                .andExpect(jsonPath("$.eligibleTypes[0]").value(CARGO))
                .andExpect(jsonPath("$.maxDurationMinutes").value(120))
                .andExpect(jsonPath("$.horizonDays").value(30));
    }

    @Test
    void otherHubsAreNearestFirstAndNeverCrossTheTenantBoundary() throws Exception {
        // The requested hub has no vehicle; the near and far hubs each have one. Another
        // organization's hub has one too and must never appear.
        vehicle("EB-NEAR", ELECTRIC, hubNear);
        vehicle("EB-FAR", ELECTRIC, hubFar);
        Org other = db.client("Other Search Org");
        UUID otherHub = UUID.randomUUID();
        db.system(() -> {
            jdbc.sql(
                            "INSERT INTO hub (id, organization_id, name, location, latitude, longitude,"
                                    + " physical_capacity, version) VALUES (?, ?, 'Other Hub', 'Aveiro',"
                                    + " 40.6301, -8.6500, 10, 0)")
                    .params(otherHub, other.id())
                    .update();
            jdbc.sql(
                            "INSERT INTO use_rules (organization_id, max_duration_minutes, min_battery_percent,"
                                    + " turnaround_minutes, no_show_minutes, version, updated_at, updated_by)"
                                    + " VALUES (?, 120, 20, 10, 15, 0, now(), NULL)")
                    .param(other.id())
                    .update();
            return null;
        });
        fleet.registerIfAbsent(
                "EB-OTHER-" + UUID.randomUUID().toString().substring(0, 8),
                ELECTRIC,
                Map.of("model", "Model X"),
                other.id(),
                otherHub);

        Instant start = NOW.plusSeconds(7200);
        search(hub, ELECTRIC, start.toString(), 60)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.vehicles").isEmpty())
                .andExpect(jsonPath("$.reason").value("NO_VEHICLE_AVAILABLE"))
                .andExpect(jsonPath("$.alternatives.otherHubs.length()").value(2))
                .andExpect(jsonPath("$.alternatives.otherHubs[0].hubId").value(hubNear.toString()))
                .andExpect(jsonPath("$.alternatives.otherHubs[0].name").isNotEmpty())
                .andExpect(jsonPath("$.alternatives.otherHubs[0].vehicleCount").value(1))
                .andExpect(jsonPath("$.alternatives.otherHubs[1].hubId").value(hubFar.toString()));

        // An employee of the other organization cannot use this hub at all: no existence leak.
        String otherEmployee = db.member(other.id(), other.defaultDepartment(), Role.EMPLOYEE);
        String otherToken = TestTokens.token(otherEmployee, "work-wheels-employee");
        mvc.perform(
                        get("/api/v1/availability")
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + otherToken)
                                .param("hubId", hub.toString())
                                .param("type", ELECTRIC)
                                .param("start", start.toString())
                                .param("durationMinutes", "60"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("HUB_NOT_FOUND"));
    }

    @Test
    void validatesEveryParameterBeforeAnyLookupAndRefusesOtherRoles() throws Exception {
        Instant start = NOW.plusSeconds(7200);
        String[] fields = {"hubId", "type", "start", "durationMinutes"};
        var result =
                mvc.perform(searchRaw())
                        .andExpect(status().isUnprocessableContent())
                        .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                        .andExpect(jsonPath("$.fields.length()").value(fields.length))
                        .andReturn();
        List<String> names =
                JsonPath.read(result.getResponse().getContentAsString(), "$.fields[*].field");
        assertThat(names).containsExactlyInAnyOrder(fields);

        // All wrong fields are reported together, including a too-long duration.
        mvc.perform(
                        searchRaw()
                                .param("hubId", "not-a-uuid")
                                .param("type", "HOVERBOARD")
                                .param("start", NOW.minusSeconds(60).toString())
                                .param("durationMinutes", "121"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.fields.length()").value(4));

        mvc.perform(
                        searchRaw()
                                .param("hubId", hub.toString())
                                .param("type", ELECTRIC)
                                .param("start", start.toString())
                                .param("durationMinutes", "0"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.fields[0].field").value("durationMinutes"));

        // No offset is not an instant; the horizon is exactly 30 days (30 days + 1 second out).
        mvc.perform(
                        searchRaw()
                                .param("hubId", hub.toString())
                                .param("type", ELECTRIC)
                                .param("start", "2026-12-15T14:00:00")
                                .param("durationMinutes", "60"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.fields[0].field").value("start"));
        mvc.perform(
                        searchRaw()
                                .param("hubId", hub.toString())
                                .param("type", ELECTRIC)
                                .param("start", NOW.plusSeconds(30 * 86400L + 1).toString())
                                .param("durationMinutes", "60"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        search(hub, ELECTRIC, NOW.plusSeconds(30 * 86400L).toString(), 60)
                .andExpect(status().isOk());

        mvc.perform(
                        searchRaw()
                                .param("hubId", hub.toString())
                                .param("type", ELECTRIC)
                                .param("start", start.toString())
                                .param("durationMinutes", "121"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("MAX_DURATION"))
                .andExpect(jsonPath("$.fields[0].field").value("durationMinutes"));

        mvc.perform(
                        searchRaw()
                                .param("hubId", UUID.randomUUID().toString())
                                .param("type", ELECTRIC)
                                .param("start", start.toString())
                                .param("durationMinutes", "60"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("HUB_NOT_FOUND"));

        // 401, 403 (wrong role), 403 (employee without a department).
        mvc.perform(
                        get("/api/v1/availability")
                                .param("hubId", hub.toString())
                                .param("type", ELECTRIC)
                                .param("start", start.toString())
                                .param("durationMinutes", "60"))
                .andExpect(status().isUnauthorized());

        String manager = db.member(org.id(), org.defaultDepartment(), Role.CLIENT_MANAGER);
        mvc.perform(
                        get("/api/v1/availability")
                                .header(
                                        HttpHeaders.AUTHORIZATION,
                                        "Bearer "
                                                + TestTokens.token(
                                                        manager, "work-wheels-client-manager"))
                                .param("hubId", hub.toString())
                                .param("type", ELECTRIC)
                                .param("start", start.toString())
                                .param("durationMinutes", "60"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ACCESS_DENIED"));

        String noDepartment = db.member(org.id(), null, Role.EMPLOYEE);
        mvc.perform(
                        get("/api/v1/availability")
                                .header(
                                        HttpHeaders.AUTHORIZATION,
                                        "Bearer "
                                                + TestTokens.token(
                                                        noDepartment, "work-wheels-employee"))
                                .param("hubId", hub.toString())
                                .param("type", ELECTRIC)
                                .param("start", start.toString())
                                .param("durationMinutes", "60"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ACCESS_DENIED"));

        // FR-018: the inventory route keeps its own roles and shape.
        mvc.perform(get("/api/v1/vehicles").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isForbidden());
        mvc.perform(
                        get("/api/v1/vehicles?ignored=1")
                                .header(
                                        HttpHeaders.AUTHORIZATION,
                                        "Bearer "
                                                + TestTokens.token(
                                                        manager, "work-wheels-client-manager")))
                .andExpect(status().isOk());
    }

    @Test
    void concurrentSearchAndBookingNeverFailAndTheFinalSearchReflectsTheBooking() throws Exception {
        vehicle("EB-RACE", ELECTRIC, hub);
        Instant start = NOW.plusSeconds(10800);
        int searchers = 7;
        ExecutorService pool = Executors.newFixedThreadPool(searchers + 1);
        CyclicBarrier barrier = new CyclicBarrier(searchers + 1);
        try {
            List<Callable<Integer>> tasks = new ArrayList<>();
            tasks.add(() -> {
                barrier.await();
                return mvc.perform(
                                post("/api/v1/bookings")
                                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                                        .header("Idempotency-Key", "race-search")
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(bookingJson(hub, ELECTRIC, start, 60)))
                        .andReturn()
                        .getResponse()
                        .getStatus();
            });
            for (int i = 0; i < searchers; i++) {
                tasks.add(() -> {
                    barrier.await();
                    var response =
                            search(hub, ELECTRIC, start.toString(), 60)
                                    .andExpect(status().isOk())
                                    .andReturn()
                                    .getResponse();
                    int count = JsonPath.read(response.getContentAsString(), "$.vehicles.length()");
                    assertThat(count).isBetween(0, 1);
                    return response.getStatus();
                });
            }
            List<Future<Integer>> results = pool.invokeAll(tasks);
            List<Integer> statuses = new ArrayList<>();
            for (Future<Integer> result : results) {
                statuses.add(result.get());
            }
            assertThat(statuses).filteredOn(s -> s == 200 || s == 201).hasSize(searchers + 1);
            assertThat(statuses).filteredOn(s -> s == 201).hasSize(1);
        } finally {
            pool.shutdownNow();
        }
        search(hub, ELECTRIC, start.toString(), 60)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.vehicles").isEmpty());
        mvc.perform(get("/api/v1/bookings").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(1));
    }

    private String identifierOf(UUID vehicleId) {
        return db.system(() ->
                jdbc.sql("SELECT identifier FROM vehicle WHERE id = ?")
                        .param(vehicleId)
                        .query(String.class)
                        .single());
    }
}
