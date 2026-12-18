package pt.ua.workwheels.booking;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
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
import org.springframework.transaction.support.TransactionTemplate;
import pt.ua.workwheels.booking.api.QuotaUsageQuery;
import pt.ua.workwheels.booking.application.CreateBooking;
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
    @TestConfiguration
    static class ControlledClockConfiguration {
        static final Instant REFERENCE =
                Instant.now().truncatedTo(java.time.temporal.ChronoUnit.MICROS);

        @Bean
        @Primary
        Clock bookingTestClock() {
            return Clock.fixed(REFERENCE, ZoneOffset.UTC);
        }
    }

    @Autowired private MockMvc mvc;
    @Autowired private JdbcClient jdbc;
    @Autowired private TransactionTemplate tx;
    @Autowired private FleetApi fleet;
    @Autowired private PersonBookingsPort personBookings;
    @Autowired private VehicleBookingsQuery vehicleBookings;
    @Autowired private QuotaUsageQuery quotaUsage;
    @Autowired private ReassignmentSweep sweep;
    @Autowired private CreateBooking createBooking;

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

        // A past start without an idempotency key is rejected during request validation.
        String past = Instant.now().minusSeconds(3600).toString();
        mvc.perform(
                        post("/api/v1/bookings")
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(bookingJson(hubId, "ELECTRIC_BIKE", past, 30)))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.fields[0].field").value("start"));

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
        // The application clock is fixed at REFERENCE here, so every instant derives from it (the
        // 30-day limit is exact).
        // Separate instants so the rows cannot overlap: quota is 2 but one vehicle exists, so the
        // effective quota is 1 and only disjoint bookings are admitted in sequence.
        Instant start = ControlledClockConfiguration.REFERENCE.plusSeconds(7200);
        Instant horizon =
                ControlledClockConfiguration.REFERENCE.plus(30, java.time.temporal.ChronoUnit.DAYS);
        Instant beyond =
                ControlledClockConfiguration.REFERENCE
                        .plus(30, java.time.temporal.ChronoUnit.DAYS)
                        .plusSeconds(5);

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
                                        bookingJson(hubId, "ELECTRIC_BIKE", start.toString(), 120)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.end").isNotEmpty());

        // Exactly 30 days ahead is inside the horizon; one second past it is refused.
        mvc.perform(
                        post("/api/v1/bookings")
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        bookingJson(
                                                hubId, "ELECTRIC_BIKE", horizon.toString(), 30)))
                .andExpect(status().isCreated());
        mvc.perform(
                        post("/api/v1/bookings")
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        bookingJson(hubId, "ELECTRIC_BIKE", beyond.toString(), 30)))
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

        mvc.perform(
                        get("/api/v1/bookings/" + bookingId)
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.warnings").isEmpty());

        UUID vehicleId = UUID.fromString(com.jayway.jsonpath.JsonPath.read(body, "$.vehicle.id"));
        db.system(() -> {
            jdbc.sql("UPDATE vehicle SET active = false WHERE id = ?").param(vehicleId).update();
            return null;
        });
        mvc.perform(get("/api/v1/bookings").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].warnings[0]").value("VEHICLE_WITHDRAWN"));
        mvc.perform(
                        get("/api/v1/bookings/" + bookingId)
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.warnings[0]").value("VEHICLE_WITHDRAWN"));

        db.system(() -> {
            jdbc.sql("UPDATE vehicle SET active = true, state = 'MAINTENANCE' WHERE id = ?")
                    .param(vehicleId)
                    .update();
            return null;
        });
        mvc.perform(
                        get("/api/v1/bookings/" + bookingId)
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(jsonPath("$.warnings[0]").value("VEHICLE_WITHDRAWN"));
        db.system(() -> {
            jdbc.sql("UPDATE vehicle SET state = 'AVAILABLE' WHERE id = ?")
                    .param(vehicleId)
                    .update();
            return null;
        });
        mvc.perform(
                        get("/api/v1/bookings/" + bookingId)
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(jsonPath("$.warnings").isEmpty());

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
            jdbc.sql("UPDATE vehicle SET organization_id = ?, current_hub_id = ? WHERE id = ?")
                    .params(otherOrg.id(), otherHub, vehicleId)
                    .update();
            return null;
        });
        mvc.perform(
                        get("/api/v1/bookings/" + bookingId)
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.warnings[0]").value("VEHICLE_WITHDRAWN"));
        mvc.perform(
                        get("/api/v1/bookings/" + bookingId)
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + otherToken))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("BOOKING_NOT_FOUND"));
        mvc.perform(
                        get("/api/v1/bookings")
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + otherToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items").isEmpty());

        db.system(() -> {
            jdbc.sql("UPDATE vehicle SET organization_id = ?, current_hub_id = ? WHERE id = ?")
                    .params(org.id(), hubId, vehicleId)
                    .update();
            return null;
        });
        mvc.perform(
                        get("/api/v1/bookings/" + bookingId)
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(jsonPath("$.warnings").isEmpty());
    }

    @Test
    void turnaroundBufferAppliesToANewBookingBeforeAnExistingBooking() throws Exception {
        Instant laterStart =
                Instant.now()
                        .plusSeconds(14_400)
                        .truncatedTo(java.time.temporal.ChronoUnit.MINUTES);
        mvc.perform(
                        post("/api/v1/bookings")
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        bookingJson(
                                                hubId, "ELECTRIC_BIKE", laterStart.toString(), 30)))
                .andExpect(status().isCreated());

        Instant nineMinuteGapStart = laterStart.minusSeconds(39 * 60L);
        mvc.perform(
                        post("/api/v1/bookings")
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        bookingJson(
                                                hubId,
                                                "ELECTRIC_BIKE",
                                                nineMinuteGapStart.toString(),
                                                30)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("OVERLAP"));

        Instant exactBufferStart = laterStart.minusSeconds(40 * 60L);
        mvc.perform(
                        post("/api/v1/bookings")
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        bookingJson(
                                                hubId,
                                                "ELECTRIC_BIKE",
                                                exactBufferStart.toString(),
                                                30)))
                .andExpect(status().isCreated());
    }

    @Test
    void departmentVehicleTypeRestrictionDoesNotAffectBookingInMvp() throws Exception {
        db.system(() -> {
            jdbc.sql(
                            "INSERT INTO department_vehicle_type_restriction (department_id, organization_id, vehicle_type)"
                                    + " VALUES (?, ?, 'ELECTRIC_BIKE')")
                    .params(org.defaultDepartment(), org.id())
                    .update();
            return null;
        });
        String start = Instant.now().plusSeconds(7200).toString();

        mvc.perform(
                        post("/api/v1/bookings")
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(bookingJson(hubId, "ELECTRIC_BIKE", start, 30)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.vehicle.id").value(vehicleId.toString()));
    }

    @Test
    void departmentQuotaRefusalDoesNotPersistAnotherBooking() throws Exception {
        fleet.registerIfAbsent(
                "WW-BK-QUOTA-" + UUID.randomUUID().toString().substring(0, 8),
                "ELECTRIC_BIKE",
                Map.of("model", "Model X"),
                org.id(),
                hubId);
        db.system(() -> {
            jdbc.sql("UPDATE department SET quota = 1 WHERE id = ?")
                    .param(org.defaultDepartment())
                    .update();
            return null;
        });
        String start =
                Instant.now()
                        .plusSeconds(14_400)
                        .truncatedTo(java.time.temporal.ChronoUnit.MINUTES)
                        .toString();

        mvc.perform(
                        post("/api/v1/bookings")
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                                .header("Idempotency-Key", "quota-first")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(bookingJson(hubId, "ELECTRIC_BIKE", start, 60)))
                .andExpect(status().isCreated());
        Map<UUID, Integer> usageAtStart =
                TenantContext.call(
                        TenantContext.Scope.of(org.id()),
                        () ->
                                tx.execute(status ->
                                        quotaUsage.usageAt(org.id(), Instant.parse(start))));
        assertThat(usageAtStart).containsEntry(org.defaultDepartment(), 1);

        mvc.perform(
                        post("/api/v1/bookings")
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                                .header("Idempotency-Key", "quota-second")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(bookingJson(hubId, "ELECTRIC_BIKE", start, 60)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("QUOTA_EXCEEDED"));
        usageAtStart =
                TenantContext.call(
                        TenantContext.Scope.of(org.id()),
                        () ->
                                tx.execute(status ->
                                        quotaUsage.usageAt(org.id(), Instant.parse(start))));
        assertThat(usageAtStart).containsEntry(org.defaultDepartment(), 1);

        mvc.perform(get("/api/v1/bookings").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(1));
    }

    @Test
    void batteryIsRequiredForNowButNotForFutureAndTheHorizonBoundaryIsExact() throws Exception {
        mvc.perform(
                        post("/api/v1/bookings")
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(bookingJson(hubId, "ELECTRIC_BIKE", "now", 30)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("VEHICLE_UNAVAILABLE"));

        Instant future =
                Instant.now()
                        .plusSeconds(86_400)
                        .truncatedTo(java.time.temporal.ChronoUnit.SECONDS);
        mvc.perform(
                        post("/api/v1/bookings")
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        bookingJson(hubId, "ELECTRIC_BIKE", future.toString(), 30)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.vehicle.id").value(vehicleId.toString()));

        Instant exactHorizon =
                ControlledClockConfiguration.REFERENCE.plus(30, java.time.temporal.ChronoUnit.DAYS);
        mvc.perform(
                        post("/api/v1/bookings")
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        bookingJson(
                                                hubId,
                                                "ELECTRIC_BIKE",
                                                exactHorizon.toString(),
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
                                                exactHorizon.plusSeconds(1).toString(),
                                                30)))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    }

    @Test
    void explicitReferenceIsImmediateAndFutureBoundaryIsFiveMinutes() throws Exception {
        Instant reference = ControlledClockConfiguration.REFERENCE;
        mvc.perform(
                        post("/api/v1/bookings")
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        bookingJson(
                                                hubId, "ELECTRIC_BIKE", reference.toString(), 30)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("VEHICLE_UNAVAILABLE"));

        mvc.perform(
                        post("/api/v1/bookings")
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        bookingJson(
                                                hubId,
                                                "ELECTRIC_BIKE",
                                                reference.plusSeconds(299).toString(),
                                                30)))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.fields[0].field").value("start"));

        fleet.registerIfAbsent(
                "BK-BOUNDARY-" + UUID.randomUUID().toString().substring(0, 8),
                "ELECTRIC_BIKE",
                Map.of("model", "Boundary vehicle"),
                org.id(),
                hubId);
        mvc.perform(
                        post("/api/v1/bookings")
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        bookingJson(
                                                hubId,
                                                "ELECTRIC_BIKE",
                                                reference.plusSeconds(300).toString(),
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
                                                reference.plusSeconds(301).toString(),
                                                30)))
                .andExpect(status().isCreated());
    }

    @Test
    void nonDefaultUseRulesControlBatteryAndArePersistedOnTheBooking() throws Exception {
        db.system(() -> {
            jdbc.sql(
                            "UPDATE use_rules SET max_duration_minutes = 90, min_battery_percent = 30, "
                                    + "turnaround_minutes = 20, no_show_minutes = 5, version = version + 1 "
                                    + "WHERE organization_id = ?")
                    .param(org.id())
                    .update();
            return null;
        });
        setBattery(vehicleId, 90);
        db.system(() -> {
            jdbc.sql(
                            "UPDATE vehicle_telemetry_state SET observed_at = ?, received_at = ? WHERE vehicle_id = ?")
                    .params(
                            java.sql.Timestamp.from(
                                    ControlledClockConfiguration.REFERENCE.minusSeconds(60)),
                            java.sql.Timestamp.from(
                                    ControlledClockConfiguration.REFERENCE.minusSeconds(60)),
                            vehicleId)
                    .update();
            return null;
        });
        mvc.perform(
                        post("/api/v1/bookings")
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(bookingJson(hubId, "ELECTRIC_BIKE", "now", 90)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("VEHICLE_UNAVAILABLE"));

        db.system(() -> {
            jdbc.sql(
                            "UPDATE vehicle_telemetry_state SET battery_percent = 25, observed_at = ?, received_at = ? "
                                    + "WHERE vehicle_id = ?")
                    .params(
                            java.sql.Timestamp.from(
                                    ControlledClockConfiguration.REFERENCE.minusSeconds(20)),
                            java.sql.Timestamp.from(
                                    ControlledClockConfiguration.REFERENCE.minusSeconds(20)),
                            vehicleId)
                    .update();
            return null;
        });
        mvc.perform(
                        post("/api/v1/bookings")
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(bookingJson(hubId, "ELECTRIC_BIKE", "now", 90)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("VEHICLE_UNAVAILABLE"));

        db.system(() -> {
            jdbc.sql("UPDATE vehicle_telemetry_state SET battery_percent = 30 WHERE vehicle_id = ?")
                    .param(vehicleId)
                    .update();
            return null;
        });
        var accepted =
                mvc.perform(
                                post("/api/v1/bookings")
                                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(bookingJson(hubId, "ELECTRIC_BIKE", "now", 90)))
                        .andExpect(status().isCreated())
                        .andReturn();
        UUID bookingId =
                UUID.fromString(
                        com.jayway.jsonpath.JsonPath.read(
                                accepted.getResponse().getContentAsString(), "$.id"));
        var snapshot =
                db.system(() ->
                        jdbc.sql(
                                        "SELECT rules_version, max_duration_min, min_battery_pct, no_show_min, blocked_until, no_show_deadline "
                                                + "FROM booking WHERE id = ?")
                                .param(bookingId)
                                .query((rs, row) ->
                                        new Object[] {
                                            rs.getLong("rules_version"),
                                            rs.getInt("max_duration_min"),
                                            rs.getInt("min_battery_pct"),
                                            rs.getInt("no_show_min"),
                                            rs.getTimestamp("blocked_until").toInstant(),
                                            rs.getTimestamp("no_show_deadline").toInstant()
                                        })
                                .single());
        assertThat(snapshot[0]).isEqualTo(1L);
        assertThat(snapshot[1]).isEqualTo(90);
        assertThat(snapshot[2]).isEqualTo(30);
        assertThat(snapshot[3]).isEqualTo(5);
        Instant acceptedStart = ControlledClockConfiguration.REFERENCE;
        assertThat(snapshot[4]).isEqualTo(acceptedStart.plusSeconds(110 * 60L));
        assertThat(snapshot[5]).isEqualTo(acceptedStart.plusSeconds(5 * 60L));
    }

    @Test
    void employeesInOneOrganizationCannotReadEachOthersBookings() throws Exception {
        String peer = db.member(org.id(), org.defaultDepartment(), Role.EMPLOYEE);
        String peerToken = TestTokens.token(peer, "work-wheels-employee");
        Instant start = ControlledClockConfiguration.REFERENCE.plusSeconds(10_800);
        String response =
                mvc.perform(
                                post("/api/v1/bookings")
                                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(
                                                bookingJson(
                                                        hubId,
                                                        "ELECTRIC_BIKE",
                                                        start.toString(),
                                                        30)))
                        .andExpect(status().isCreated())
                        .andReturn()
                        .getResponse()
                        .getContentAsString();
        String id = com.jayway.jsonpath.JsonPath.read(response, "$.id");

        mvc.perform(
                        get("/api/v1/bookings/" + id)
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + peerToken))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("BOOKING_NOT_FOUND"));
        mvc.perform(
                        get("/api/v1/bookings")
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + peerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(0));
    }

    @Test
    void concurrentRequestsWithSameIdempotencyKeyCommitOnceAndReplay() throws Exception {
        Instant start = ControlledClockConfiguration.REFERENCE.plusSeconds(10_800);
        var ready = new CountDownLatch(2);
        var go = new CountDownLatch(1);
        var pool = Executors.newFixedThreadPool(2);
        try {
            var one = pool.submit(() -> idempotentCreate(start, ready, go));
            var two = pool.submit(() -> idempotentCreate(start, ready, go));
            assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
            go.countDown();
            List<CreateBooking.Result> results =
                    List.of(one.get(15, TimeUnit.SECONDS), two.get(15, TimeUnit.SECONDS));
            assertThat(results.stream().filter(result -> !result.replayed())).hasSize(1);
            assertThat(results.stream().filter(CreateBooking.Result::replayed)).hasSize(1);
            assertThat(
                            db.system(() ->
                                    jdbc.sql(
                                                    "SELECT count(*) FROM booking WHERE subject = ? AND start_at = ?")
                                            .params(employee, java.sql.Timestamp.from(start))
                                            .query(Long.class)
                                            .single()))
                    .isEqualTo(1L);
        } finally {
            pool.shutdownNow();
        }
    }

    private CreateBooking.Result idempotentCreate(
            Instant start, CountDownLatch ready, CountDownLatch go) throws Exception {
        ready.countDown();
        if (!go.await(10, TimeUnit.SECONDS)) {
            throw new IllegalStateException("Idempotency race was not released");
        }
        return TenantContext.call(
                TenantContext.Scope.of(org.id()),
                () ->
                        createBooking.create(
                                new CreateBooking.Command(
                                        employee,
                                        org.id(),
                                        hubId,
                                        "ELECTRIC_BIKE",
                                        start.toString(),
                                        30,
                                        null,
                                        "same-key")));
    }

    @Test
    void offsetEquivalentRequestsUseTheSameInstant() throws Exception {
        fleet.registerIfAbsent(
                "WW-BK-OFFSET-" + UUID.randomUUID().toString().substring(0, 8),
                "CARGO_BIKE",
                Map.of("model", "Quota capacity vehicle"),
                org.id(),
                hubId);
        Instant start =
                Instant.now()
                        .plusSeconds(21_600)
                        .truncatedTo(java.time.temporal.ChronoUnit.SECONDS);
        String offsetStart =
                OffsetDateTime.ofInstant(start, ZoneOffset.ofHoursMinutes(5, 30)).toString();

        mvc.perform(
                        post("/api/v1/bookings")
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(bookingJson(hubId, "ELECTRIC_BIKE", offsetStart, 30)))
                .andExpect(status().isCreated())
                .andExpect(result ->
                        assertThat(
                                        Instant.parse(
                                                com.jayway.jsonpath.JsonPath.read(
                                                        result.getResponse().getContentAsString(),
                                                        "$.start")))
                                .isEqualTo(start));

        mvc.perform(
                        post("/api/v1/bookings")
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(bookingJson(hubId, "ELECTRIC_BIKE", start.toString(), 30)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("OVERLAP"));
    }

    @Test
    void aProposedAlternativeCanBeBooked() throws Exception {
        fleet.registerIfAbsent(
                "WW-BK-ALTERNATIVE-" + UUID.randomUUID().toString().substring(0, 8),
                "CARGO_BIKE",
                Map.of("model", "Quota capacity vehicle"),
                org.id(),
                hubId);
        Instant start =
                Instant.now()
                        .plusSeconds(28_800)
                        .truncatedTo(java.time.temporal.ChronoUnit.SECONDS);
        mvc.perform(
                        post("/api/v1/bookings")
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(bookingJson(hubId, "ELECTRIC_BIKE", start.toString(), 60)))
                .andExpect(status().isCreated());

        String alternative =
                mvc.perform(
                                post("/api/v1/bookings")
                                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(
                                                bookingJson(
                                                        hubId,
                                                        "ELECTRIC_BIKE",
                                                        start.plusSeconds(30 * 60L).toString(),
                                                        30)))
                        .andExpect(status().isConflict())
                        .andExpect(jsonPath("$.code").value("OVERLAP"))
                        .andExpect(jsonPath("$.alternatives.nextFreeStart.start").isNotEmpty())
                        .andReturn()
                        .getResponse()
                        .getContentAsString();
        String proposedStart =
                com.jayway.jsonpath.JsonPath.read(
                        alternative, "$.alternatives.nextFreeStart.start");

        mvc.perform(
                        post("/api/v1/bookings")
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(bookingJson(hubId, "ELECTRIC_BIKE", proposedStart, 30)))
                .andExpect(status().isCreated());
    }

    @Test
    void exactSixtyMinuteGapHasPriorityOverShorterGapRegardlessOfBattery() throws Exception {
        UUID higherBatteryVehicle = registerEbike("WW-BR20-HIGH");
        UUID thresholdVehicle = registerEbike("WW-BR20-THRESHOLD");
        Instant requestStart =
                Instant.now()
                        .plusSeconds(21_600)
                        .truncatedTo(java.time.temporal.ChronoUnit.MINUTES);
        insertPreviousBooking(higherBatteryVehicle, requestStart, 59, 10);
        insertPreviousBooking(thresholdVehicle, requestStart, 60, 10);
        setBattery(higherBatteryVehicle, 90);
        setBattery(thresholdVehicle, 40);
        setBattery(vehicleId, 20);

        mvc.perform(
                        post("/api/v1/bookings")
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        bookingJson(
                                                hubId,
                                                "ELECTRIC_BIKE",
                                                requestStart.toString(),
                                                30)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.vehicle.id").value(thresholdVehicle.toString()));
    }

    @Test
    void ineligibleLongGapDoesNotSwitchTheEligibleCandidatePriority() throws Exception {
        UUID longerEligibleGap = registerEbike("WW-BR20-ELIGIBLE-LONG");
        UUID higherBattery = registerEbike("WW-BR20-ELIGIBLE-BATTERY");
        UUID ineligibleLongGap = registerEbike("WW-BR20-INELIGIBLE-LONG");
        Instant requestStart =
                Instant.now()
                        .plusSeconds(21_600)
                        .truncatedTo(java.time.temporal.ChronoUnit.MINUTES);
        deactivate(vehicleId);
        insertPreviousBooking(longerEligibleGap, requestStart, 59, 10);
        insertPreviousBooking(higherBattery, requestStart, 58, 10);
        insertPreviousBooking(ineligibleLongGap, requestStart, 90, 10);
        insertPreviousBooking(ineligibleLongGap, requestStart.plusSeconds(5 * 60L), 0, 10);
        setBattery(longerEligibleGap, 40);
        setBattery(higherBattery, 90);
        setBattery(ineligibleLongGap, 100);

        mvc.perform(
                        post("/api/v1/bookings")
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        bookingJson(
                                                hubId,
                                                "ELECTRIC_BIKE",
                                                requestStart.toString(),
                                                30)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.vehicle.id").value(longerEligibleGap.toString()));
    }

    @Test
    void turnaroundStillExcludesFiveMinuteGapButZeroTurnaroundAllowsBatteryPriority()
            throws Exception {
        UUID fiveMinuteGap = registerEbike("WW-BR20-FIVE-MIN");
        UUID sixtyMinuteGap = registerEbike("WW-BR20-SIXTY-MIN");
        Instant requestStart =
                Instant.now()
                        .plusSeconds(21_600)
                        .truncatedTo(java.time.temporal.ChronoUnit.MINUTES);
        deactivate(vehicleId);
        insertPreviousBooking(fiveMinuteGap, requestStart, 5, 10);
        insertPreviousBooking(sixtyMinuteGap, requestStart, 60, 10);
        setBattery(fiveMinuteGap, 99);
        setBattery(sixtyMinuteGap, 40);

        mvc.perform(
                        post("/api/v1/bookings")
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        bookingJson(
                                                hubId,
                                                "ELECTRIC_BIKE",
                                                requestStart.toString(),
                                                30)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.vehicle.id").value(sixtyMinuteGap.toString()));
    }

    @Test
    void sixtyMinuteGapHasPriorityOverFiveMinuteGapWhenBothAreEligible() throws Exception {
        UUID fiveMinuteGap = registerEbike("WW-BR20-FIVE-ZERO");
        UUID sixtyMinuteGap = registerEbike("WW-BR20-SIXTY-LOW");
        Instant requestStart =
                Instant.now()
                        .plusSeconds(21_600)
                        .truncatedTo(java.time.temporal.ChronoUnit.MINUTES);
        deactivate(vehicleId);
        insertPreviousBooking(fiveMinuteGap, requestStart, 5, 0);
        insertPreviousBooking(sixtyMinuteGap, requestStart, 60, 10);
        setBattery(fiveMinuteGap, 99);
        setBattery(sixtyMinuteGap, 40);

        mvc.perform(
                        post("/api/v1/bookings")
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        bookingJson(
                                                hubId,
                                                "ELECTRIC_BIKE",
                                                requestStart.toString(),
                                                30)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.vehicle.id").value(sixtyMinuteGap.toString()));
    }

    private UUID registerEbike(String prefix) {
        return fleet.registerIfAbsent(
                        prefix + "-" + UUID.randomUUID().toString().substring(0, 8),
                        "ELECTRIC_BIKE",
                        Map.of("model", "BR20 selection"),
                        org.id(),
                        hubId)
                .id();
    }

    private void insertPreviousBooking(
            UUID previousVehicle, Instant requestStart, long gapMinutes, long turnaroundMinutes) {
        Instant previousEnd = requestStart.minusSeconds(gapMinutes * 60);
        Instant previousStart = previousEnd.minusSeconds(30 * 60L);
        db.system(() -> {
            jdbc.sql(
                            "INSERT INTO booking (id, organization_id, department_id, subject, hub_id, destination_hub_id, vehicle_id, vehicle_type, status, cancel_reason, start_at, end_at, quota_end, blocked_until, no_show_deadline, rules_version, max_duration_min, min_battery_pct, no_show_min, deposit_cents, deposit_currency, client_request_id, request_fingerprint, created_at, status_changed_at, version)"
                                    + " VALUES (?, ?, ?, ?, ?, NULL, ?, 'ELECTRIC_BIKE', 'CONFIRMED', NULL, ?, ?, ?, ?, ?, 0, 120, 20, 15, 0, 'EUR', NULL, NULL, now(), NULL, 0)")
                    .params(
                            UUID.randomUUID(),
                            org.id(),
                            org.defaultDepartment(),
                            "br20-prior-booking",
                            hubId,
                            previousVehicle,
                            java.sql.Timestamp.from(previousStart),
                            java.sql.Timestamp.from(previousEnd),
                            java.sql.Timestamp.from(previousEnd),
                            java.sql.Timestamp.from(
                                    previousEnd.plusSeconds(turnaroundMinutes * 60)),
                            java.sql.Timestamp.from(previousStart.plusSeconds(900)))
                    .update();
            return null;
        });
    }

    private void deactivate(UUID vehicle) {
        db.system(() -> {
            jdbc.sql("UPDATE vehicle SET active = false WHERE id = ?").param(vehicle).update();
            return null;
        });
    }

    private void setBattery(UUID vehicle, int percent) {
        Instant observedAt = Instant.now().minusSeconds(10);
        db.system(() -> {
            jdbc.sql(
                            "INSERT INTO vehicle_telemetry_state (vehicle_id, battery_percent, hub_id, locked, fault_codes, observed_at, received_at)"
                                    + " VALUES (?, ?, ?, false, '{}', ?, ?)")
                    .params(
                            vehicle,
                            percent,
                            hubId.toString(),
                            java.sql.Timestamp.from(observedAt),
                            java.sql.Timestamp.from(observedAt))
                    .update();
            return null;
        });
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
