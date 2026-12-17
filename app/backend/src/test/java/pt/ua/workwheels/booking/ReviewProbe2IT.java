package pt.ua.workwheels.booking;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import io.micrometer.core.instrument.MeterRegistry;
import java.time.Instant;
import java.util.List;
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

@SpringBootTest(properties = "work-wheels.booking.reassignment-sweep-ms=3600000")
@AutoConfigureMockMvc
@Import({PostgresTestConfiguration.class, TestJwtConfiguration.class})
class ReviewProbe2IT {
    @Autowired private MockMvc mvc;
    @Autowired private JdbcClient jdbc;
    @Autowired private TransactionTemplate tx;
    @Autowired private FleetApi fleet;
    @Autowired private PersonBookingsPort personBookings;
    @Autowired private VehicleBookingsQuery vehicleBookings;
    @Autowired private QuotaUsageQuery quotaUsage;
    @Autowired private ReassignmentSweep sweep;
    @Autowired private MeterRegistry meters;

    @Autowired private pt.ua.workwheels.fleet.application.VehicleService vehicleService;
    @Autowired private pt.ua.workwheels.booking.application.CreateBooking createBooking;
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

    private org.springframework.test.web.servlet.MvcResult book(String start, int min)
            throws Exception {
        return mvc.perform(
                        post("/api/v1/bookings")
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(bookingJson(hubId, "ELECTRIC_BIKE", start, min)))
                .andReturn();
    }

    private void system(String sql, Object... p) {
        db.system(() -> {
            jdbc.sql(sql).params(p).update();
            return null;
        });
    }

    private UUID vehicleOf(String id) {
        return db.system(() ->
                jdbc.sql("SELECT vehicle_id FROM booking WHERE id = ?")
                        .param(UUID.fromString(id))
                        .query(UUID.class)
                        .single());
    }

    private static String read(org.springframework.test.web.servlet.MvcResult r, String p)
            throws Exception {
        Object o = com.jayway.jsonpath.JsonPath.read(r.getResponse().getContentAsString(), p);
        return String.valueOf(o);
    }

    @Test
    void lockTimeoutOverHttpIs503() throws Exception {
        long lockSamplesBefore = meters.timer("workwheels.booking.lock_wait").count();
        String start = Instant.now().plusSeconds(86_400).toString();
        var held = new java.util.concurrent.CountDownLatch(1);
        var release = new java.util.concurrent.CountDownLatch(1);
        var pool = java.util.concurrent.Executors.newSingleThreadExecutor();
        var holder =
                pool.submit(() ->
                        db.system(() -> {
                            jdbc.sql("SELECT id FROM department WHERE id = ? FOR UPDATE")
                                    .param(org.defaultDepartment())
                                    .query(UUID.class)
                                    .single();
                            held.countDown();
                            try {
                                release.await();
                            } catch (InterruptedException e) {
                                throw new IllegalStateException(e);
                            }
                            return null;
                        }));
        held.await();
        try {
            var r =
                    mvc.perform(
                                    post("/api/v1/bookings")
                                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                                            .header("Idempotency-Key", "busy-1")
                                            .contentType(MediaType.APPLICATION_JSON)
                                            .content(
                                                    bookingJson(hubId, "ELECTRIC_BIKE", start, 30)))
                            .andReturn();
            assertThat(r.getResponse().getStatus()).isEqualTo(503);
            assertThat(meters.timer("workwheels.booking.lock_wait").count())
                    .isGreaterThan(lockSamplesBefore);
            assertThat(r.getResponse().getHeader(HttpHeaders.RETRY_AFTER)).isEqualTo("1");
            assertThat(
                            (String)
                                    com.jayway.jsonpath.JsonPath.read(
                                            r.getResponse().getContentAsString(), "$.code"))
                    .isEqualTo("BOOKING_BUSY");
            assertThat(
                            db.system(() ->
                                    jdbc.sql("SELECT count(*) FROM booking WHERE subject = ?")
                                            .param(employee)
                                            .query(Long.class)
                                            .single()))
                    .isZero();
        } catch (Exception e) {
            Throwable c = e;
            while (c.getCause() != null) c = c.getCause();
            System.out.println(
                    "PROBE http busy unhandled: "
                            + e.getClass().getSimpleName()
                            + " <- "
                            + e.getCause().getClass().getSimpleName()
                            + " <- "
                            + c.getMessage()
                            + " state="
                            + (c instanceof java.sql.SQLException q ? q.getSQLState() : ""));
            throw e;
        } finally {
            release.countDown();
            holder.get();
            pool.shutdownNow();
        }
    }

    @Test
    void quotaRefusalIsIncludedInLockWaitMetric() throws Exception {
        long lockSamplesBefore = meters.timer("workwheels.booking.lock_wait").count();
        system("UPDATE department SET quota = 0 WHERE id = ?", org.defaultDepartment());

        var response = book(Instant.now().plusSeconds(86_400).toString(), 30);

        assertThat(response.getResponse().getStatus()).isEqualTo(409);
        assertThat(read(response, "$.code")).isEqualTo("QUOTA_EXCEEDED");
        assertThat(meters.timer("workwheels.booking.lock_wait").count())
                .isGreaterThan(lockSamplesBefore);
        assertThat(
                        db.system(() ->
                                jdbc.sql("SELECT count(*) FROM booking WHERE subject = ?")
                                        .param(employee)
                                        .query(Long.class)
                                        .single()))
                .isZero();
    }

    @Test
    void quotaFastPathLockTimeoutOverHttpIs503AndLeavesNoBooking() throws Exception {
        String start = Instant.now().plusSeconds(86_400).toString();
        var held = new java.util.concurrent.CountDownLatch(1);
        var release = new java.util.concurrent.CountDownLatch(1);
        var pool = java.util.concurrent.Executors.newSingleThreadExecutor();
        var holder =
                pool.submit(() ->
                        db.system(() -> {
                            jdbc.sql("SELECT subject FROM account WHERE subject = ? FOR UPDATE")
                                    .param(employee)
                                    .query(String.class)
                                    .single();
                            held.countDown();
                            try {
                                release.await();
                            } catch (InterruptedException e) {
                                throw new IllegalStateException(e);
                            }
                            return null;
                        }));
        assertThat(held.await(10, java.util.concurrent.TimeUnit.SECONDS)).isTrue();
        try {
            var response =
                    mvc.perform(
                                    post("/api/v1/bookings")
                                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                                            .contentType(MediaType.APPLICATION_JSON)
                                            .content(
                                                    bookingJson(hubId, "ELECTRIC_BIKE", start, 30)))
                            .andReturn();
            assertThat(response.getResponse().getStatus()).isEqualTo(503);
            assertThat(response.getResponse().getHeader(HttpHeaders.RETRY_AFTER)).isEqualTo("1");
            assertThat(read(response, "$.code")).isEqualTo("BOOKING_BUSY");
            assertThat(
                            db.system(() ->
                                    jdbc.sql("SELECT count(*) FROM booking WHERE subject = ?")
                                            .param(employee)
                                            .query(Long.class)
                                            .single()))
                    .isZero();
        } finally {
            release.countDown();
            holder.get();
            pool.shutdownNow();
        }
    }

    /** Real HTTP deactivation by a fleet manager. */
    @Test
    void listenerThroughHttpDeactivation() throws Exception {
        Instant start =
                Instant.now()
                        .plusSeconds(86_400)
                        .truncatedTo(java.time.temporal.ChronoUnit.MINUTES);
        String id = read(book(start.toString(), 60), "$.id");
        UUID replacement = registerEbike("RP-HTTP");
        Long version =
                db.system(() ->
                        jdbc.sql("SELECT version FROM vehicle WHERE id = ?")
                                .param(vehicleId)
                                .query(Long.class)
                                .single());
        TenantContext.system(() -> vehicleService.deactivate(vehicleId, version, "review"));
        Boolean active =
                db.system(() ->
                        jdbc.sql("SELECT active FROM vehicle WHERE id = ?")
                                .param(vehicleId)
                                .query(Boolean.class)
                                .single());
        UUID after = vehicleOf(id);
        assertThat(active).isFalse();
        assertThat(after).isEqualTo(replacement);
    }

    @Test
    void listenerKeepsBookingWhenNoEquivalentVehicleExists() throws Exception {
        Instant start =
                Instant.now()
                        .plusSeconds(86_400)
                        .truncatedTo(java.time.temporal.ChronoUnit.MINUTES);
        String id = read(book(start.toString(), 60), "$.id");
        Long version =
                db.system(() ->
                        jdbc.sql("SELECT version FROM vehicle WHERE id = ?")
                                .param(vehicleId)
                                .query(Long.class)
                                .single());

        TenantContext.system(() -> vehicleService.deactivate(vehicleId, version, "review"));

        assertThat(vehicleOf(id)).isEqualTo(vehicleId);
        assertThat(
                        db.system(() ->
                                jdbc.sql("SELECT active FROM vehicle WHERE id = ?")
                                        .param(vehicleId)
                                        .query(Boolean.class)
                                        .single()))
                .isFalse();
    }

    @Test
    void overlapAlternativeWaitsForLaterQuotaReleaseAndCanBeBooked() throws Exception {
        Instant start =
                Instant.now()
                        .plusSeconds(86_400)
                        .truncatedTo(java.time.temporal.ChronoUnit.MINUTES);
        UUID secondDepartment = db.department(org.id(), "Alternatives second department");
        system("UPDATE department SET quota = 1 WHERE id = ?", org.defaultDepartment());
        UUID cargo =
                fleet.registerIfAbsent(
                                "ALT-CARGO-" + UUID.randomUUID().toString().substring(0, 8),
                                "CARGO_BIKE",
                                Map.of("model", "Cargo"),
                                org.id(),
                                hubId)
                        .id();
        raw(vehicleId, secondDepartment, "ELECTRIC_BIKE", start, start.plusSeconds(3_600));
        raw(
                cargo,
                org.defaultDepartment(),
                "CARGO_BIKE",
                start.plusSeconds(1_800),
                start.plusSeconds(7_200));

        var refused = book(start.toString(), 30);
        assertThat(refused.getResponse().getStatus()).isEqualTo(409);
        String proposed = read(refused, "$.alternatives.nextFreeStart.start");
        assertThat(Instant.parse(proposed)).isEqualTo(start.plusSeconds(7_200));
        assertThat(book(proposed, 30).getResponse().getStatus()).isEqualTo(201);
    }

    @Test
    void quotaAlternativeWaitsForLaterVehicleReleaseAndCanBeBooked() throws Exception {
        Instant start =
                Instant.now()
                        .plusSeconds(86_400)
                        .truncatedTo(java.time.temporal.ChronoUnit.MINUTES);
        UUID secondDepartment = db.department(org.id(), "Alternatives second department");
        system("UPDATE department SET quota = 1 WHERE id = ?", org.defaultDepartment());
        UUID cargo =
                fleet.registerIfAbsent(
                                "ALT-CARGO-" + UUID.randomUUID().toString().substring(0, 8),
                                "CARGO_BIKE",
                                Map.of("model", "Cargo"),
                                org.id(),
                                hubId)
                        .id();
        raw(cargo, org.defaultDepartment(), "CARGO_BIKE", start, start.plusSeconds(3_600));
        raw(
                vehicleId,
                secondDepartment,
                "ELECTRIC_BIKE",
                start.plusSeconds(3_000),
                start.plusSeconds(7_200));

        var refused = book(start.toString(), 30);
        assertThat(refused.getResponse().getStatus()).isEqualTo(409);
        String proposed = read(refused, "$.alternatives.nextFreeStart.start");
        assertThat(Instant.parse(proposed)).isEqualTo(start.plusSeconds(7_800));
        assertThat(book(proposed, 30).getResponse().getStatus()).isEqualTo(201);
    }

    @Test
    void otherHubAlternativeIsReturnedAndCanBeBooked() throws Exception {
        Instant start =
                Instant.now()
                        .plusSeconds(86_400)
                        .truncatedTo(java.time.temporal.ChronoUnit.MINUTES);
        UUID alternateHub = UUID.randomUUID();
        system(
                "INSERT INTO hub (id, organization_id, name, location, latitude, longitude, physical_capacity, version)"
                        + " VALUES (?, ?, 'Alternate Hub', 'Aveiro', 40.64, -8.64, 10, 0)",
                alternateHub,
                org.id());
        UUID alternateVehicle =
                fleet.registerIfAbsent(
                                "ALT-HUB-" + UUID.randomUUID().toString().substring(0, 8),
                                "ELECTRIC_BIKE",
                                Map.of("model", "Alternate"),
                                org.id(),
                                alternateHub)
                        .id();
        raw(vehicleId, org.defaultDepartment(), "ELECTRIC_BIKE", start, start.plusSeconds(3_600));

        var refused = book(start.toString(), 30);
        assertThat(refused.getResponse().getStatus()).isEqualTo(409);
        String suggestedHub = read(refused, "$.alternatives.otherHubs[0].hubId");
        assertThat(suggestedHub).isEqualTo(alternateHub.toString());
        var accepted =
                mvc.perform(
                                post("/api/v1/bookings")
                                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(
                                                bookingJson(
                                                        UUID.fromString(suggestedHub),
                                                        "ELECTRIC_BIKE",
                                                        start.toString(),
                                                        30)))
                        .andReturn();
        assertThat(accepted.getResponse().getStatus()).isEqualTo(201);
        assertThat(vehicleOf(read(accepted, "$.id"))).isEqualTo(alternateVehicle);
    }

    @Test
    void sweepKeysetPaginationDoesNotStarveBookingAfterFirstTwoHundredWithoutSubstitute() {
        Instant firstStart =
                Instant.now()
                        .plusSeconds(86_400)
                        .truncatedTo(java.time.temporal.ChronoUnit.MINUTES);
        Instant laterStart = firstStart.plusSeconds(86_400);
        system("UPDATE hub SET physical_capacity = 300 WHERE id = ?", hubId);
        List<UUID> unavailableScooters = new java.util.ArrayList<>();
        for (int i = 0; i < 200; i++) {
            UUID unavailable = registerEbike("STARVE-S" + i);
            unavailableScooters.add(unavailable);
        }
        UUID replacement = registerEbike("STARVE-REPLACEMENT");
        UUID laterBookingId =
                db.system(() -> {
                    unavailableScooters.forEach(id ->
                            jdbc.sql("UPDATE vehicle SET active = false WHERE id = ?")
                                    .param(id)
                                    .update());
                    jdbc.sql("UPDATE vehicle SET active = false WHERE id = ?")
                            .param(vehicleId)
                            .update();
                    for (int i = 0; i < unavailableScooters.size(); i++) {
                        insertRawBooking(
                                unavailableScooters.get(i),
                                "ELECTRIC_SCOOTER",
                                firstStart,
                                "starve-" + i);
                    }
                    return insertRawBooking(vehicleId, "ELECTRIC_BIKE", laterStart, "starve-later");
                });

        sweep.runOnce();

        assertThat(vehicleOf(laterBookingId.toString())).isEqualTo(replacement);
    }

    private UUID insertRawBooking(UUID vehicle, String type, Instant start, String owner) {
        UUID id = UUID.randomUUID();
        jdbc.sql(
                        "INSERT INTO booking (id, organization_id, department_id, subject, hub_id, destination_hub_id, vehicle_id, vehicle_type, status, cancel_reason, start_at, end_at, quota_end, blocked_until, no_show_deadline, rules_version, max_duration_min, min_battery_pct, no_show_min, deposit_cents, deposit_currency, client_request_id, request_fingerprint, created_at, status_changed_at, version)"
                                + " VALUES (?, ?, ?, ?, ?, NULL, ?, ?, 'CONFIRMED', NULL, ?, ?, ?, ?, ?, 0, 120, 20, 15, 0, 'EUR', NULL, NULL, now(), NULL, 0)")
                .params(
                        id,
                        org.id(),
                        org.defaultDepartment(),
                        owner,
                        hubId,
                        vehicle,
                        type,
                        java.sql.Timestamp.from(start),
                        java.sql.Timestamp.from(start.plusSeconds(3600)),
                        java.sql.Timestamp.from(start.plusSeconds(3600)),
                        java.sql.Timestamp.from(start.plusSeconds(4200)),
                        java.sql.Timestamp.from(start.plusSeconds(900)))
                .update();
        return id;
    }

    private void raw(UUID vehicle, UUID dept, String type, Instant s, Instant e) {
        system(
                "INSERT INTO booking (id, organization_id, department_id, subject, hub_id, destination_hub_id, vehicle_id, vehicle_type, status, cancel_reason, start_at, end_at, quota_end, blocked_until, no_show_deadline, rules_version, max_duration_min, min_battery_pct, no_show_min, deposit_cents, deposit_currency, client_request_id, request_fingerprint, created_at, status_changed_at, version)"
                        + " VALUES (?, ?, ?, 'raw', ?, NULL, ?, ?, 'CONFIRMED', NULL, ?, ?, ?, ?, ?, 0, 120, 20, 15, 0, 'EUR', NULL, NULL, now(), NULL, 0)",
                UUID.randomUUID(),
                org.id(),
                dept,
                hubId,
                vehicle,
                type,
                java.sql.Timestamp.from(s),
                java.sql.Timestamp.from(e),
                java.sql.Timestamp.from(e),
                java.sql.Timestamp.from(e.plusSeconds(600)),
                java.sql.Timestamp.from(s.plusSeconds(900)));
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
}
