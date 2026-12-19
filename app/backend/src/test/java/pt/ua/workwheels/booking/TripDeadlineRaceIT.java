package pt.ua.workwheels.booking;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import java.util.EnumMap;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.locks.LockSupport;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import pt.ua.workwheels.booking.application.BookingCancellation;
import pt.ua.workwheels.booking.support.TripITSupport;
import pt.ua.workwheels.organization.api.TenantContext;
import pt.ua.workwheels.support.StripeStub.Fault;
import pt.ua.workwheels.support.StripeStub.Operation;

/**
 * WW-87 AC6/AC7: the start against the clock job, with the time moving during the race. A race in
 * which one side always wins proves nothing, so both outcomes must occur.
 */
class TripDeadlineRaceIT extends TripITSupport {
    private enum Winner {
        START,
        NO_SHOW
    }

    @Autowired private BookingCancellation cancellation;

    /**
     * Keeps the race undecided on a fast or a loaded machine: the clock job's delay follows the
     * last winner, with seeded jitter.
     */
    private static final class Balance {
        private final Random random = new Random(SEED);
        private double nanos = 5_000_000;

        long next() {
            return (long) (nanos * (0.5 + random.nextDouble()));
        }

        void record(Winner winner) {
            nanos = winner == Winner.START ? nanos * 0.8 : nanos * 1.25 + 100_000;
        }
    }

    private static final int ROUNDS = 200;
    private static final long SEED = 87_100L;

    private final ExecutorService actors = Executors.newFixedThreadPool(2);

    @AfterEach
    void stopActors() {
        actors.shutdownNow();
    }

    @Test
    void aStartAtTheNoShowDeadlineWinsOrLosesButNeverBoth() throws Exception {
        Balance balance = new Balance();
        Map<Winner, Integer> wins = new EnumMap<>(Winner.class);
        for (int round = 0; round < ROUNDS; round++) {
            CLOCK.reset();
            String person = employee();
            UUID bike = vehicleAtHub(80);
            Instant deadline = CLOCK.instant().plusMillis(1);
            UUID booking = booking(person, bike, deadline.minus(Duration.ofMinutes(15)));
            long headStart = balance.next();

            CyclicBarrier barrier = new CyclicBarrier(2);
            Future<Answer> start =
                    actors.submit(() -> {
                        barrier.await(5, TimeUnit.SECONDS);
                        return start(booking, person);
                    });
            Future<?> noShow =
                    actors.submit(() -> {
                        barrier.await(5, TimeUnit.SECONDS);
                        LockSupport.parkNanos(headStart);
                        CLOCK.set(deadline);
                        bookingClock.runOnce();
                        return null;
                    });
            Answer answer = start.get(20, TimeUnit.SECONDS);
            noShow.get(20, TimeUnit.SECONDS);
            bookingClock.runOnce();

            Winner winner = assertExactlyOneWinner(booking, bike, answer, round);
            balance.record(winner);
            wins.merge(winner, 1, Integer::sum);
        }
        assertThat(wins).as("seed %d, outcomes %s", SEED, wins).containsOnlyKeys(Winner.values());
        settleReleases();
        assertThat(STRIPE.fundsHeld()).hasSize(wins.get(Winner.START));
    }

    @Test
    void aPaymentAnsweredAtTheEndOfTheGraceActivatesOrReleasesButNeverBoth() throws Exception {
        Balance balance = new Balance();
        Map<Winner, Integer> wins = new EnumMap<>(Winner.class);
        for (int round = 0; round < 100; round++) {
            CLOCK.reset();
            String person = employee();
            UUID bike = vehicleAtHub(80);
            Instant deadline = CLOCK.instant().plusMillis(1);
            UUID booking = booking(person, bike, deadline.minus(Duration.ofMinutes(15)));
            Future<Answer> start = startUntilProviderExecuted(booking, person);
            long headStart = balance.next();

            CyclicBarrier barrier = new CyclicBarrier(2);
            Future<?> noShow =
                    actors.submit(() -> {
                        barrier.await(5, TimeUnit.SECONDS);
                        LockSupport.parkNanos(headStart);
                        CLOCK.set(deadline.plusSeconds(44));
                        bookingClock.runOnce();
                        CLOCK.set(deadline.plusSeconds(45).plusMillis(1));
                        bookingClock.runOnce();
                        return null;
                    });
            barrier.await(5, TimeUnit.SECONDS);
            STRIPE.releaseHeld();
            Answer answer = start.get(20, TimeUnit.SECONDS);
            noShow.get(20, TimeUnit.SECONDS);
            bookingClock.runOnce();

            Winner winner = assertExactlyOneWinner(booking, bike, answer, round);
            balance.record(winner);
            wins.merge(winner, 1, Integer::sum);
        }
        assertThat(wins).as("seed %d, outcomes %s", SEED, wins).containsOnlyKeys(Winner.values());
        settleReleases();
        assertThat(STRIPE.fundsHeld()).hasSize(wins.get(Winner.START));
    }

    @Test
    void aPaymentAcceptedAtTheLastInstantOfTheGraceStartsTheTrip() throws Exception {
        UUID booking = booking(employee, vehicle);
        Instant deadline = CLOCK.instant().plus(Duration.ofMinutes(14));
        Future<Answer> start = startUntilProviderExecuted(booking, employee);

        // The lease is renewed here: only the grace is under test.
        extendLease(booking);
        CLOCK.set(deadline.plusSeconds(45));
        battery(vehicle, 80);
        bookingClock.runOnce();
        STRIPE.releaseHeld();

        assertThat(start.get(20, TimeUnit.SECONDS).status()).isEqualTo(201);
        assertThat(bookingStatus(booking)).isEqualTo("STARTED");
    }

    @Test
    void aPaymentAcceptedAfterTheGraceNeverStartsEvenBeforeTheClockRuns() throws Exception {
        UUID booking = booking(employee, vehicle);
        Instant deadline = CLOCK.instant().plus(Duration.ofMinutes(14));
        Future<Answer> start = startUntilProviderExecuted(booking, employee);

        extendLease(booking);
        CLOCK.set(deadline.plusSeconds(45).plusMillis(1));
        battery(vehicle, 80);
        STRIPE.releaseHeld();

        assertThat(start.get(20, TimeUnit.SECONDS).code()).isEqualTo("BOOKING_RELEASED");
        assertThat(trips(booking)).containsExactly("START_FAILED:BOOKING_RELEASED");
        bookingClock.runOnce();
        assertThat(bookingStatus(booking)).isEqualTo("RELEASED");
        settleReleases();
        assertThat(STRIPE.fundsHeld()).isEmpty();
    }

    @Test
    void aBookingCancelledDuringPaymentNeverStartsAndItsDepositIsReleased() throws Exception {
        UUID booking = booking(employee, vehicle);
        Future<Answer> start = startUntilProviderExecuted(booking, employee);

        cancelBookingsOf(employee);
        STRIPE.releaseHeld();

        assertThat(start.get(20, TimeUnit.SECONDS).status()).isEqualTo(409);
        assertThat(bookingStatus(booking)).isEqualTo("CANCELLED");
        assertThat(trips(booking)).hasSize(1).allMatch(t -> t.startsWith("START_FAILED"));
        assertThat(vehicleState(vehicle)).isEqualTo("AVAILABLE");
        settleReleases();
        assertThat(STRIPE.fundsHeld()).isEmpty();
        assertThat(STRIPE.cancellationsPerIntent().values()).containsExactly(1);
    }

    @Test
    void aStartWithALostAnswerCanBeRepeatedWithinTheGraceButANewOneCannotBegin() {
        UUID booking = booking(employee, vehicle);
        Instant deadline = CLOCK.instant().plus(Duration.ofMinutes(14));
        STRIPE.failNext(Operation.CONFIRM, Fault.RESET_AFTER);
        assertThat(start(booking, employee).code()).isEqualTo("PAYMENT_PENDING");
        CLOCK.set(deadline.plusSeconds(10));
        battery(vehicle, 80);
        bookingClock.runOnce();

        assertThat(start(booking, employee).status()).isEqualTo(201);

        String other = employee();
        UUID bike = vehicleAtHub(80);
        UUID late = booking(other, bike, CLOCK.instant().minus(Duration.ofMinutes(15)));
        assertThat(start(late, other).code()).isEqualTo("BOOKING_RELEASED");
        assertThat(trips(late)).isEmpty();
    }

    /** The clock must wait for the transaction that is ending the booking, then read it again. */
    @Test
    void theOpeningWindowNeverReservesTheVehicleOfABookingBeingCancelled() throws Exception {
        UUID booking = booking(employee, vehicle);
        CountDownLatch cancelled = new CountDownLatch(1);
        CountDownLatch commit = new CountDownLatch(1);
        Future<?> cancellation =
                actors.submit(() ->
                        organizations.system(() -> {
                            jdbc.sql(
                                            "UPDATE booking SET status='CANCELLED', cancel_reason='USER', status_changed_at=now() WHERE id=?")
                                    .param(booking)
                                    .update();
                            cancelled.countDown();
                            try {
                                return commit.await(20, TimeUnit.SECONDS);
                            } catch (InterruptedException e) {
                                throw new IllegalStateException(e);
                            }
                        }));
        assertThat(cancelled.await(10, TimeUnit.SECONDS)).isTrue();
        Future<?> tick = actors.submit(() -> bookingClock.runOnce());
        boolean tickWaited;
        try {
            tick.get(700, TimeUnit.MILLISECONDS);
            tickWaited = false;
        } catch (TimeoutException e) {
            tickWaited = true;
        }
        commit.countDown();
        cancellation.get(20, TimeUnit.SECONDS);
        tick.get(20, TimeUnit.SECONDS);

        assertThat(tickWaited).as("the clock waits for the booking").isTrue();
        assertThat(vehicleState(vehicle)).isEqualTo("AVAILABLE");
    }

    @Test
    void theOpeningWindowReservesTheVehicleOnceAndNotBefore() {
        Instant opens = CLOCK.instant().plusSeconds(30);
        UUID booking = booking(employee, vehicle, opens);
        bookingClock.runOnce();
        assertThat(vehicleState(vehicle)).isEqualTo("AVAILABLE");

        CLOCK.set(opens);
        bookingClock.runOnce();
        bookingClock.runOnce();

        assertThat(vehicleState(vehicle)).isEqualTo("RESERVED");
        assertThat(bookingStatus(booking)).isEqualTo("CONFIRMED");
        assertThat(
                        rows(
                                "SELECT 1 FROM vehicle_lifecycle_change WHERE vehicle_id=? AND to_state='RESERVED'",
                                vehicle))
                .hasSize(1);
    }

    private Winner assertExactlyOneWinner(UUID booking, UUID bike, Answer answer, int round) {
        String booked = bookingStatus(booking);
        boolean active = trips(booking).contains("IN_PROGRESS");
        if (answer.status() == 201) {
            assertThat(booked).as("round %d", round).isEqualTo("STARTED");
            assertThat(active).as("round %d", round).isTrue();
            assertThat(vehicleState(bike)).isEqualTo("IN_USE");
            assertThat(ledger(booking)).containsExactly("DEPOSIT_HOLD:SUCCEEDED");
            return Winner.START;
        }
        assertThat(answer.code()).as("round %d", round).isIn("BOOKING_RELEASED", "PAYMENT_PENDING");
        assertThat(booked).as("round %d", round).isEqualTo("RELEASED");
        assertThat(active).as("round %d", round).isFalse();
        assertThat(vehicleState(bike)).isEqualTo("AVAILABLE");
        if (!trips(booking).isEmpty())
            assertThat(ledger(booking)).anyMatch(entry -> entry.startsWith("DEPOSIT_RELEASE"));
        return Winner.NO_SHOW;
    }

    private Future<Answer> startUntilProviderExecuted(UUID booking, String person) {
        STRIPE.holdNext(Operation.CONFIRM, Fault.HOLD_AFTER);
        int held = STRIPE.fundsHeld().size();
        Future<Answer> start = actors.submit(() -> start(booking, person));
        Awaitility.await()
                .atMost(Duration.ofSeconds(10))
                .pollInterval(Duration.ofMillis(2))
                .until(() -> STRIPE.fundsHeld().size() > held);
        return start;
    }

    private void extendLease(UUID booking) {
        organizations.system(() ->
                jdbc.sql(
                                "UPDATE ledger_entry SET lease_until=lease_until + interval '1 hour' WHERE trip_id IN (SELECT id FROM trip WHERE booking_id=?)")
                        .param(booking)
                        .update());
    }

    private void cancelBookingsOf(String person) {
        TenantContext.call(
                TenantContext.Scope.of(org.id()),
                () -> tx.execute(status -> cancellation.cancelAllOf(person)));
    }
}
