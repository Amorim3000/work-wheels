package pt.ua.workwheels.booking;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.oidcLogin;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.core.oidc.OidcIdToken;
import org.springframework.security.oauth2.core.oidc.user.DefaultOidcUser;
import pt.ua.workwheels.billing.application.DepositsService;
import pt.ua.workwheels.booking.support.TripITSupport;
import pt.ua.workwheels.organization.api.Role;
import pt.ua.workwheels.organization.api.TenantContext;
import pt.ua.workwheels.support.FleetTestConfiguration;
import pt.ua.workwheels.support.StripeStub.Fault;
import pt.ua.workwheels.support.StripeStub.Operation;

/** WW-87/WW-88 start, payment recovery and return, with the defects found in the review. */
class TripStartIT extends TripITSupport {
    @Autowired private DepositsService deposits;
    @Autowired private pt.ua.workwheels.fleet.application.VehicleService vehicleLifecycle;
    @Autowired private ClientRegistrationRepository registrations;

    @Test
    void immediateUseBooksAndStartsInOneRequest() {
        Answer answer = startNow("now-1", 30);

        assertThat(answer.status()).as(answer.body()).isEqualTo(201);
        assertThat(answer.read("$.status")).isEqualTo("IN_PROGRESS");
        assertThat(rows("SELECT status FROM booking WHERE subject=?", employee).toString())
                .isEqualTo("[{status=STARTED}]");
        assertThat(vehicleState(vehicle)).isEqualTo("IN_USE");
        assertThat(STRIPE.fundsHeld()).containsExactly(answer.read("$.id"));
    }

    /** The web app has a session cookie, not a bearer token: its principal is an OIDC user. */
    @Test
    void aBrowserSessionBooksListsAndStarts() throws Exception {
        String person =
                organizations.member(
                        FleetTestConfiguration.DATABASE_SUBJECT_PREFIX + UUID.randomUUID(),
                        org.id(),
                        org.defaultDepartment(),
                        Role.EMPLOYEE);
        var session =
                oidcLogin()
                        .clientRegistration(registrations.findByRegistrationId("authentik"))
                        .oidcUser(
                                new DefaultOidcUser(
                                        List.of(new SimpleGrantedAuthority("OIDC_USER")),
                                        new OidcIdToken(
                                                "id-token",
                                                Instant.now(),
                                                Instant.now().plusSeconds(60),
                                                Map.of(
                                                        "sub",
                                                        person,
                                                        "groups",
                                                        List.of("work-wheels-employee")))));
        var booked =
                mvc.perform(
                                post("/api/v1/bookings")
                                        .with(session)
                                        .with(csrf())
                                        .header("Idempotency-Key", UUID.randomUUID())
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(
                                                """
                                                {"hubId":"%s","type":"ELECTRIC_BIKE","start":"now","durationMinutes":30}
                                                """
                                                        .formatted(hub)))
                        .andReturn()
                        .getResponse();
        assertThat(booked.getStatus()).as(booked.getContentAsString()).isEqualTo(201);
        String booking = JsonPath.read(booked.getContentAsString(), "$.id");

        mvc.perform(get("/api/v1/bookings").with(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].id").value(booking));
        mvc.perform(get("/api/v1/bookings/" + booking).with(session)).andExpect(status().isOk());
        mvc.perform(post("/api/v1/bookings/" + booking + "/trip").with(session).with(csrf()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("IN_PROGRESS"));
    }

    @Test
    void repeatedImmediateUseReturnsTheSameTripEvenAfterItEnded() {
        Answer first = startNow("now-2", 30);
        Answer second = startNow("now-2", 30);
        assertThat(end(first.read("$.id"), otherHub, employee).status()).isEqualTo(200);
        Answer afterEnd = startNow("now-2", 30);

        assertThat(second.status()).isEqualTo(200);
        assertThat(afterEnd.status()).isEqualTo(200);
        assertThat(List.of(second.read("$.id"), afterEnd.read("$.id")))
                .containsOnly(first.read("$.id"));
        assertThat(rows("SELECT id FROM booking WHERE subject=?", employee)).hasSize(1);
        assertThat(STRIPE.calls(Operation.CREATE)).isEqualTo(1);
    }

    @Test
    void refusedImmediateUseKeepsTheBookingAndCanRetry() {
        STRIPE.declining(true);
        Answer answer = startNow("now-3", 30);

        assertThat(answer.code()).isEqualTo("PAYMENT_REFUSED");
        UUID booking = UUID.fromString(answer.read("$.bookingId"));
        assertThat(answer.read("$.canRetryUntil")).isNotBlank();
        assertThat(bookingStatus(booking)).isEqualTo("CONFIRMED");
        assertThat(STRIPE.fundsHeld()).isEmpty();

        // Same Idempotency-Key: same booking, a new attempt, one deposit, no second booking.
        STRIPE.declining(false);
        Answer retry = startNow("now-3", 30);
        // A replayed Idempotency-Key answers 200, even though the trip starts now.
        assertThat(retry.status()).as(retry.body()).isEqualTo(200);
        assertThat(retry.read("$.status")).isEqualTo("IN_PROGRESS");
        assertThat(rows("SELECT id FROM booking WHERE subject=?", employee)).hasSize(1);
        assertThat(STRIPE.fundsHeld()).hasSize(1);
    }

    @Test
    void pendingPaymentReturnsTheBookingAndRetryHint() {
        UUID booking = booking(employee, vehicle);
        STRIPE.failNext(Operation.CREATE, Fault.ERROR_BEFORE);
        Answer answer = start(booking, employee);
        assertThat(answer.code()).isEqualTo("PAYMENT_PENDING");
        assertThat(answer.read("$.bookingId")).isEqualTo(booking.toString());
        assertThat(Integer.parseInt(answer.read("$.retryAfterSeconds"))).isPositive();
    }

    @Test
    void paymentFinishingAfterBookingEndRefusesAndReleasesTheHold() throws Exception {
        UUID booking =
                booking(
                        employee,
                        vehicle,
                        CLOCK.instant().minus(Duration.ofMinutes(9)).minusSeconds(59));
        organizations.system(() ->
                jdbc.sql(
                                "UPDATE booking SET end_at = ?, quota_end = ?, no_show_deadline = ? WHERE id = ?")
                        .params(
                                java.sql.Timestamp.from(CLOCK.instant().plusSeconds(1)),
                                java.sql.Timestamp.from(CLOCK.instant().plusSeconds(1)),
                                java.sql.Timestamp.from(CLOCK.instant().plusSeconds(1)),
                                booking)
                        .update());
        Answer answer =
                whileConfirming(
                        booking,
                        employee,
                        () -> {
                            CLOCK.advance(Duration.ofSeconds(5));
                            return null;
                        });
        assertThat(answer.status()).isEqualTo(409);
        assertThat(answer.code()).isEqualTo("BOOKING_RELEASED");
        assertThat(trips(booking)).containsExactly("START_FAILED:BOOKING_RELEASED");
        settleReleases();
        assertThat(STRIPE.fundsHeld()).isEmpty();
    }

    @Test
    void bookingRefusalsOfAnImmediateUseKeepTheirDocumentedAnswers() {
        Answer tooLong = startNow("now-4", 121);
        assertThat(tooLong.status()).isEqualTo(422);
        assertThat(tooLong.code()).isEqualTo("MAX_DURATION");

        assertThat(startNow("now-5", 30).status()).isEqualTo(201);
        Answer otherBody = startNow("now-5", 45);
        assertThat(otherBody.status()).isEqualTo(409);
        assertThat(otherBody.code()).isEqualTo("IDEMPOTENCY_KEY_REUSED");
    }

    @Test
    void refusedDepositFailsTheAttemptAndAGoodCardStartsANewOne() {
        UUID booking = booking(employee, vehicle);
        STRIPE.declining(true);
        assertThat(start(booking, employee).code()).isEqualTo("PAYMENT_REFUSED");
        assertThat(trips(booking)).containsExactly("START_FAILED:PAYMENT_REFUSED");
        assertThat(ledger(booking)).containsExactly("DEPOSIT_HOLD:FAILED");
        assertThat(bookingStatus(booking)).isEqualTo("CONFIRMED");

        STRIPE.declining(false);
        assertThat(start(booking, employee).status()).isEqualTo(201);
        assertThat(trips(booking))
                .containsExactlyInAnyOrder("START_FAILED:PAYMENT_REFUSED", "IN_PROGRESS");
        assertThat(STRIPE.fundsHeld()).hasSize(1);
    }

    @Test
    void onlyRefusedPaymentsCountTowardsTheCapOfThree() {
        UUID booking = booking(employee, vehicle);
        for (int i = 0; i < 4; i++) {
            STRIPE.failNext(Operation.CREATE, Fault.ERROR_BEFORE);
            assertThat(start(booking, employee).code()).isEqualTo("PAYMENT_PENDING");
        }
        STRIPE.declining(true);
        for (int i = 0; i < 3; i++)
            assertThat(start(booking, employee).code()).isEqualTo("PAYMENT_REFUSED");
        long callsBefore = STRIPE.log().size();

        assertThat(start(booking, employee).code()).isEqualTo("START_ATTEMPTS_EXHAUSTED");
        assertThat(STRIPE.log()).hasSize((int) callsBefore);
    }

    @Test
    void theTripNamesTheReplacementVehicleAndReturnsIt() {
        battery(vehicle, 19);
        UUID replacement = vehicleAtHub(20);
        UUID booking = booking(employee, vehicle);

        Answer started = start(booking, employee);
        assertThat(started.status()).as(started.body()).isEqualTo(201);
        String trip = started.read("$.id");
        assertThat(one("SELECT vehicle_id::text FROM trip WHERE id=?::uuid", trip))
                .isEqualTo(replacement.toString());
        assertThat(vehicleState(replacement)).isEqualTo("IN_USE");
        assertThat(vehicleState(vehicle)).isEqualTo("AVAILABLE");

        assertThat(end(trip, otherHub, employee).status()).isEqualTo(200);
        assertThat(vehicleState(replacement)).isEqualTo("AVAILABLE");
        assertThat(hubs.currentHub(replacement)).isEqualTo(otherHub);
        assertThat(hubs.currentHub(vehicle)).isEqualTo(hub);
    }

    @Test
    void withoutAnEquivalentVehicleNothingIsRecordedOrCharged() {
        battery(vehicle, 19);
        UUID booking = booking(employee, vehicle);

        assertThat(start(booking, employee).code()).isEqualTo("VEHICLE_UNAVAILABLE");
        assertThat(trips(booking)).isEmpty();
        assertThat(bookingStatus(booking)).isEqualTo("CONFIRMED");
        assertThat(STRIPE.log()).isEmpty();
    }

    @Test
    void anOpenAttemptFollowsItsBookingToTheReassignedVehicle() {
        UUID replacement = vehicleAtHub(80);
        UUID booking = booking(employee, vehicle);
        STRIPE.failNext(Operation.CONFIRM, Fault.RESET_BEFORE);
        assertThat(start(booking, employee).code()).isEqualTo("PAYMENT_PENDING");
        organizations.system(() -> {
            jdbc.sql("UPDATE vehicle SET state='MAINTENANCE' WHERE id=?").param(vehicle).update();
            return jdbc.sql("UPDATE booking SET vehicle_id=? WHERE id=?")
                    .params(replacement, booking)
                    .update();
        });

        Answer retry = start(booking, employee);

        assertThat(retry.status()).as(retry.body()).isEqualTo(201);
        assertThat(one("SELECT vehicle_id::text FROM trip WHERE booking_id=?", booking))
                .isEqualTo(replacement.toString());
        assertThat(vehicleState(replacement)).isEqualTo("IN_USE");
        assertThat(vehicleState(vehicle)).isEqualTo("MAINTENANCE");
        assertThat(STRIPE.calls(Operation.CREATE)).isEqualTo(1);
    }

    /** T037: the real withdrawal path (Fleet after-commit event, booking sweep), not SQL. */
    @Test
    void deactivatingTheVehicleOfAnOpenAttemptMovesTheAttemptToAReplacement() {
        UUID replacement = vehicleAtHub(80);
        UUID booking = booking(employee, vehicle);
        STRIPE.failNext(Operation.CONFIRM, Fault.RESET_BEFORE);
        assertThat(start(booking, employee).code()).isEqualTo("PAYMENT_PENDING");
        long version = Long.parseLong(one("SELECT version::text FROM vehicle WHERE id=?", vehicle));

        organizations.system(() -> vehicleLifecycle.deactivate(vehicle, version, "ww87-withdraw"));

        assertThat(one("SELECT vehicle_id::text FROM booking WHERE id=?", booking))
                .isEqualTo(replacement.toString());
        Answer retry = start(booking, employee);
        assertThat(retry.status()).as(retry.body()).isEqualTo(201);
        assertThat(one("SELECT vehicle_id::text FROM trip WHERE booking_id=?", booking))
                .isEqualTo(replacement.toString());
        assertThat(vehicleState(replacement)).isEqualTo("IN_USE");
        assertThat(one("SELECT active::text FROM vehicle WHERE id=?", vehicle)).isEqualTo("false");
        assertThat(STRIPE.calls(Operation.CREATE)).isEqualTo(1);
        assertThat(ledger(booking)).containsExactly("DEPOSIT_HOLD:SUCCEEDED");
    }

    @Test
    void batteryDropDuringPaymentDoesNotByItselfPreventActivation() throws Exception {
        UUID booking = booking(employee, vehicle);
        Answer answer =
                whileConfirming(
                        booking,
                        employee,
                        () -> {
                            battery(vehicle, 5);
                            return null;
                        });

        assertThat(answer.status()).as(answer.body()).isEqualTo(201);
        assertThat(vehicleState(vehicle)).isEqualTo("IN_USE");
        assertThat(trips(booking)).containsExactly("IN_PROGRESS");
        assertThat(ledger(booking)).containsExactly("DEPOSIT_HOLD:SUCCEEDED");
    }

    @ParameterizedTest
    @EnumSource(
            value = Fault.class,
            names = {"HOLD_AFTER", "HOLD_BEFORE"},
            mode = EnumSource.Mode.EXCLUDE)
    void everyProviderFaultIsRecoverableWithAtMostOneDeposit(Fault fault) {
        for (Operation operation : List.of(Operation.CREATE, Operation.CONFIRM)) {
            UUID bike = vehicleAtHub(80);
            String person = employee();
            UUID booking = booking(person, bike);
            STRIPE.failNext(operation, fault);

            Answer first = start(booking, person);
            boolean recoveredAtOnce = operation == Operation.CONFIRM && fault == Fault.ERROR_AFTER;
            if (recoveredAtOnce) assertThat(first.status()).isEqualTo(201);
            else
                assertThat(first.code()).as("%s %s", operation, fault).isEqualTo("PAYMENT_PENDING");
            assertThat(first.body()).doesNotContain("pi_").doesNotContain("api_error");

            STRIPE.awaitIdle();
            Answer retry = start(booking, person);
            assertThat(retry.status())
                    .as("%s %s: %s", operation, fault, retry.body())
                    .isEqualTo(recoveredAtOnce ? 200 : 201);
            assertThat(trips(booking)).filteredOn("IN_PROGRESS"::equals).hasSize(1);
            String trip =
                    one(
                            "SELECT id::text FROM trip WHERE booking_id=? AND status='IN_PROGRESS'",
                            booking);
            assertThat(STRIPE.fundsHeld()).filteredOn(trip::equals).hasSize(1);
            assertThat(STRIPE.intentsPerTrip().values()).containsOnly(1);
            assertThat(STRIPE.confirmationsPerIntent().values()).allMatch(n -> n <= 1);
        }
    }

    @Test
    void anAttemptInterruptedAfterARefusalIsReplacedInTheSameRequest() {
        UUID booking = booking(employee, vehicle);
        STRIPE.failNext(Operation.CONFIRM, Fault.RESET_BEFORE);
        assertThat(start(booking, employee).code()).isEqualTo("PAYMENT_PENDING");
        organizations.system(() ->
                jdbc.sql(
                                "UPDATE ledger_entry SET status='FAILED', settled_at=now() WHERE organization_id=?")
                        .param(org.id())
                        .update());

        assertThat(start(booking, employee).status()).isEqualTo(201);
        assertThat(trips(booking))
                .containsExactlyInAnyOrder("START_FAILED:PAYMENT_REFUSED", "IN_PROGRESS");
    }

    @Test
    void anOutcomeRecordedAfterTheLeaseWasLostDoesNotActivateTheTrip() throws Exception {
        UUID booking = booking(employee, vehicle);

        Answer late =
                whileConfirming(
                        booking,
                        employee,
                        () -> {
                            CLOCK.advance(Duration.ofSeconds(46));
                            battery(vehicle, 80);
                            return null;
                        });

        assertThat(late.code()).isEqualTo("PAYMENT_PENDING");
        assertThat(trips(booking)).containsExactly("STARTING");
        assertThat(ledger(booking)).containsExactly("DEPOSIT_HOLD:PENDING");

        assertThat(start(booking, employee).status()).isEqualTo(201);
        assertThat(ledger(booking)).containsExactly("DEPOSIT_HOLD:SUCCEEDED");
        assertThat(STRIPE.confirmationsPerIntent().values()).containsExactly(1);
    }

    @Test
    void theReconcilerRecordsALostConfirmationWithoutStartingTheTrip() {
        UUID booking = booking(employee, vehicle);
        STRIPE.failNext(Operation.CONFIRM, Fault.RESET_AFTER);
        assertThat(start(booking, employee).code()).isEqualTo("PAYMENT_PENDING");

        reconciler.runOnce();

        assertThat(ledger(booking)).containsExactly("DEPOSIT_HOLD:SUCCEEDED");
        assertThat(trips(booking)).containsExactly("STARTING");
        assertThat(STRIPE.calls(Operation.CONFIRM)).isEqualTo(1);
        assertThat(start(booking, employee).status()).isEqualTo(201);
    }

    @Test
    void theReconcilerNeverTouchesTheHoldOfARunningTrip() {
        UUID booking = booking(employee, vehicle);
        assertThat(start(booking, employee).status()).isEqualTo(201);
        UUID trip = UUID.fromString(one("SELECT id::text FROM trip WHERE booking_id=?", booking));
        CLOCK.advance(Duration.ofHours(25));

        // The job listed the hold while it was still pending and reaches it after it settled.
        TenantContext.call(
                TenantContext.Scope.of(org.id()),
                () -> {
                    deposits.reconcileRelease(trip);
                    deposits.reconcileLostConfirmation(trip);
                    return null;
                });

        assertThat(ledger(booking)).containsExactly("DEPOSIT_HOLD:SUCCEEDED");
        assertThat(STRIPE.fundsHeld()).containsExactly(trip.toString());
    }

    @Test
    void twoBookingsOfOneEmployeeStartedTogetherGiveOneTripAndOneDeposit() throws Exception {
        int lostRaces = 0;
        for (int round = 0; round < 25; round++) {
            String person = employee();
            UUID first = booking(person, vehicleAtHub(80));
            UUID second = booking(person, vehicleAtHub(80));

            List<Answer> answers =
                    together(List.of(() -> start(first, person), () -> start(second, person)));

            assertThat(answers).filteredOn(a -> a.status() == 201).hasSize(1);
            assertThat(answers)
                    .filteredOn(a -> a.status() != 201)
                    .allMatch(a -> a.code().equals("ACTIVE_TRIP_EXISTS"));
            if (!trips(first).isEmpty() && !trips(second).isEmpty()) lostRaces++;
            settleReleases();
            List<String> held = STRIPE.fundsHeld();
            assertThat(held)
                    .filteredOn(trip ->
                            person.equals(one("SELECT subject FROM trip WHERE id=?::uuid", trip)))
                    .hasSize(1);
        }
        assertThat(lostRaces).as("rounds in which both requests reached the provider").isPositive();
    }

    @Test
    void aUsedBookingCannotStartAgain() {
        UUID booking = booking(employee, vehicle);
        Answer started = start(booking, employee);
        assertThat(start(booking, employee).status()).isEqualTo(200);
        end(started.read("$.id"), otherHub, employee);

        Answer again = start(booking, employee);

        assertThat(again.status()).isEqualTo(409);
        assertThat(again.code()).isEqualTo("BOOKING_ALREADY_USED");
    }

    @Test
    void warningsFollowTheBookedDurationWhenTheEmployeeStartsLate() {
        // Booked for 30 minutes and started 14 minutes late: 16 minutes remain, then fewer.
        UUID booking = booking(employee, vehicle, CLOCK.instant().minus(Duration.ofMinutes(14)));
        CLOCK.advance(Duration.ofSeconds(30));
        String trip = start(booking, employee).read("$.id");
        String planned = trip(trip).read("$.plannedEnd");
        assertThat(trip(trip).read("$.warnings.length()")).isEqualTo("0");

        organizations.system(() ->
                jdbc.sql(
                                "UPDATE trip SET actual_start=planned_end - interval '10 minutes' WHERE id=?::uuid")
                        .param(trip)
                        .update());
        CLOCK.set(Instant.parse(planned).minus(Duration.ofMinutes(5)));
        Answer approaching = trip(trip);
        assertThat(approaching.read("$.warnings[0].code")).isEqualTo("END_APPROACHING");
        CLOCK.set(Instant.parse(planned));
        Answer due = trip(trip);
        assertThat(due.body()).contains("RETURN_BY");
        assertThat(Instant.parse(due.read("$.returnBy")))
                .isEqualTo(Instant.parse(planned).plus(Duration.ofMinutes(10)));
    }

    @Test
    void simultaneousReturnsReleaseTheDepositOnce() throws Exception {
        for (int round = 0; round < 25; round++) {
            String person = employee();
            UUID bike = vehicleAtHub(80);
            UUID booking = booking(person, bike);
            String trip = start(booking, person).read("$.id");

            List<Answer> answers =
                    together(
                            List.of(
                                    () -> end(trip, otherHub, person),
                                    () -> end(trip, otherHub, person)));

            assertThat(answers).allMatch(a -> a.status() == 200);
            assertThat(answers.get(0).read("$.actualEnd"))
                    .isEqualTo(answers.get(1).read("$.actualEnd"));
            assertThat(ledger(booking))
                    .containsExactly("DEPOSIT_HOLD:SUCCEEDED", "DEPOSIT_RELEASE:PENDING");
            assertThat(
                            rows(
                                    "SELECT 1 FROM vehicle_lifecycle_change WHERE vehicle_id=? AND cause='TRIP_ENDED'",
                                    bike))
                    .hasSize(1);
        }
        settleReleases();
        assertThat(STRIPE.fundsHeld()).isEmpty();
        assertThat(STRIPE.cancellationsPerIntent().values()).hasSize(25).containsOnly(1);
    }

    /** Runs {@code change} after the provider executed the confirmation and before it answers. */
    private Answer whileConfirming(UUID booking, String person, Callable<Void> change)
            throws Exception {
        STRIPE.holdNext(Operation.CONFIRM, Fault.HOLD_AFTER);
        ExecutorService caller = Executors.newSingleThreadExecutor();
        try {
            int held = STRIPE.fundsHeld().size();
            Future<Answer> answer = caller.submit(() -> start(booking, person));
            Awaitility.await()
                    .atMost(Duration.ofSeconds(10))
                    .pollInterval(Duration.ofMillis(5))
                    .until(() -> STRIPE.fundsHeld().size() > held);
            change.call();
            STRIPE.releaseHeld();
            return answer.get(20, TimeUnit.SECONDS);
        } finally {
            caller.shutdownNow();
        }
    }

    private static List<Answer> together(List<Callable<Answer>> requests) throws Exception {
        CyclicBarrier barrier = new CyclicBarrier(requests.size());
        ExecutorService callers = Executors.newFixedThreadPool(requests.size());
        try {
            List<Future<Answer>> pending = new ArrayList<>();
            for (Callable<Answer> request : requests)
                pending.add(
                        callers.submit(() -> {
                            barrier.await(5, TimeUnit.SECONDS);
                            return request.call();
                        }));
            List<Answer> answers = new ArrayList<>();
            for (Future<Answer> one : pending) answers.add(one.get(30, TimeUnit.SECONDS));
            return answers;
        } finally {
            callers.shutdownNow();
        }
    }
}
