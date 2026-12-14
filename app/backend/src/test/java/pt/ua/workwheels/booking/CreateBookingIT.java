package pt.ua.workwheels.booking;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;
import pt.ua.workwheels.booking.api.QuotaUsageQuery;
import pt.ua.workwheels.booking.application.ReassignmentSweep;
import pt.ua.workwheels.fleet.api.FleetApi;
import pt.ua.workwheels.maintenance.api.VehicleBookingsQuery;
import pt.ua.workwheels.organization.api.PersonBookingsPort;
import pt.ua.workwheels.organization.api.Role;
import pt.ua.workwheels.organization.api.TenantContext;
import pt.ua.workwheels.support.OrganizationFixtures;
import pt.ua.workwheels.support.OrganizationFixtures.Org;
import pt.ua.workwheels.support.PostgresTestConfiguration;
import pt.ua.workwheels.support.TestJwtConfiguration;
import pt.ua.workwheels.support.TestTokens;

@SpringBootTest
@AutoConfigureMockMvc
@Import({PostgresTestConfiguration.class, TestJwtConfiguration.class})
class CreateBookingIT {
    @Autowired private MockMvc mvc;
    @Autowired private JdbcClient jdbc;
    @Autowired private TransactionTemplate tx;
    @Autowired private FleetApi fleet;
    @Autowired private PersonBookingsPort personBookings;
    @Autowired private VehicleBookingsQuery vehicleBookings;
    @Autowired private QuotaUsageQuery quotaUsage;
    @Autowired private ReassignmentSweep sweep;

    private OrganizationFixtures db;
    private Org org;
    private UUID hubId;
    private UUID vehicleId;
    private String employee;
    private String token;

    @BeforeEach
    void setUp() {
        db = new OrganizationFixtures(jdbc, tx);
        org = db.client("Booking Org");
        hubId = UUID.randomUUID();
        employee = db.member(org.id(), org.defaultDepartment(), Role.EMPLOYEE);
        token = TestTokens.token(employee, "work-wheels-employee");

        db.system(() -> {
            jdbc.sql(
                            "INSERT INTO hub (id, organization_id, name, location, latitude, longitude, physical_capacity, version)"
                                    + " VALUES (?, ?, 'Main Hub', 'Aveiro Campus', 40.6300, -8.6500, 10, 0)")
                    .params(hubId, org.id())
                    .update();
            jdbc.sql("UPDATE department SET quota = 2 WHERE id = ?")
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
        vehicleId =
                fleet.registerIfAbsent(
                                "WW-BK-" + UUID.randomUUID().toString().substring(0, 8),
                                "ELECTRIC_BIKE",
                                Map.of("model", "Model X"),
                                org.id(),
                                hubId)
                        .id();
    }

    private String bookingJson(UUID hub, String type, String start, int duration) {
        return """
        {"hubId":"%s","type":"%s","start":"%s","durationMinutes":%d}
        """
                .formatted(hub, type, start, duration);
    }

    @Test
    void createsBookingListsItAndEnforcesTurnaroundOverlapAndMaxDuration() throws Exception {
        Instant base =
                Instant.now().plusSeconds(7200).truncatedTo(java.time.temporal.ChronoUnit.MINUTES);
        String s1 = base.toString();

        // 121 min > default 120 -> 422 MAX_DURATION
        mvc.perform(
                        post("/api/v1/bookings")
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(bookingJson(hubId, "ELECTRIC_BIKE", s1, 121)))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("MAX_DURATION"));

        // 60 min -> 201 CONFIRMED
        mvc.perform(
                        post("/api/v1/bookings")
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                                .header("Idempotency-Key", "idem-1")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(bookingJson(hubId, "ELECTRIC_BIKE", s1, 60)))
                .andExpect(status().isCreated())
                .andExpect(header().exists(HttpHeaders.LOCATION))
                .andExpect(jsonPath("$.status").value("CONFIRMED"))
                .andExpect(jsonPath("$.vehicle.id").value(vehicleId.toString()));

        // Idempotent replay -> 200 with Idempotent-Replayed: true
        mvc.perform(
                        post("/api/v1/bookings")
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                                .header("Idempotency-Key", "idem-1")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(bookingJson(hubId, "ELECTRIC_BIKE", s1, 60)))
                .andExpect(status().isOk())
                .andExpect(header().string("Idempotent-Replayed", "true"));

        // Same key with different body -> 409 IDEMPOTENCY_KEY_REUSED
        mvc.perform(
                        post("/api/v1/bookings")
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                                .header("Idempotency-Key", "idem-1")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(bookingJson(hubId, "ELECTRIC_BIKE", s1, 30)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("IDEMPOTENCY_KEY_REUSED"));

        // 1 minute inside 10-min turnaround buffer -> 409 OVERLAP with nextFreeStart
        String overlapStart = base.plusSeconds(69 * 60L).toString();
        mvc.perform(
                        post("/api/v1/bookings")
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(bookingJson(hubId, "ELECTRIC_BIKE", overlapStart, 30)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("OVERLAP"))
                .andExpect(jsonPath("$.alternatives.nextFreeStart.start").isNotEmpty());

        // Exactly at end + 10 min turnaround -> 201
        String exactAfterBuffer = base.plusSeconds(70 * 60L).toString();
        mvc.perform(
                        post("/api/v1/bookings")
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(bookingJson(hubId, "ELECTRIC_BIKE", exactAfterBuffer, 30)))
                .andExpect(status().isCreated());

        // GET /bookings lists both and validates query parameters
        mvc.perform(get("/api/v1/bookings").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(2))
                .andExpect(jsonPath("$.total").value(2));
        mvc.perform(
                        get("/api/v1/bookings?mine=false&status=BOGUS")
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));

        // Ports reflect the bookings
        TenantContext.call(
                TenantContext.Scope.of(org.id()),
                () ->
                        tx.execute(status -> {
                            assertThat(vehicleBookings.hasUnfinishedBooking(vehicleId)).isTrue();
                            assertThat(personBookings.hasActiveTrip(employee)).isFalse();
                            assertThat(quotaUsage.usageAt(org.id(), base.plusSeconds(60)))
                                    .containsEntry(org.defaultDepartment(), 1);
                            assertThat(personBookings.cancelBookingsWithoutTrip(employee))
                                    .isEqualTo(2);
                            assertThat(vehicleBookings.hasUnfinishedBooking(vehicleId)).isFalse();
                            return null;
                        }));
    }

    @Test
    void acceptsTheExactLimitsAndRejectsDurationZeroAndOneSecondPastTheHorizon() throws Exception {
        // Separate instants so the rows cannot overlap: quota is 2 but one vehicle exists, so the
        // effective quota is 1 and only disjoint bookings are admitted in sequence.
        Instant start = Instant.now().plusSeconds(7200);
        Instant horizon = Instant.now().plus(30, java.time.temporal.ChronoUnit.DAYS);
        Instant beyond = Instant.now().plus(30, java.time.temporal.ChronoUnit.DAYS).plusSeconds(5);

        // 0 minutes is a syntax error, not a booking decision.
        mvc.perform(
                        post("/api/v1/bookings")
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(bookingJson(hubId, "ELECTRIC_BIKE", start.toString(), 0)))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.fields[0].field").value("durationMinutes"));

        // Exactly the configured maximum (120) is allowed; 121 is covered by the main scenario.
        mvc.perform(
                        post("/api/v1/bookings")
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        bookingJson(
                                                hubId,
                                                "ELECTRIC_BIKE",
                                                start.toString(),
                                                120)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.end").isNotEmpty());

        // Exactly 30 days ahead is inside the horizon; one second past it is refused.
        mvc.perform(
                        post("/api/v1/bookings")
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        bookingJson(
                                                hubId,
                                                "ELECTRIC_BIKE",
                                                horizon.toString(),
                                                30)))
                .andExpect(status().isCreated());
        mvc.perform(
                        post("/api/v1/bookings")
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        bookingJson(
                                                hubId,
                                                "ELECTRIC_BIKE",
                                                beyond.toString(),
                                                30)))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.fields[0].field").value("start"));
    }

    @Test
    void withdrawnVehicleWarningIsDerivedOnReadsAndNeverLeaksAnotherTenant() throws Exception {
        Instant start =
                Instant.now().plusSeconds(10800).truncatedTo(java.time.temporal.ChronoUnit.MINUTES);
        String body =
                mvc.perform(
                                post("/api/v1/bookings")
                                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(
                                                bookingJson(
                                                        hubId,
                                                        "ELECTRIC_BIKE",
                                                        start.toString(),
                                                        60)))
                        .andExpect(status().isCreated())
                        .andReturn()
                        .getResponse()
                        .getContentAsString();
        String bookingId = com.jayway.jsonpath.JsonPath.read(body, "$.id");

        mvc.perform(get("/api/v1/bookings/" + bookingId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.warnings").isEmpty());

        db.system(() -> {
            jdbc.sql("UPDATE vehicle SET active = false WHERE id = ?").param(vehicleId).update();
            return null;
        });
        mvc.perform(get("/api/v1/bookings").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].warnings[0]").value("VEHICLE_WITHDRAWN"));
        mvc.perform(get("/api/v1/bookings/" + bookingId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.warnings[0]").value("VEHICLE_WITHDRAWN"));

        // Active but in maintenance is the same warning; returning to service clears it.
        db.system(() -> {
            jdbc.sql("UPDATE vehicle SET active = true, state = 'MAINTENANCE' WHERE id = ?")
                    .param(vehicleId)
                    .update();
            return null;
        });
        mvc.perform(get("/api/v1/bookings/" + bookingId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(jsonPath("$.warnings[0]").value("VEHICLE_WITHDRAWN"));
        db.system(() -> {
            jdbc.sql("UPDATE vehicle SET state = 'AVAILABLE' WHERE id = ?")
                    .param(vehicleId)
                    .update();
            return null;
        });
        mvc.perform(get("/api/v1/bookings/" + bookingId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(jsonPath("$.warnings").isEmpty());

        // Allocation to another organization: the owner still sees the booking and its warning,
        // while the other organization sees neither that booking nor its vehicle.
        Org otherOrg = db.client("Warning Other Org");
        String otherEmployee =
                db.member(otherOrg.id(), otherOrg.defaultDepartment(), Role.EMPLOYEE);
        String otherToken = TestTokens.token(otherEmployee, "work-wheels-employee");
        UUID otherHub = UUID.randomUUID();
        db.system(() -> {
            jdbc.sql(
                            "INSERT INTO hub (id, organization_id, name, location, latitude, longitude, physical_capacity, version)"
                                    + " VALUES (?, ?, 'Other Warning Hub', 'Aveiro Other', 40.6300, -8.6500, 10, 0)")
                    .params(otherHub, otherOrg.id())
                    .update();
            jdbc.sql(
                            "UPDATE vehicle SET organization_id = ?, current_hub_id = ? WHERE id = ?")
                    .params(otherOrg.id(), otherHub, vehicleId)
                    .update();
            return null;
        });
        mvc.perform(get("/api/v1/bookings/" + bookingId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.warnings[0]").value("VEHICLE_WITHDRAWN"));
        mvc.perform(get("/api/v1/bookings/" + bookingId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + otherToken))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("BOOKING_NOT_FOUND"));
        mvc.perform(get("/api/v1/bookings").header(HttpHeaders.AUTHORIZATION, "Bearer " + otherToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items").isEmpty());

        db.system(() -> {
            jdbc.sql("UPDATE vehicle SET organization_id = ?, current_hub_id = ? WHERE id = ?")
                    .params(org.id(), hubId, vehicleId)
                    .update();
            return null;
        });
        mvc.perform(get("/api/v1/bookings/" + bookingId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(jsonPath("$.warnings").isEmpty());
    }

    @Test
    void foreignHubReturns404AndCrossOrgReallocatedVehicleUsesSavepointFallback() throws Exception {
        Org otherOrg = db.client("Other Org");
        UUID foreignHub = UUID.randomUUID();
        db.system(() -> {
            jdbc.sql(
                            "INSERT INTO hub (id, organization_id, name, location, latitude, longitude, physical_capacity, version)"
                                    + " VALUES (?, ?, 'Other Hub', 'Aveiro Other', 40.6300, -8.6500, 10, 0)")
                    .params(foreignHub, otherOrg.id())
                    .update();
            jdbc.sql(
                            "INSERT INTO use_rules (organization_id, max_duration_minutes, min_battery_percent,"
                                    + " turnaround_minutes, no_show_minutes, version, updated_at, updated_by)"
                                    + " VALUES (?, 120, 20, 10, 15, 0, now(), NULL)")
                    .param(otherOrg.id())
                    .update();
            return null;
        });

        Instant start =
                Instant.now().plusSeconds(10800).truncatedTo(java.time.temporal.ChronoUnit.MINUTES);
        mvc.perform(
                        post("/api/v1/bookings")
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        bookingJson(
                                                foreignHub, "ELECTRIC_BIKE", start.toString(), 60)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("HUB_NOT_FOUND"));

        // Register a second vehicle in org and book vehicleId first, then simulate cross-org
        // reallocation leaving an RLS-invisible booking on vehicleId: second vehicle wins via
        // SAVEPOINT without leaking otherOrg data.
        UUID secondVehicleId =
                fleet.registerIfAbsent(
                                "WW-BK2-" + UUID.randomUUID().toString().substring(0, 8),
                                "ELECTRIC_BIKE",
                                Map.of("model", "Model X"),
                                org.id(),
                                hubId)
                        .id();

        // Book secondVehicleId in otherOrg? Simpler: create a booking in otherOrg on a vehicle,
        // then
        // move that vehicle to org alongside a free vehicle in org!
        UUID movedVehicleId =
                fleet.registerIfAbsent(
                                "WW-MV-" + UUID.randomUUID().toString().substring(0, 8),
                                "ELECTRIC_BIKE",
                                Map.of("model", "Model X"),
                                otherOrg.id(),
                                foreignHub)
                        .id();
        String otherEmp = db.member(otherOrg.id(), otherOrg.defaultDepartment(), Role.EMPLOYEE);
        String otherTok = TestTokens.token(otherEmp, "work-wheels-employee");
        db.system(() -> {
            jdbc.sql("UPDATE department SET quota = 2 WHERE id = ?")
                    .param(otherOrg.defaultDepartment())
                    .update();
            return null;
        });
        mvc.perform(
                        post("/api/v1/bookings")
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + otherTok)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        bookingJson(
                                                foreignHub, "ELECTRIC_BIKE", start.toString(), 60)))
                .andExpect(status().isCreated());

        // Move movedVehicleId directly to org's hubId (leaving otherOrg's CONFIRMED booking
        // invisible
        // to org's RLS) and deactivate vehicleId & secondVehicleId, OR test reassignment sweep!
        assertThat(secondVehicleId).isNotNull();
        db.system(() -> {
            jdbc.sql("UPDATE vehicle SET organization_id = ?, current_hub_id = ? WHERE id = ?")
                    .params(org.id(), hubId, movedVehicleId)
                    .update();
            return null;
        });
        // Deactivate vehicleId and secondVehicleId -> sweep should see movedVehicleId, or if
        // movedVehicleId is the only one left for [start, start+60m), booking falls back or returns
        // OVERLAP cleanly without 25P02 or leaking otherOrg!
        db.system(() -> {
            jdbc.sql("UPDATE vehicle SET active = false WHERE id IN (?, ?)")
                    .params(vehicleId, secondVehicleId)
                    .update();
            return null;
        });
        mvc.perform(
                        post("/api/v1/bookings")
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(bookingJson(hubId, "ELECTRIC_BIKE", start.toString(), 60)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("OVERLAP"));

        // Re-enable secondVehicleId: movedVehicleId hits 23P01, SAVEPOINT rolls back cleanly,
        // and the booking succeeds (201) on secondVehicleId!
        db.system(() -> {
            jdbc.sql("UPDATE vehicle SET active = true WHERE id = ?")
                    .param(secondVehicleId)
                    .update();
            return null;
        });
        String fallbackBody =
                mvc.perform(
                                post("/api/v1/bookings")
                                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(
                                                bookingJson(
                                                        hubId,
                                                        "ELECTRIC_BIKE",
                                                        start.toString(),
                                                        60)))
                        .andExpect(status().isCreated())
                        .andExpect(jsonPath("$.vehicle.id").value(secondVehicleId.toString()))
                        .andReturn()
                        .getResponse()
                        .getContentAsString();
        String fallbackBookingId = com.jayway.jsonpath.JsonPath.read(fallbackBody, "$.id");

        // GET /api/v1/bookings/{id}: owner sees 200, another employee sees 404 BOOKING_NOT_FOUND.
        mvc.perform(
                        get("/api/v1/bookings/" + fallbackBookingId)
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(fallbackBookingId));
        mvc.perform(
                        get("/api/v1/bookings/" + fallbackBookingId)
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + otherTok))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("BOOKING_NOT_FOUND"));

        // Reassignment sweep: register an equivalent vehicle in otherOrg at foreignHub, then run
        // sweep -> otherOrg's booking moves from movedVehicleId to the equivalent vehicle!
        UUID otherEquivalentId =
                fleet.registerIfAbsent(
                                "WW-EQ-" + UUID.randomUUID().toString().substring(0, 8),
                                "ELECTRIC_BIKE",
                                Map.of("model", "Model X"),
                                otherOrg.id(),
                                foreignHub)
                        .id();
        sweep.runOnce();
        UUID reassignedVehicle =
                db.system(() ->
                        jdbc.sql(
                                        "SELECT vehicle_id FROM booking WHERE organization_id = ? AND status = 'CONFIRMED'")
                                .param(otherOrg.id())
                                .query(UUID.class)
                                .single());
        assertThat(reassignedVehicle).isEqualTo(otherEquivalentId);
    }
}
