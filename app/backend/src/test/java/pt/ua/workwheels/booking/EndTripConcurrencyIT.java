package pt.ua.workwheels.booking;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import io.micrometer.core.instrument.MeterRegistry;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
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
import pt.ua.workwheels.booking.api.CompletedTrips;
import pt.ua.workwheels.booking.application.EndTripService;
import pt.ua.workwheels.booking.application.ReassignmentSweep;
import pt.ua.workwheels.booking.application.TripStartException;
import pt.ua.workwheels.booking.domain.TripStatus;
import pt.ua.workwheels.organization.api.TenantContext;
import pt.ua.workwheels.support.HubFixtures;
import pt.ua.workwheels.support.OrganizationFixtures;
import pt.ua.workwheels.support.OrganizationFixtures.Org;
import pt.ua.workwheels.support.PostgresTestConfiguration;
import pt.ua.workwheels.support.TestJwtConfiguration;
import pt.ua.workwheels.support.TestTokens;

/** Concurrent end requests exercise booking → trip → vehicle locking in the real database. */
@SpringBootTest
@AutoConfigureMockMvc
@Import({PostgresTestConfiguration.class, TestJwtConfiguration.class})
class EndTripConcurrencyIT {
    @Autowired private MockMvc mvc;
    @Autowired private EndTripService endTrip;
    @Autowired private CompletedTrips completedTrips;
    @Autowired private JdbcClient jdbc;
    @Autowired private TransactionTemplate tx;
    @Autowired private MeterRegistry meters;
    @Autowired private ReassignmentSweep reassignmentSweep;

    private OrganizationFixtures organizations;
    private HubFixtures fixtures;
    private ExecutorService pool;
    private Org org;
    private Org otherOrg;
    private UUID hubId;
    private UUID otherHubId;
    private UUID vehicleId;
    private UUID bookingId;
    private UUID tripId;
    private String subject;
    private String otherSubject;
    private String secondSubject;

    @BeforeEach
    void setUp() {
        organizations = new OrganizationFixtures(jdbc, tx);
        fixtures = new HubFixtures(jdbc, tx);
        pool = Executors.newFixedThreadPool(2);
        org = organizations.client("WW-88 concurrent end");
        otherOrg = organizations.client("WW-88 other tenant");
        hubId = fixtures.hub(org.id(), "Return", 1);
        otherHubId = fixtures.hub(otherOrg.id(), "Foreign return", 1);
        vehicleId = fixtures.vehicle(org.id(), "IN_USE", true, null);
        subject = "ww88-" + UUID.randomUUID();
        organizations.member(
                subject,
                org.id(),
                org.defaultDepartment(),
                pt.ua.workwheels.organization.api.Role.EMPLOYEE);
        secondSubject =
                organizations.member(
                        org.id(),
                        org.defaultDepartment(),
                        pt.ua.workwheels.organization.api.Role.EMPLOYEE);
        otherSubject =
                organizations.member(
                        otherOrg.id(),
                        otherOrg.defaultDepartment(),
                        pt.ua.workwheels.organization.api.Role.EMPLOYEE);
        bookingId = UUID.randomUUID();
        tripId = UUID.randomUUID();
        Instant now = Instant.now().truncatedTo(java.time.temporal.ChronoUnit.MICROS);
        organizations.system(() -> {
            jdbc.sql(
                            "INSERT INTO booking (id, organization_id, department_id, subject, hub_id, vehicle_id, vehicle_type,"
                                    + " status, start_at, end_at, quota_end, blocked_until, no_show_deadline, rules_version,"
                                    + " max_duration_min, min_battery_pct, no_show_min, deposit_cents, deposit_currency, status_changed_at)"
                                    + " VALUES (?, ?, ?, ?, ?, ?, 'ELECTRIC_BIKE', 'STARTED', ?, ?, ?, ?, ?, 0,"
                                    + " 120, 20, 15, 2500, 'EUR', ?)")
                    .params(
                            bookingId,
                            org.id(),
                            org.defaultDepartment(),
                            subject,
                            hubId,
                            vehicleId,
                            Timestamp.from(now.minusSeconds(3600)),
                            Timestamp.from(now.plusSeconds(3600)),
                            Timestamp.from(now.plusSeconds(3600)),
                            Timestamp.from(now.plusSeconds(3600)),
                            Timestamp.from(now.minusSeconds(1800)),
                            Timestamp.from(now))
                    .update();
            jdbc.sql(
                            "INSERT INTO trip (id, organization_id, booking_id, subject, department_id, vehicle_id,"
                                    + " status, start_requested_at, actual_start, planned_end, start_hub_id, version)"
                                    + " VALUES (?, ?, ?, ?, ?, ?, 'IN_PROGRESS', ?, ?, ?, ?, 0)")
                    .params(
                            tripId,
                            org.id(),
                            bookingId,
                            subject,
                            org.defaultDepartment(),
                            vehicleId,
                            Timestamp.from(now.minusSeconds(3600)),
                            Timestamp.from(now.minusSeconds(3600)),
                            Timestamp.from(now.plusSeconds(3600)),
                            hubId)
                    .update();
            return null;
        });
    }

    @AfterEach
    void tearDown() {
        pool.shutdownNow();
    }

    @Test
    void simultaneousEndRequestsCompleteAndReturnTheTripExactlyOnce() throws Exception {
        CyclicBarrier barrier = new CyclicBarrier(2);
        Future<EndTripService.Result> first = pool.submit(() -> endAfter(barrier));
        Future<EndTripService.Result> second = pool.submit(() -> endAfter(barrier));

        EndTripService.Result one = first.get(20, TimeUnit.SECONDS);
        EndTripService.Result two = second.get(20, TimeUnit.SECONDS);
        int endedTransitions =
                fixtures.in(
                        TenantContext.Scope.of(org.id()),
                        () ->
                                jdbc.sql(
                                                "SELECT count(*)::int FROM vehicle_lifecycle_change WHERE vehicle_id=? AND cause='TRIP_ENDED'")
                                        .param(vehicleId)
                                        .query(Integer.class)
                                        .single());

        assertThat(one.trip().status()).isEqualTo(TripStatus.COMPLETED);
        assertThat(two.trip().id()).isEqualTo(one.trip().id());
        assertThat(two.trip().status()).isEqualTo(TripStatus.COMPLETED);
        assertThat(two.trip().endHubId()).isEqualTo(one.trip().endHubId());
        assertThat(endedTransitions).isEqualTo(1);
        assertThat(fixtures.occupancy(hubId)).isEqualTo(1);
        assertThat(state()).isEqualTo("AVAILABLE");
    }

    @Test
    void tripOwnedByAnotherOrganizationIsHiddenFromEndRequests() {
        assertThatThrownBy(() ->
                        TenantContext.call(
                                TenantContext.Scope.of(otherOrg.id()),
                                () -> tx.execute(status -> endTrip.end(tripId, hubId, subject))))
                .isInstanceOf(TripStartException.class)
                .extracting(error -> ((TripStartException) error).code())
                .isEqualTo("TRIP_NOT_FOUND");
        assertThat(state()).isEqualTo("IN_USE");
    }

    @Test
    void returnHubOwnedByAnotherOrganizationIsHiddenFromTripOwner() {
        assertThatThrownBy(() ->
                        TenantContext.call(
                                TenantContext.Scope.of(org.id()),
                                () ->
                                        tx.execute(status ->
                                                endTrip.end(tripId, otherHubId, subject))))
                .isInstanceOf(TripStartException.class)
                .extracting(error -> ((TripStartException) error).code())
                .isEqualTo("HUB_NOT_FOUND");
        assertThat(state()).isEqualTo("IN_USE");
    }

    @Test
    void endRouteHidesForeignReturnHub() throws Exception {
        var ownerRead =
                mvc.perform(
                                get("/api/v1/trips/{tripId}", tripId)
                                        .header(
                                                HttpHeaders.AUTHORIZATION,
                                                "Bearer "
                                                        + TestTokens.token(
                                                                subject, "work-wheels-employee")))
                        .andReturn()
                        .getResponse();
        assertThat(ownerRead.getStatus()).isEqualTo(200);
        var foreignHub =
                mvc.perform(
                                post("/api/v1/trips/{tripId}/end", tripId)
                                        .header(
                                                HttpHeaders.AUTHORIZATION,
                                                "Bearer "
                                                        + TestTokens.token(
                                                                subject, "work-wheels-employee"))
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content("{\"hubId\":\"" + otherHubId + "\"}"))
                        .andReturn()
                        .getResponse();

        assertThat(foreignHub.getStatus()).isEqualTo(404);
        assertThat(foreignHub.getContentAsString()).contains("HUB_NOT_FOUND");
        assertThat(state()).isEqualTo("IN_USE");
    }

    @Test
    void endRouteHidesTripOwnedByAnotherOrganization() throws Exception {
        var response =
                mvc.perform(
                                post("/api/v1/trips/{tripId}/end", tripId)
                                        .header(
                                                HttpHeaders.AUTHORIZATION,
                                                "Bearer "
                                                        + TestTokens.token(
                                                                otherSubject,
                                                                "work-wheels-employee"))
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content("{\"hubId\":\"" + otherHubId + "\"}"))
                        .andReturn()
                        .getResponse();

        assertThat(response.getStatus()).isEqualTo(404);
        assertThat(response.getContentAsString()).contains("TRIP_NOT_FOUND");
        assertThat(state()).isEqualTo("IN_USE");
    }

    @Test
    void tripReadsHideAttemptsAndOtherEmployeesActiveTrips() throws Exception {
        var foreignEmployeeActive =
                mvc.perform(
                                get("/api/v1/trips/active")
                                        .header(
                                                HttpHeaders.AUTHORIZATION,
                                                "Bearer "
                                                        + TestTokens.token(
                                                                secondSubject,
                                                                "work-wheels-employee")))
                        .andReturn()
                        .getResponse();
        assertThat(foreignEmployeeActive.getStatus()).isEqualTo(204);

        organizations.system(() -> {
            jdbc.sql(
                            "UPDATE trip SET status='START_FAILED', failure_reason='BOOKING_RELEASED' WHERE id=?")
                    .param(tripId)
                    .update();
            return null;
        });
        var failedAttempt =
                mvc.perform(
                                get("/api/v1/trips/{tripId}", tripId)
                                        .header(
                                                HttpHeaders.AUTHORIZATION,
                                                "Bearer "
                                                        + TestTokens.token(
                                                                subject, "work-wheels-employee")))
                        .andReturn()
                        .getResponse();
        var noActiveTrip =
                mvc.perform(
                                get("/api/v1/trips/active")
                                        .header(
                                                HttpHeaders.AUTHORIZATION,
                                                "Bearer "
                                                        + TestTokens.token(
                                                                subject, "work-wheels-employee")))
                        .andReturn()
                        .getResponse();

        assertThat(failedAttempt.getStatus()).isEqualTo(404);
        assertThat(failedAttempt.getContentAsString()).contains("TRIP_NOT_FOUND");
        assertThat(noActiveTrip.getStatus()).isEqualTo(204);
        assertThat(state()).isEqualTo("IN_USE");
    }

    @Test
    void endRouteReturnsCompletedTripFacts() throws Exception {
        var response =
                mvc.perform(
                                post("/api/v1/trips/{tripId}/end", tripId)
                                        .header(
                                                HttpHeaders.AUTHORIZATION,
                                                "Bearer "
                                                        + TestTokens.token(
                                                                subject, "work-wheels-employee"))
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content("{\"hubId\":\"" + hubId + "\"}"))
                        .andReturn()
                        .getResponse();
        String body = response.getContentAsString();

        assertThat(response.getStatus()).isEqualTo(200);
        assertThat((String) com.jayway.jsonpath.JsonPath.read(body, "$.status"))
                .isEqualTo("COMPLETED");
        assertThat((String) com.jayway.jsonpath.JsonPath.read(body, "$.actualEnd")).isNotBlank();
        assertThat((String) com.jayway.jsonpath.JsonPath.read(body, "$.endHubId"))
                .isEqualTo(hubId.toString());
        assertThat(state()).isEqualTo("AVAILABLE");
        Instant actualEnd =
                Instant.parse((String) com.jayway.jsonpath.JsonPath.read(body, "$.actualEnd"));
        var quota =
                organizations.system(() ->
                        jdbc.sql("SELECT quota_end, blocked_until FROM booking WHERE id=?")
                                .param(bookingId)
                                .query((rs, row) ->
                                        java.util.Map.entry(
                                                rs.getTimestamp("quota_end").toInstant(),
                                                rs.getTimestamp("blocked_until").toInstant()))
                                .single());
        assertThat(quota.getKey()).isEqualTo(actualEnd);
        assertThat(quota.getValue()).isEqualTo(quotaEndOfFixture());
    }

    @Test
    void startRoutesSharePerSubjectRequestQuota() throws Exception {
        String token = TestTokens.token(subject, "work-wheels-employee");
        for (int attempt = 0; attempt < 10; attempt++) {
            var response =
                    mvc.perform(
                                    post("/api/v1/bookings/{bookingId}/trip", UUID.randomUUID())
                                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                            .andReturn()
                            .getResponse();
            assertThat(response.getStatus()).isEqualTo(404);
        }

        var limited =
                mvc.perform(
                                post("/api/v1/trips")
                                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                                        .header("Idempotency-Key", "rate-limit-test")
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(
                                                "{\"hubId\":\""
                                                        + hubId
                                                        + "\",\"type\":\"ELECTRIC_BIKE\",\"durationMinutes\":30}"))
                        .andReturn()
                        .getResponse();

        assertThat(limited.getStatus()).isEqualTo(429);
        assertThat(limited.getHeader("Retry-After")).isNotBlank();
        assertThat(limited.getContentAsString()).contains("TOO_MANY_REQUESTS");
    }

    private Instant quotaEndOfFixture() {
        return organizations.system(() ->
                jdbc.sql("SELECT end_at FROM booking WHERE id=?")
                        .param(bookingId)
                        .query((rs, row) -> rs.getTimestamp("end_at").toInstant())
                        .single());
    }

    @Test
    void completedTripFactsStayScopedToTheRequestedOrganizationInSystemScope() {
        Instant actualEnd = Instant.now().truncatedTo(java.time.temporal.ChronoUnit.MICROS);
        organizations.system(() -> {
            jdbc.sql("UPDATE trip SET status='COMPLETED', actual_end=?, end_hub_id=? WHERE id=?")
                    .params(Timestamp.from(actualEnd), hubId, tripId)
                    .update();
            return null;
        });

        var ownerFacts =
                TenantContext.system(() ->
                        tx.execute(status ->
                                completedTrips.between(
                                        org.id(),
                                        actualEnd.minusSeconds(1),
                                        actualEnd.plusSeconds(1))));
        var foreignFacts =
                TenantContext.system(() ->
                        tx.execute(status ->
                                completedTrips.between(
                                        otherOrg.id(),
                                        actualEnd.minusSeconds(1),
                                        actualEnd.plusSeconds(1))));

        assertThat(ownerFacts).hasSize(1);
        assertThat(ownerFacts.getFirst().tripId()).isEqualTo(tripId);
        assertThat(ownerFacts.getFirst().departmentId()).isEqualTo(org.defaultDepartment());
        assertThat(foreignFacts).isEmpty();
    }

    @Test
    void returnRouteExplorationRejectsOtherPersonasAndMalformedHubPayloads() throws Exception {
        for (String token : java.util.List.of(TestTokens.clientManager(), TestTokens.admin())) {
            var denied =
                    mvc.perform(
                                    post("/api/v1/trips/{tripId}/end", tripId)
                                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                                            .contentType(MediaType.APPLICATION_JSON)
                                            .content("{\"hubId\":\"" + hubId + "\"}"))
                            .andReturn()
                            .getResponse();
            assertThat(denied.getStatus()).isEqualTo(403);
        }

        for (String body :
                java.util.List.of("{}", "{\"hubId\":\"\"}", "{\"hubId\":\"bad-uuid\"}")) {
            var invalid =
                    mvc.perform(
                                    post("/api/v1/trips/{tripId}/end", tripId)
                                            .header(
                                                    HttpHeaders.AUTHORIZATION,
                                                    "Bearer "
                                                            + TestTokens.token(
                                                                    subject,
                                                                    "work-wheels-employee"))
                                            .contentType(MediaType.APPLICATION_JSON)
                                            .content(body))
                            .andReturn()
                            .getResponse();
            assertThat(invalid.getStatus()).isEqualTo(422);
        }

        assertThat(state()).isEqualTo("IN_USE");
    }

    @Test
    void returnRouteMapsUnknownAndFullHubsWithoutCompletingTheTrip() throws Exception {
        String employee = "Bearer " + TestTokens.token(subject, "work-wheels-employee");
        UUID unknownHub = UUID.randomUUID();
        var unknown =
                mvc.perform(
                                post("/api/v1/trips/{tripId}/end", tripId)
                                        .header(HttpHeaders.AUTHORIZATION, employee)
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content("{\"hubId\":\"" + unknownHub + "\"}"))
                        .andReturn()
                        .getResponse();
        assertThat(unknown.getStatus()).isEqualTo(404);
        assertThat(unknown.getContentAsString()).contains("HUB_NOT_FOUND");

        fixtures.vehicles(1, org.id(), hubId);
        var full =
                mvc.perform(
                                post("/api/v1/trips/{tripId}/end", tripId)
                                        .header(HttpHeaders.AUTHORIZATION, employee)
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content("{\"hubId\":\"" + hubId + "\"}"))
                        .andReturn()
                        .getResponse();

        assertThat(full.getStatus()).isEqualTo(409);
        assertThat(full.getContentAsString()).contains("HUB_FULL", "extensionGrantedNow");
        assertThat(state()).isEqualTo("IN_USE");
    }

    @Test
    void returnWithBlockingMaintenanceTicketCompletesTripAndParksVehicleInMaintenance()
            throws Exception {
        double maintenanceCountBefore =
                meters.counter("workwheels.trip.end.to_maintenance").count();
        double completedCountBefore =
                meters.counter("workwheels.trip.end", "outcome", "COMPLETED").count();
        Instant now = Instant.now().truncatedTo(java.time.temporal.ChronoUnit.MICROS);
        UUID ticketId = UUID.randomUUID();
        organizations.system(() -> {
            jdbc.sql(
                            "INSERT INTO maintenance_ticket (id, vehicle_id, organization_id, kind, priority, blocking,"
                                    + " fault_category, description, status, assignee_subject, created_at, deadline, created_by)"
                                    + " VALUES (?, ?, ?, 'REPAIR', 'P2', true, 'BRAKE', 'Synthetic blocking return fixture',"
                                    + " 'OPEN', NULL, ?, ?, ?)")
                    .params(
                            ticketId,
                            vehicleId,
                            org.id(),
                            Timestamp.from(now.minusSeconds(60)),
                            Timestamp.from(now.plusSeconds(3600)),
                            subject)
                    .update();
            return null;
        });

        var response =
                mvc.perform(
                                post("/api/v1/trips/{tripId}/end", tripId)
                                        .header(
                                                HttpHeaders.AUTHORIZATION,
                                                "Bearer "
                                                        + TestTokens.token(
                                                                subject, "work-wheels-employee"))
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content("{\"hubId\":\"" + hubId + "\"}"))
                        .andReturn()
                        .getResponse();

        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(
                        (String)
                                com.jayway.jsonpath.JsonPath.read(
                                        response.getContentAsString(), "$.status"))
                .isEqualTo("COMPLETED");
        assertThat(state()).isEqualTo("MAINTENANCE");
        assertThat(fixtures.occupancy(hubId)).isEqualTo(1);
        assertThat(meters.counter("workwheels.trip.end.to_maintenance").count())
                .isEqualTo(maintenanceCountBefore + 1);
        assertThat(meters.counter("workwheels.trip.end", "outcome", "COMPLETED").count())
                .isEqualTo(completedCountBefore + 1);
    }

    @Test
    void maintenanceReturnPublishesAfterCommitWithdrawalAndReassignsFutureBooking()
            throws Exception {
        Instant now = Instant.now().truncatedTo(java.time.temporal.ChronoUnit.MICROS);
        UUID replacementVehicle = fixtures.vehicle(org.id(), "AVAILABLE", true, hubId);
        UUID futureBooking = UUID.randomUUID();
        Instant start = now.plusSeconds(24 * 3600L);
        organizations.system(() -> {
            jdbc.sql("UPDATE hub SET physical_capacity=2 WHERE id=?").param(hubId).update();
            jdbc.sql(
                            "INSERT INTO vehicle_telemetry_state (vehicle_id, battery_percent, hub_id, locked, fault_codes, observed_at, received_at)"
                                    + " VALUES (?, 90, ?, false, '{}', ?, ?)")
                    .params(
                            replacementVehicle,
                            hubId.toString(),
                            Timestamp.from(now.minusSeconds(5)),
                            Timestamp.from(now.minusSeconds(5)))
                    .update();
            jdbc.sql(
                            "INSERT INTO booking (id, organization_id, department_id, subject, hub_id, vehicle_id, vehicle_type,"
                                    + " status, start_at, end_at, quota_end, blocked_until, no_show_deadline, rules_version,"
                                    + " max_duration_min, min_battery_pct, no_show_min, deposit_cents, deposit_currency, status_changed_at)"
                                    + " VALUES (?, ?, ?, ?, ?, ?, 'ELECTRIC_BIKE', 'CONFIRMED', ?, ?, ?, ?, ?, 0,"
                                    + " 120, 20, 15, 2500, 'EUR', NULL)")
                    .params(
                            futureBooking,
                            org.id(),
                            org.defaultDepartment(),
                            "ww88-future-maintenance-" + UUID.randomUUID(),
                            hubId,
                            vehicleId,
                            Timestamp.from(start),
                            Timestamp.from(start.plusSeconds(3600)),
                            Timestamp.from(start.plusSeconds(3600)),
                            Timestamp.from(start.plusSeconds(3600)),
                            Timestamp.from(start.plusSeconds(15 * 60L)))
                    .update();
            jdbc.sql(
                            "INSERT INTO maintenance_ticket (id, vehicle_id, organization_id, kind, priority, blocking,"
                                    + " fault_category, description, status, assignee_subject, created_at, deadline, created_by)"
                                    + " VALUES (?, ?, ?, 'REPAIR', 'P2', true, 'BRAKE', 'Synthetic blocking return fixture',"
                                    + " 'OPEN', NULL, ?, ?, ?)")
                    .params(
                            UUID.randomUUID(),
                            vehicleId,
                            org.id(),
                            Timestamp.from(now.minusSeconds(60)),
                            Timestamp.from(now.plusSeconds(3600)),
                            subject)
                    .update();
            return null;
        });

        var response =
                mvc.perform(
                                post("/api/v1/trips/{tripId}/end", tripId)
                                        .header(
                                                HttpHeaders.AUTHORIZATION,
                                                "Bearer "
                                                        + TestTokens.token(
                                                                subject, "work-wheels-employee"))
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content("{\"hubId\":\"" + hubId + "\"}"))
                        .andReturn()
                        .getResponse();
        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(state()).isEqualTo("MAINTENANCE");
        // Since WW-32 a BLOCKED withdrawal moves bookings on booking's background thread, after
        // the answer; the move must still happen promptly (bounded wait, as
        // FaultReportBookingMoveIT).
        UUID reassignedVehicle = bookedVehicle(futureBooking);
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (reassignedVehicle.equals(vehicleId) && System.nanoTime() < deadline) {
            Thread.sleep(50);
            reassignedVehicle = bookedVehicle(futureBooking);
        }
        assertThat(reassignedVehicle).isEqualTo(replacementVehicle);

        UUID missedEventBooking = UUID.randomUUID();
        Instant laterStart = start.plusSeconds(24 * 3600L);
        organizations.system(() -> {
            jdbc.sql(
                            "INSERT INTO booking (id, organization_id, department_id, subject, hub_id, vehicle_id, vehicle_type,"
                                    + " status, start_at, end_at, quota_end, blocked_until, no_show_deadline, rules_version,"
                                    + " max_duration_min, min_battery_pct, no_show_min, deposit_cents, deposit_currency, status_changed_at)"
                                    + " VALUES (?, ?, ?, ?, ?, ?, 'ELECTRIC_BIKE', 'CONFIRMED', ?, ?, ?, ?, ?, 0,"
                                    + " 120, 20, 15, 2500, 'EUR', NULL)")
                    .params(
                            missedEventBooking,
                            org.id(),
                            org.defaultDepartment(),
                            "ww88-lost-event-" + UUID.randomUUID(),
                            hubId,
                            vehicleId,
                            Timestamp.from(laterStart),
                            Timestamp.from(laterStart.plusSeconds(3600)),
                            Timestamp.from(laterStart.plusSeconds(3600)),
                            Timestamp.from(laterStart.plusSeconds(3600)),
                            Timestamp.from(laterStart.plusSeconds(15 * 60L)))
                    .update();
            return null;
        });
        reassignmentSweep.runOnce();
        UUID sweptVehicle =
                organizations.system(() ->
                        jdbc.sql("SELECT vehicle_id FROM booking WHERE id=?")
                                .param(missedEventBooking)
                                .query(UUID.class)
                                .single());
        assertThat(sweptVehicle).isNotEqualTo(vehicleId);
    }

    private EndTripService.Result endAfter(CyclicBarrier barrier) throws Exception {
        barrier.await(10, TimeUnit.SECONDS);
        return TenantContext.call(
                TenantContext.Scope.of(org.id()),
                () -> tx.execute(status -> endTrip.end(tripId, hubId, subject)));
    }

    private UUID bookedVehicle(UUID bookingId) {
        return organizations.system(() ->
                jdbc.sql("SELECT vehicle_id FROM booking WHERE id=?")
                        .param(bookingId)
                        .query(UUID.class)
                        .single());
    }

    private String state() {
        return fixtures.system(() ->
                jdbc.sql("SELECT state FROM vehicle WHERE id=?")
                        .param(vehicleId)
                        .query(String.class)
                        .single());
    }
}
