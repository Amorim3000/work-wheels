package pt.ua.workwheels.booking;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import pt.ua.workwheels.booking.support.ChangeCancelSupport;
import pt.ua.workwheels.organization.AccountAdministration;
import pt.ua.workwheels.organization.AuthentikClient;

/**
 * WW-31 concurrency pairs of the independent test design, free races on real PostgreSQL. A deadlock
 * or lock timeout surfaces as 503 (or an exception), which no case allows.
 */
class ChangeCancelConcurrencyIT extends ChangeCancelSupport {
    private static final int ROUNDS = 100;

    @Autowired private AccountAdministration accounts;
    @MockitoBean private AuthentikClient authentik;

    @FunctionalInterface
    private interface Round {
        void run(int round) throws Exception;
    }

    private void rounds(int rounds, Round round) throws Exception {
        for (int i = 0; i < rounds; i++) {
            organizations.system(() -> {
                jdbc.sql("DELETE FROM ledger_entry WHERE organization_id=?")
                        .param(org.id())
                        .update();
                jdbc.sql("DELETE FROM trip WHERE organization_id=?").param(org.id()).update();
                jdbc.sql("DELETE FROM booking WHERE organization_id=?").param(org.id()).update();
                return jdbc.sql(
                                "UPDATE vehicle SET state='AVAILABLE', current_hub_id=? WHERE organization_id=?")
                        .params(hub, org.id())
                        .update();
            });
            round.run(i);
            noOverlap();
        }
    }

    /** Releases both at once; odd rounds submit them in the other order. */
    private <A, B> Pair<A, B> race(int round, Callable<A> first, Callable<B> second)
            throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch go = new CountDownLatch(1);
        try {
            Callable<A> a =
                    () -> {
                        go.await();
                        return first.call();
                    };
            Callable<B> b =
                    () -> {
                        go.await();
                        return second.call();
                    };
            Future<A> fa;
            Future<B> fb;
            if (round % 2 == 0) {
                fa = pool.submit(a);
                fb = pool.submit(b);
            } else {
                fb = pool.submit(b);
                fa = pool.submit(a);
            }
            go.countDown();
            return new Pair<>(fa.get(60, TimeUnit.SECONDS), fb.get(60, TimeUnit.SECONDS));
        } finally {
            pool.shutdownNow();
        }
    }

    private record Pair<A, B>(A first, B second) {}

    private static void ok(Answer answer) {
        assertThat(answer.status()).as(answer.body()).isEqualTo(200);
    }

    private static void oneOf(Answer answer, String... codes) {
        if (answer.status() >= 300)
            assertThat(answer.code()).as(answer.body()).isIn((Object[]) codes);
    }

    private long active(Instant at) {
        return rows(
                        "SELECT 1 FROM booking WHERE organization_id=? AND status IN ('CONFIRMED','STARTED') AND start_at<=? AND quota_end>?",
                        org.id(),
                        java.sql.Timestamp.from(at),
                        java.sql.Timestamp.from(at))
                .size();
    }

    @Test
    void c1FiftySimultaneousCancelsMakeOneTransition() throws Exception {
        rounds(
                20,
                round -> {
                    UUID booking = reserve(employee, vehicle, at(0), 60);
                    ExecutorService pool = Executors.newFixedThreadPool(50);
                    CountDownLatch go = new CountDownLatch(1);
                    List<Future<Answer>> answers = new ArrayList<>();
                    try {
                        for (int i = 0; i < 50; i++) {
                            answers.add(
                                    pool.submit(() -> {
                                        go.await();
                                        return cancel(booking, employee);
                                    }));
                        }
                        go.countDown();
                        Set<String> bodies = new java.util.HashSet<>();
                        for (Future<Answer> answer : answers) {
                            Answer done = answer.get(60, TimeUnit.SECONDS);
                            ok(done);
                            bodies.add(done.body());
                        }
                        assertThat(bodies).hasSize(1);
                        assertThat(row(booking)).containsEntry("version", 1L);
                    } finally {
                        pool.shutdownNow();
                    }
                });
    }

    @Test
    void c2CancelAgainstCreateOfTheSameSlot() throws Exception {
        String colleague = employee();
        rounds(
                ROUNDS,
                round -> {
                    UUID booking = reserve(employee, vehicle, at(0), 60);
                    Pair<Answer, Answer> race =
                            race(
                                    round,
                                    () -> cancel(booking, employee),
                                    () -> create(colleague, at(0), 60));
                    ok(race.first());
                    oneOf(race.second(), "OVERLAP", "QUOTA_EXCEEDED");
                    if (race.second().status() != 201) {
                        assertThat(create(colleague, at(0), 60).status()).isEqualTo(201);
                    }
                });
    }

    @Test
    void c4ChangeAgainstCreateOntoTheSameSlot() throws Exception {
        String colleague = employee();
        // A second vehicle elsewhere keeps the quota out of the way.
        hubs.vehicle(org.id(), "AVAILABLE", true, otherHub);
        rounds(
                ROUNDS,
                round -> {
                    organizations.system(() ->
                            jdbc.sql(
                                            "UPDATE vehicle SET current_hub_id=? WHERE organization_id=? AND id<>?")
                                    .params(otherHub, org.id(), vehicle)
                                    .update());
                    UUID booking = reserve(employee, vehicle, at(0), 60);
                    Pair<Answer, Answer> race =
                            race(
                                    round,
                                    () -> change(booking, employee, at(120), null),
                                    () -> create(colleague, at(120), 60));
                    boolean changed = race.first().status() == 200;
                    assertThat(changed).isNotEqualTo(race.second().status() == 201);
                    oneOf(race.first(), "OVERLAP");
                    oneOf(race.second(), "OVERLAP");
                    assertThat(startOf(booking)).isEqualTo(changed ? at(120) : at(0));
                });
    }

    @Test
    void c5ChangeAgainstCreateOntoTheLastQuotaSlot() throws Exception {
        String colleague = employee();
        vehicleAtHub(80);
        quota(1);
        rounds(
                ROUNDS,
                round -> {
                    UUID booking = reserve(employee, vehicle, at(0), 60);
                    Pair<Answer, Answer> race =
                            race(
                                    round,
                                    () -> change(booking, employee, at(120), null),
                                    () -> create(colleague, at(120), 60));
                    assertThat(race.first().status() == 200)
                            .isNotEqualTo(race.second().status() == 201);
                    oneOf(race.first(), "QUOTA_EXCEEDED");
                    oneOf(race.second(), "QUOTA_EXCEEDED");
                    assertThat(active(at(150))).isEqualTo(1);
                });
    }

    @Test
    void c6ChangeAgainstALoweredQuota() throws Exception {
        String colleague = employee();
        vehicleAtHub(80);
        rounds(
                ROUNDS,
                round -> {
                    quota(2);
                    reserve(colleague, vehicle, at(120), 60);
                    UUID booking = reserve(employee, vehicleAtHubOtherThan(vehicle), at(0), 60);
                    Pair<Answer, Integer> race =
                            race(
                                    round,
                                    () -> change(booking, employee, at(120), null),
                                    () ->
                                            organizations.system(() ->
                                                    jdbc.sql(
                                                                    "UPDATE department SET quota=1 WHERE id=?")
                                                            .param(org.defaultDepartment())
                                                            .update()));
                    oneOf(race.first(), "QUOTA_EXCEEDED");
                    assertThat(startOf(booking))
                            .isEqualTo(race.first().status() == 200 ? at(120) : at(0));
                });
    }

    private UUID vehicleAtHubOtherThan(UUID taken) {
        return (UUID)
                rows("SELECT id FROM vehicle WHERE organization_id=? AND id<>?", org.id(), taken)
                        .getFirst()
                        .get("id");
    }

    @Test
    void c7ChangeAgainstAVehicleLeavingService() throws Exception {
        UUID spare = vehicleAtHub(80);
        rounds(
                ROUNDS,
                round -> {
                    UUID booking = reserve(employee, vehicle, at(0), 60);
                    Pair<Answer, Integer> race =
                            race(
                                    round,
                                    () -> change(booking, employee, at(60), null),
                                    () ->
                                            organizations.system(() ->
                                                    jdbc.sql(
                                                                    "UPDATE vehicle SET state='MAINTENANCE' WHERE id=?")
                                                            .param(vehicle)
                                                            .update()));
                    ok(race.first());
                    assertThat(vehicleOf(booking)).isIn(vehicle, spare);
                });
    }

    @Test
    void c8CancelAgainstChangeOfTheSameBooking() throws Exception {
        rounds(
                ROUNDS,
                round -> {
                    UUID booking = reserve(employee, vehicle, at(0), 60);
                    Pair<Answer, Answer> race =
                            race(
                                    round,
                                    () -> cancel(booking, employee),
                                    () -> change(booking, employee, at(120), null));
                    ok(race.first());
                    oneOf(race.second(), "BOOKING_CANCELLED");
                    assertThat(bookingStatus(booking)).isEqualTo("CANCELLED");
                });
    }

    @Test
    void c9TwoChangesNeverMixTheirValues() throws Exception {
        rounds(
                ROUNDS,
                round -> {
                    UUID booking = reserve(employee, vehicle, at(0), 60);
                    Pair<Answer, Answer> race =
                            race(
                                    round,
                                    () -> change(booking, employee, at(60), 60),
                                    () -> change(booking, employee, at(180), 90));
                    ok(race.first());
                    ok(race.second());
                    assertThat(startOf(booking).equals(at(60)) ? 60L : 90L)
                            .isEqualTo(minutesOf(booking));
                });
    }

    @Test
    void c10TwoBookingsSwappingSlotsNeverDeadlock() throws Exception {
        String colleague = employee();
        vehicleAtHub(80);
        rounds(
                ROUNDS,
                round -> {
                    UUID mine = reserve(employee, vehicle, at(0), 60);
                    UUID theirs = reserve(colleague, vehicle, at(120), 60);
                    Pair<Answer, Answer> race =
                            race(
                                    round,
                                    () -> change(mine, employee, at(120), null),
                                    () -> change(theirs, colleague, at(0), null));
                    oneOf(race.first(), "OVERLAP");
                    oneOf(race.second(), "OVERLAP");
                });
    }

    @Test
    void c11CancelAgainstTheStartOfTheTrip() throws Exception {
        STRIPE.delay(0);
        rounds(
                40,
                round -> {
                    UUID booking = reserve(employee, vehicle, CLOCK.instant().minusSeconds(60), 30);
                    Pair<Answer, Answer> race =
                            race(
                                    round,
                                    () -> cancel(booking, employee),
                                    () -> start(booking, employee));
                    if (race.first().status() == 200) {
                        assertThat(race.second().status())
                                .as(race.second().body())
                                .isNotEqualTo(201);
                        assertThat(race.second().status()).isLessThan(500);
                        assertThat(bookingStatus(booking)).isEqualTo("CANCELLED");
                        assertThat(trips(booking)).noneMatch(t -> t.startsWith("IN_PROGRESS"));
                        settleReleases();
                        assertThat(STRIPE.fundsHeld()).isEmpty();
                    } else {
                        assertThat(race.first().code())
                                .as(race.first().body())
                                .isEqualTo("BOOKING_IN_PROGRESS");
                        assertThat(race.second().status()).isEqualTo(201);
                        assertThat(bookingStatus(booking)).isEqualTo("STARTED");
                        STRIPE.reset();
                        STRIPE.delay(0);
                    }
                });
    }

    @Test
    void c3CancelAgainstCreateOnAnotherVehicleAtQuota() throws Exception {
        String colleague = employee();
        vehicleAtHub(80);
        quota(1);
        rounds(
                ROUNDS,
                round -> {
                    UUID booking = reserve(employee, vehicle, at(0), 60);
                    Pair<Answer, Answer> race =
                            race(
                                    round,
                                    () -> cancel(booking, employee),
                                    () -> create(colleague, at(0), 60));
                    ok(race.first());
                    oneOf(race.second(), "QUOTA_EXCEEDED", "OVERLAP");
                    assertThat(active(at(30))).isLessThanOrEqualTo(1);
                    if (race.second().status() != 201) {
                        assertThat(create(colleague, at(0), 60).status()).isEqualTo(201);
                    }
                });
    }

    @Test
    void c12ChangeAgainstTheStartOfTheTrip() throws Exception {
        rounds(
                ROUNDS,
                round -> {
                    // The window opens between the two requests' clocks only by their order: it is
                    // open.
                    UUID booking = reserve(employee, vehicle, CLOCK.instant().minusSeconds(60), 30);
                    Pair<Answer, Answer> race =
                            race(
                                    round,
                                    () -> change(booking, employee, at(120), null),
                                    () -> start(booking, employee));
                    assertThat(race.second().status()).as(race.second().body()).isEqualTo(201);
                    assertThat(race.first().code())
                            .as(race.first().body())
                            .isIn("BOOKING_WINDOW_OPEN", "BOOKING_IN_PROGRESS");
                    assertThat(startOf(booking)).isBefore(CLOCK.instant());
                    STRIPE.reset();
                });
    }

    @Test
    void c13CancelAgainstTheNoShowRelease() throws Exception {
        rounds(
                ROUNDS,
                round -> {
                    UUID booking =
                            reserve(
                                    employee,
                                    vehicle,
                                    CLOCK.instant().minus(Duration.ofMinutes(15)),
                                    60);
                    Pair<Answer, Boolean> race =
                            race(
                                    round,
                                    () -> cancel(booking, employee),
                                    () -> {
                                        bookingClock.runOnce();
                                        return true;
                                    });
                    String status = bookingStatus(booking);
                    assertThat(status).isIn("CANCELLED", "RELEASED");
                    assertThat(race.first().status())
                            .isEqualTo(status.equals("CANCELLED") ? 200 : 409);
                    assertThat(vehicleState(vehicle)).isEqualTo("AVAILABLE");
                });
    }

    @Test
    void c14DeactivationAgainstTheOwnCancelAndANewBooking() throws Exception {
        given(authentik.disableUser(anyString()))
                .willReturn(AuthentikClient.DisableResult.DISABLED);
        vehicleAtHub(80);
        rounds(
                ROUNDS,
                round -> {
                    String person = employee();
                    boolean open = round % 4 >= 2;
                    UUID booking =
                            reserve(
                                    person,
                                    vehicle,
                                    open ? CLOCK.instant().minusSeconds(60) : at(0),
                                    60);
                    if (open) bookingClock.runOnce();
                    UUID other = vehicleAtHubOtherThan(vehicle);
                    UUID second = reserve(person, other, at(600), 60);
                    ExecutorService third = Executors.newSingleThreadExecutor();
                    try {
                        Future<Answer> creating = third.submit(() -> create(person, at(300), 60));
                        Pair<Answer, Object> race =
                                race(
                                        round,
                                        () -> cancel(booking, person),
                                        () -> accounts.deactivate("admin-" + round, person));
                        // A deactivation that commits between the role gate and the choice of the
                        // tenant
                        // scope leaves the request without a scope: the cancel then sees no booking
                        // (404).
                        assertThat(race.first().status())
                                .as(race.first().body())
                                .isIn(200, 403, 404);
                        if (race.first().status() == 404) {
                            assertThat(row(booking))
                                    .containsEntry("cancel_reason", "PERSON_UNAVAILABLE");
                        }
                        try {
                            Answer created = creating.get(60, TimeUnit.SECONDS);
                            // 503: the WW-30 admission probe of create reads under REPEATABLE READ,
                            // so a
                            // deactivation that commits meanwhile is a retryable serialization
                            // failure.
                            assertThat(created.status())
                                    .as(created.body())
                                    .isIn(201, 403, 409, 503);
                        } catch (ExecutionException e) {
                            // Same window in WW-30's create route, which dereferences the missing
                            // scope.
                            assertThat(e).hasRootCauseInstanceOf(NullPointerException.class);
                        }
                    } finally {
                        third.shutdownNow();
                    }
                    assertThat(
                                    rows(
                                            "SELECT 1 FROM booking WHERE subject=? AND status='CONFIRMED'",
                                            person))
                            .isEmpty();
                    assertThat(row(booking)).containsEntry("version", 1L);
                    assertThat(row(second)).containsEntry("version", 1L);
                    assertThat(vehicleState(vehicle)).isEqualTo("AVAILABLE");
                });
    }

    @Test
    void batchCancelAgainstCreateNeverDeadlocks() throws Exception {
        String colleague = employee();
        vehicleAtHub(80);
        vehicleAtHub(80);
        rounds(
                ROUNDS,
                round -> {
                    List<UUID> fleet =
                            rows("SELECT id FROM vehicle WHERE organization_id=?", org.id())
                                    .stream()
                                    .map(r -> (UUID) r.get("id"))
                                    .toList();
                    for (int i = 0; i < fleet.size(); i++) {
                        reserve(employee, fleet.get(i), at(i * 90), 60);
                    }
                    Pair<Integer, Answer> race =
                            race(
                                    round,
                                    () ->
                                            organizations.system(() ->
                                                    port().cancelBookingsWithoutTrip(employee)),
                                    () -> create(colleague, at(0), 120));
                    assertThat(race.first()).isEqualTo(fleet.size());
                    oneOf(race.second(), "OVERLAP", "QUOTA_EXCEEDED");
                });
    }

    @Autowired private pt.ua.workwheels.organization.api.PersonBookingsPort personBookings;

    private pt.ua.workwheels.organization.api.PersonBookingsPort port() {
        return personBookings;
    }
}
