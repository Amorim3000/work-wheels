package pt.ua.workwheels.booking;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import pt.ua.workwheels.booking.application.OverdueJob;
import pt.ua.workwheels.booking.support.TripITSupport;
import pt.ua.workwheels.organization.api.Role;
import pt.ua.workwheels.support.TestTokens;

/**
 * WW-118 slices 2 and 3 on PostgreSQL with the Stripe stub: the overdue job (FR-004, FR-004a,
 * FR-005, SC-005, SC-006) and the operator closure (FR-006, FR-007, FR-010, SC-007). Bookings of
 * the support class last 30 minutes and start 60 s before the clock: E = now + 29 min and T = E +
 * 30 min. Oracle values need the independent test design of T004 (D16).
 */
class OverdueRecoveryIT extends TripITSupport {
    private static final UUID OPERATOR = UUID.fromString("bf1e5b18-4b4e-42df-874e-899838608531");
    private static final UUID FLEET_OPERATIONS =
            UUID.fromString("b9d0a4dd-3527-4fdd-88e9-9291c503a0f1");

    @Autowired OverdueJob job;

    private record Started(UUID booking, UUID vehicle, String id, String subject) {}

    private Started started() {
        String subject = employee();
        UUID bike = vehicleAtHub(80);
        UUID booking = booking(subject, bike);
        Answer answer = start(booking, subject);
        assertThat(answer.status()).as(answer.body()).isEqualTo(201);
        return new Started(booking, bike, answer.read("$.id"), subject);
    }

    /** Moves the clock to E + {@code minutes} (E = start + 30 min, the booking began 60 s ago). */
    private void toPlannedEndPlus(int minutes) {
        CLOCK.advance(Duration.ofMinutes(29 + minutes));
    }

    private String status(Started trip) {
        return one("SELECT status FROM trip WHERE id=?::uuid", trip.id());
    }

    private List<Map<String, Object>> recoveryTickets(Started trip) {
        return rows(
                "SELECT id, priority, blocking, status, trip_id::text AS trip FROM maintenance_ticket WHERE kind='RECOVERY' AND vehicle_id=?",
                trip.vehicle());
    }

    private Answer recover(Started trip, boolean faultConfirmed, String subject, String client) {
        try {
            MockHttpServletResponse response =
                    mvc.perform(
                                    post("/api/v1/trips/{id}/recovery", trip.id())
                                            .contentType(MediaType.APPLICATION_JSON)
                                            .content("{\"faultConfirmed\":" + faultConfirmed + "}")
                                            .header(
                                                    HttpHeaders.AUTHORIZATION,
                                                    "Bearer " + TestTokens.token(subject, client)))
                            .andReturn()
                            .getResponse();
            return new Answer(response.getStatus(), response.getContentAsString());
        } catch (Exception e) {
            throw new AssertionError(e);
        }
    }

    private Answer recoverAsFleetManager(Started trip, boolean faultConfirmed) {
        String manager = organizations.member(OPERATOR, FLEET_OPERATIONS, Role.FLEET_MANAGER);
        return recover(trip, faultConfirmed, manager, "work-wheels-fleet-manager");
    }

    private void faultReportedBy(Started trip, Instant at) {
        organizations.system(() ->
                jdbc.sql(
                                "INSERT INTO maintenance_ticket (id, vehicle_id, organization_id, kind, priority, blocking, fault_category, description, status, created_at, deadline, created_by) VALUES (?, ?, ?, 'REPAIR', 'P2', false, 'BRAKES', 'Synthetic report of the trip user', 'OPEN', ?, ?, ?)")
                        .params(
                                UUID.randomUUID(),
                                trip.vehicle(),
                                org.id(),
                                Timestamp.from(at),
                                Timestamp.from(at.plus(Duration.ofDays(1))),
                                trip.subject())
                        .update());
    }

    private void readingsAtOnePosition(Started trip, Instant since, Instant lastReading) {
        organizations.system(() -> {
            jdbc.sql("DELETE FROM vehicle_telemetry_state WHERE vehicle_id=?")
                    .param(trip.vehicle())
                    .update();
            return jdbc.sql(
                            "INSERT INTO vehicle_telemetry_state (vehicle_id, battery_percent, hub_id, locked, fault_codes, observed_at, received_at, latitude, longitude, position_since) VALUES (?, 60, ?, false, '{}', ?, ?, 40.63, -8.65, ?)")
                    .params(
                            trip.vehicle(),
                            hub.toString(),
                            Timestamp.from(lastReading),
                            Timestamp.from(lastReading),
                            Timestamp.from(since))
                    .update();
        });
    }

    /**
     * Tickets stay: their history is append-only, and every test uses its own vehicles, so a ticket
     * never affects another test.
     */
    private void cleanTickets() {}

    // ---- slice 2: the overdue job
    // ----------------------------------------------------------------

    @Test
    void theJobMarksATripOverdueAtTheThresholdAndOpensOneRecoveryTicket() {
        Started trip = started();
        try {
            toPlannedEndPlus(29);
            job.runOnce();
            assertThat(status(trip)).as("one minute before T").isEqualTo("IN_PROGRESS");

            CLOCK.advance(Duration.ofMinutes(1));
            job.runOnce();
            job.runOnce();
            assertThat(status(trip)).isEqualTo("OVERDUE");
            assertThat(recoveryTickets(trip))
                    .singleElement()
                    .satisfies(t -> {
                        assertThat(t.get("priority")).isEqualTo("P1");
                        assertThat(t.get("blocking")).isEqualTo(true);
                        assertThat(t.get("trip")).isEqualTo(trip.id());
                    });
        } finally {
            cleanTickets();
        }
    }

    @Test
    void twoJobsAtOnceGiveOneTransitionAndOneTicket() {
        Started trip = started();
        try {
            toPlannedEndPlus(31);
            CompletableFuture<Void> a = CompletableFuture.runAsync(job::runOnce);
            CompletableFuture<Void> b = CompletableFuture.runAsync(job::runOnce);
            CompletableFuture.allOf(a, b).join();
            job.runOnce();
            assertThat(status(trip)).isEqualTo("OVERDUE");
            assertThat(recoveryTickets(trip)).hasSize(1);
        } finally {
            cleanTickets();
        }
    }

    @Test
    void manyTripsPastTheirEndButNotOverdueDoNotStarveOneThatIs() {
        // SC-006: 250 trips 10 minutes past E of a 2-hour booking (T = E + 2 h) come first by E.
        Instant now = CLOCK.instant();
        List<UUID> away = new java.util.ArrayList<>();
        for (int i = 0; i < 250; i++) away.add(hubs.vehicle(org.id(), "IN_USE", true, null));
        organizations.system(() -> {
            for (int i = 0; i < 250; i++) {
                UUID booking = UUID.randomUUID();
                UUID bike = away.get(i);
                Instant start = now.minus(Duration.ofMinutes(130));
                jdbc.sql(
                                "INSERT INTO booking (id, organization_id, department_id, subject, hub_id, vehicle_id, vehicle_type, status, start_at, end_at, quota_end, blocked_until, no_show_deadline, rules_version, max_duration_min, min_battery_pct, no_show_min, deposit_cents, deposit_currency, status_changed_at) VALUES (?, ?, ?, ?, ?, ?, 'ELECTRIC_BIKE', 'CONFIRMED', ?, ?, ?, ?, ?, 0, 120, 20, 15, 2500, 'EUR', NULL)")
                        .params(
                                booking,
                                org.id(),
                                org.defaultDepartment(),
                                "starve-" + i,
                                hub,
                                bike,
                                Timestamp.from(start),
                                Timestamp.from(start.plus(Duration.ofMinutes(120))),
                                Timestamp.from(start.plus(Duration.ofMinutes(120))),
                                Timestamp.from(start.plus(Duration.ofMinutes(135))),
                                Timestamp.from(start.plus(Duration.ofMinutes(15))))
                        .update();
                jdbc.sql(
                                "INSERT INTO trip (id, organization_id, booking_id, subject, department_id, vehicle_id, status, start_requested_at, actual_start, planned_end, start_hub_id) VALUES (?, ?, ?, ?, ?, ?, 'IN_PROGRESS', ?, ?, ?, ?)")
                        .params(
                                UUID.randomUUID(),
                                org.id(),
                                booking,
                                "starve-" + i,
                                org.defaultDepartment(),
                                bike,
                                Timestamp.from(start),
                                Timestamp.from(start),
                                Timestamp.from(now.minus(Duration.ofMinutes(10))),
                                hub)
                        .update();
            }
            return null;
        });
        Started trip = started();
        try {
            toPlannedEndPlus(31);
            job.runOnce();
            assertThat(status(trip)).isEqualTo("OVERDUE");
        } finally {
            cleanTickets();
        }
    }

    /**
     * Review of 20 Dec (#181), W118-F-07: the proof exists but the job has not run since. The
     * return evaluates S itself, so it is not charged past S.
     */
    @Test
    void aReturnBeforeTheNextJobRunIsChargedOnlyUpToTheProvenStop() {
        // Report at E + 20, one position since E + 5, last reading E + 28: S = E + 21.
        Started trip = started();
        Instant plannedEnd = CLOCK.instant().plus(Duration.ofMinutes(29));
        try {
            toPlannedEndPlus(28);
            faultReportedBy(trip, plannedEnd.plus(Duration.ofMinutes(20)));
            readingsAtOnePosition(
                    trip,
                    plannedEnd.plus(Duration.ofMinutes(5)),
                    plannedEnd.plus(Duration.ofMinutes(28)));
            assertThat(end(trip.id(), otherHub, trip.subject()).status()).isEqualTo(200);
            assertThat(
                            rows("SELECT overtime_stopped_at FROM trip WHERE id=?::uuid", trip.id())
                                    .getFirst()
                                    .get("overtime_stopped_at"))
                    .isEqualTo(Timestamp.from(plannedEnd.plus(Duration.ofMinutes(21))));
            assertThat(
                            one(
                                    "SELECT amount_cents::text FROM ledger_entry WHERE trip_id=?::uuid AND kind='OVERTIME'",
                                    trip.id()))
                    .as("11 minutes after the grace: one block, not the two of E + 28")
                    .isEqualTo("200");
        } finally {
            cleanTickets();
        }
    }

    @Test
    void aFaultReportedDuringTheTripStopsTheOvertimeOnceTheReadingsProveAMinuteStill() {
        // Spec US4.1: report at E + 20, one position since E + 5, last reading E + 22: S = E + 21.
        Started trip = started();
        Instant plannedEnd = CLOCK.instant().plus(Duration.ofMinutes(29));
        try {
            toPlannedEndPlus(22);
            faultReportedBy(trip, plannedEnd.plus(Duration.ofMinutes(20)));
            readingsAtOnePosition(
                    trip,
                    plannedEnd.plus(Duration.ofMinutes(5)),
                    plannedEnd.plus(Duration.ofMinutes(22)));
            job.runOnce();
            assertThat(
                            one(
                                    "SELECT overtime_stopped_at::text FROM trip WHERE id=?::uuid",
                                    trip.id()))
                    .isNotNull();
            assertThat(
                            rows("SELECT overtime_stopped_at FROM trip WHERE id=?::uuid", trip.id())
                                    .getFirst()
                                    .get("overtime_stopped_at"))
                    .isEqualTo(Timestamp.from(plannedEnd.plus(Duration.ofMinutes(21))));

            // A later movement never moves S.
            readingsAtOnePosition(
                    trip,
                    plannedEnd.plus(Duration.ofMinutes(25)),
                    plannedEnd.plus(Duration.ofMinutes(28)));
            CLOCK.advance(Duration.ofMinutes(6));
            job.runOnce();
            assertThat(
                            rows("SELECT overtime_stopped_at FROM trip WHERE id=?::uuid", trip.id())
                                    .getFirst()
                                    .get("overtime_stopped_at"))
                    .isEqualTo(Timestamp.from(plannedEnd.plus(Duration.ofMinutes(21))));

            // The return at E + 28 is charged up to S only: 11 minutes after the grace = 1 block.
            assertThat(end(trip.id(), otherHub, trip.subject()).status()).isEqualTo(200);
            assertThat(
                            one(
                                    "SELECT amount_cents::text FROM ledger_entry WHERE trip_id=?::uuid AND kind='OVERTIME'",
                                    trip.id()))
                    .isEqualTo("200");
        } finally {
            cleanTickets();
        }
    }

    @Test
    void aUserReturnFromOverdueResolvesTheRecoveryTicketAndFreesTheVehicle() {
        // Q-03: the trip's own RECOVERY ticket ends with the return and does not block the vehicle.
        Started trip = started();
        toPlannedEndPlus(31);
        job.runOnce();
        assertThat(recoveryTickets(trip)).singleElement();

        Answer ended = end(trip.id(), otherHub, trip.subject());
        assertThat(ended.status()).as(ended.body()).isEqualTo(200);
        assertThat(status(trip)).isEqualTo("COMPLETED");
        assertThat(vehicleState(trip.vehicle())).isEqualTo("AVAILABLE");
        assertThat(recoveryTickets(trip))
                .singleElement()
                .satisfies(t -> assertThat(t.get("status")).isEqualTo("RESOLVED"));
        assertThat(
                        one(
                                "SELECT e.actor_subject FROM ticket_event e JOIN maintenance_ticket t ON t.id=e.ticket_id WHERE t.trip_id=?::uuid AND e.event_type='RESOLVED'",
                                trip.id()))
                .isEqualTo(trip.subject());
        // The job does not open a second ticket for a trip that already had one.
        job.runOnce();
        assertThat(recoveryTickets(trip)).hasSize(1);
    }

    @Test
    void theOperatorListCarriesTheTripOfTheRecoveryTicket() throws Exception {
        Started trip = started();
        toPlannedEndPlus(40);
        job.runOnce();
        String manager = organizations.member(OPERATOR, FLEET_OPERATIONS, Role.FLEET_MANAGER);
        MockHttpServletResponse list =
                mvc.perform(
                                get("/api/v1/tickets")
                                        .header(
                                                HttpHeaders.AUTHORIZATION,
                                                "Bearer "
                                                        + TestTokens.token(
                                                                manager,
                                                                "work-wheels-fleet-manager")))
                        .andReturn()
                        .getResponse();
        assertThat(list.getStatus()).as(list.getContentAsString()).isEqualTo(200);
        List<String> trips =
                com.jayway.jsonpath.JsonPath.read(
                        list.getContentAsString(),
                        "$[?(@.vehicleId=='" + trip.vehicle() + "' && @.kind=='RECOVERY')].tripId");
        assertThat(trips).containsExactly(trip.id());
    }

    // ---- slice 3: closure by the operator ------------------------------------------------------

    private Started overdue() {
        Started trip = started();
        toPlannedEndPlus(40);
        job.runOnce();
        assertThat(status(trip)).isEqualTo("OVERDUE");
        return trip;
    }

    @Test
    void anUnreturnedVehicleIsClosedWithTheCappedOvertimeAndTheDepositCaptured() {
        Started trip = overdue();
        try {
            Answer closed = recoverAsFleetManager(trip, false);
            assertThat(closed.status()).as(closed.body()).isEqualTo(200);
            assertThat(closed.read("$.status")).isEqualTo("RECOVERED");
            assertThat(
                            one(
                                    "SELECT (actual_end IS NOT NULL)::text FROM trip WHERE id=?::uuid",
                                    trip.id()))
                    .isEqualTo("true");
            assertThat(vehicleState(trip.vehicle())).isEqualTo("MAINTENANCE");
            assertThat(hubs.currentHub(trip.vehicle())).isNull();
            assertThat(ledger(trip.booking()))
                    .containsExactly(
                            "DEPOSIT_CAPTURE:PENDING",
                            "DEPOSIT_HOLD:SUCCEEDED",
                            "OVERTIME:PENDING");
            assertThat(
                            one(
                                    "SELECT amount_cents::text FROM ledger_entry WHERE trip_id=?::uuid AND kind='OVERTIME'",
                                    trip.id()))
                    .as("capped at T: 20 minutes after the grace")
                    .isEqualTo("400");

            Answer again = recoverAsFleetManager(trip, true);
            assertThat(again.status()).isEqualTo(200);
            assertThat(again.read("$.status")).isEqualTo("RECOVERED");

            for (int i = 0; i < 3; i++) reconciler.runOnce();
            assertThat(ledger(trip.booking()))
                    .containsExactly(
                            "DEPOSIT_CAPTURE:SUCCEEDED",
                            "DEPOSIT_HOLD:SUCCEEDED",
                            "OVERTIME:SUCCEEDED");
            assertThat(STRIPE.depositsCaptured()).containsExactly(trip.id());
            assertThat(STRIPE.fundsHeld()).doesNotContain(trip.id());
        } finally {
            cleanTickets();
        }
    }

    @Test
    void aConfirmedFaultOfTheTripUserReleasesTheDeposit() {
        Started trip = overdue();
        try {
            faultReportedBy(trip, CLOCK.instant().minus(Duration.ofMinutes(5)));
            Answer closed = recoverAsFleetManager(trip, true);
            assertThat(closed.status()).as(closed.body()).isEqualTo(200);
            assertThat(ledger(trip.booking()))
                    .contains("DEPOSIT_RELEASE:PENDING")
                    .noneMatch(l -> l.startsWith("DEPOSIT_CAPTURE"));
        } finally {
            cleanTickets();
        }
    }

    private int reportThroughTheApi(String subject, UUID vehicle) throws Exception {
        String identifier = one("SELECT identifier FROM vehicle WHERE id=?", vehicle);
        return mvc.perform(
                        post("/api/v1/fault-reports")
                                .header(
                                        HttpHeaders.AUTHORIZATION,
                                        "Bearer "
                                                + TestTokens.token(subject, "work-wheels-employee"))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        "{\"vehicleIdentifier\":\"%s\",\"faultCategory\":\"BRAKES\"}"
                                                .formatted(identifier)))
                .andReturn()
                .getResponse()
                .getStatus();
    }

    /**
     * Review of 20 Dec (#181), R-4 and Q-05: another user reported the same fault first, so the
     * trip user's report is deduplicated into that ticket. It still counts as their report.
     */
    @Test
    void aDeduplicatedReportOfTheTripUserStillReleasesTheDeposit() throws Exception {
        Started trip = overdue();
        try {
            assertThat(reportThroughTheApi(employee(), trip.vehicle())).isEqualTo(201);
            assertThat(reportThroughTheApi(trip.subject(), trip.vehicle()))
                    .as("the same unresolved fault: deduplicated")
                    .isEqualTo(200);
            Answer closed = recoverAsFleetManager(trip, true);
            assertThat(closed.status()).as(closed.body()).isEqualTo(200);
            assertThat(ledger(trip.booking()))
                    .contains("DEPOSIT_RELEASE:PENDING")
                    .noneMatch(l -> l.startsWith("DEPOSIT_CAPTURE"));
        } finally {
            cleanTickets();
        }
    }

    @Test
    void aConfirmationWithoutAReportedFaultStillCapturesTheDeposit() {
        Started trip = overdue();
        try {
            assertThat(recoverAsFleetManager(trip, true).status()).isEqualTo(200);
            assertThat(ledger(trip.booking()))
                    .contains("DEPOSIT_CAPTURE:PENDING")
                    .noneMatch(l -> l.startsWith("DEPOSIT_RELEASE"));
        } finally {
            cleanTickets();
        }
    }

    @Test
    void aTripNotOverdueIsRefusedAndAnEmployeeCannotClose() {
        Started trip = started();
        Answer refused = recoverAsFleetManager(trip, false);
        assertThat(refused.status()).isEqualTo(409);
        assertThat(refused.code()).isEqualTo("TRIP_NOT_OVERDUE");
        assertThat(recover(trip, false, trip.subject(), "work-wheels-employee").status())
                .isEqualTo(403);
        Answer unknown =
                recover(
                        new Started(
                                trip.booking(),
                                trip.vehicle(),
                                UUID.randomUUID().toString(),
                                trip.subject()),
                        false,
                        organizations.member(OPERATOR, FLEET_OPERATIONS, Role.FLEET_MANAGER),
                        "work-wheels-fleet-manager");
        assertThat(unknown.status()).isEqualTo(404);
        assertThat(status(trip)).isEqualTo("IN_PROGRESS");
    }

    @Test
    void theDatabaseRefusesBothAReleaseAndACaptureForOneTrip() {
        Started trip = overdue();
        try {
            assertThat(recoverAsFleetManager(trip, false).status()).isEqualTo(200);
            assertThatThrownBy(() ->
                            organizations.system(() ->
                                    jdbc.sql(
                                                    "INSERT INTO ledger_entry (id, organization_id, department_id, trip_id, kind, idempotency_key, amount_cents, currency, payment_method_ref, status) SELECT gen_random_uuid(), organization_id, department_id, trip_id, 'DEPOSIT_RELEASE', 'x', amount_cents, currency, payment_method_ref, 'PENDING' FROM ledger_entry WHERE trip_id=?::uuid AND kind='DEPOSIT_HOLD'")
                                            .param(trip.id())
                                            .update()))
                    .hasMessageContaining("uq_ledger_deposit_outcome");
        } finally {
            cleanTickets();
        }
    }
}
