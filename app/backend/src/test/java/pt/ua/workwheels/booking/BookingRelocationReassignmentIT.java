package pt.ua.workwheels.booking;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;
import pt.ua.workwheels.booking.api.BookingRelocationReassignment;
import pt.ua.workwheels.booking.api.BookingsPreventRelocationException;
import pt.ua.workwheels.booking.application.CreateBooking;
import pt.ua.workwheels.fleet.api.FleetApi;
import pt.ua.workwheels.organization.api.Role;
import pt.ua.workwheels.organization.api.TenantContext;
import pt.ua.workwheels.support.OrganizationFixtures;
import pt.ua.workwheels.support.OrganizationFixtures.Org;
import pt.ua.workwheels.support.PostgresTestConfiguration;
import pt.ua.workwheels.support.TestJwtConfiguration;

@SpringBootTest
@Import({PostgresTestConfiguration.class, TestJwtConfiguration.class})
class BookingRelocationReassignmentIT {
    @Autowired private BookingRelocationReassignment reassignment;
    @Autowired private CreateBooking createBooking;
    @Autowired private FleetApi fleet;
    @Autowired private JdbcClient jdbc;
    @Autowired private TransactionTemplate tx;

    private OrganizationFixtures db;
    private Org org;
    private UUID hubId;
    private UUID sourceVehicleId;
    private String employee;

    @BeforeEach
    void setUp() {
        db = new OrganizationFixtures(jdbc, tx);
        org = db.client("Atomic relocation bookings");
        hubId = UUID.randomUUID();
        employee = db.member(org.id(), org.defaultDepartment(), Role.EMPLOYEE);
        db.system(() -> {
            jdbc.sql(
                            "INSERT INTO hub (id, organization_id, name, location, latitude, longitude, physical_capacity, version)"
                                    + " VALUES (?, ?, 'Relocation Hub', 'Aveiro Campus', 40.6300, -8.6500, 10, 0)")
                    .params(hubId, org.id())
                    .update();
            jdbc.sql("UPDATE department SET quota = 20 WHERE id = ?")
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
        sourceVehicleId = registerVehicle("SOURCE");
    }

    @Test
    void atomicModeMovesEveryBookingAndJoinsTheCallerTransaction() {
        Instant start = Instant.now().plus(5, ChronoUnit.DAYS).truncatedTo(ChronoUnit.MINUTES);
        CreateBooking.Result first = create(start, "source-first");
        CreateBooking.Result second = create(start.plus(4, ChronoUnit.HOURS), "source-second");
        UUID replacement = registerVehicle("REPLACEMENT");

        int moved =
                inOrganizationTransaction(() ->
                        reassignment.reassignAllForRelocation(
                                org.id(), sourceVehicleId, Instant.now()));

        assertThat(moved).isEqualTo(2);
        assertThat(vehicleOf(first.booking().id())).isEqualTo(replacement);
        assertThat(vehicleOf(second.booking().id())).isEqualTo(replacement);
    }

    @Test
    void atomicReassignmentUsesThresholdGroupPriorityAndLoadsFreshTelemetryForFutureBookings() {
        Instant start = Instant.now().plus(6, ChronoUnit.DAYS).truncatedTo(ChronoUnit.MINUTES);
        CreateBooking.Result booking = create(start, "br20-reassign-priority");
        UUID highBatteryShorterGap = registerVehicle("BR20-HIGH");
        UUID lowBatteryThresholdGap = registerVehicle("BR20-LOW");
        insertPreviousBooking(highBatteryShorterGap, start, 59, 10);
        insertPreviousBooking(lowBatteryThresholdGap, start, 60, 10);
        setBattery(highBatteryShorterGap, 90);
        setBattery(lowBatteryThresholdGap, 40);

        int moved =
                inOrganizationTransaction(() ->
                        reassignment.reassignAllForRelocation(
                                org.id(), sourceVehicleId, Instant.now()));

        assertThat(moved).isEqualTo(1);
        assertThat(vehicleOf(booking.booking().id())).isEqualTo(lowBatteryThresholdGap);
    }

    @Test
    void anyUnmovableBookingRollsBackEarlierReassignments() {
        Instant start = Instant.now().plus(6, ChronoUnit.DAYS).truncatedTo(ChronoUnit.MINUTES);
        CreateBooking.Result movable = create(start, "atomic-movable");
        CreateBooking.Result blocked = create(start.plus(4, ChronoUnit.HOURS), "atomic-blocked");
        UUID replacement = registerVehicle("PARTIAL");
        CreateBooking.Result blocker = create(start.plus(4, ChronoUnit.HOURS), "candidate-blocker");
        assertThat(blocker.booking().vehicleId()).isEqualTo(replacement);

        assertThatThrownBy(() ->
                        inOrganizationTransaction(() ->
                                reassignment.reassignAllForRelocation(
                                        org.id(), sourceVehicleId, Instant.now())))
                .isInstanceOf(BookingsPreventRelocationException.class);

        assertThat(vehicleOf(movable.booking().id())).isEqualTo(sourceVehicleId);
        assertThat(vehicleOf(blocked.booking().id())).isEqualTo(sourceVehicleId);
        assertThat(vehicleOf(blocker.booking().id())).isEqualTo(replacement);
    }

    @Test
    void bookingCommittedWhileRelocationWaitsForVehicleLockIsDetectedAndRelocationAborts()
            throws Exception {
        Instant start = Instant.now().plus(8, ChronoUnit.DAYS).truncatedTo(ChronoUnit.MINUTES);
        create(start, "race-existing");
        CreateBooking.Result replacementBlocker =
                create(start.plus(4, ChronoUnit.HOURS), "replacement-blocker");
        UUID replacement = registerVehicle("RACE-REPLACEMENT");
        db.system(() ->
                jdbc.sql("UPDATE booking SET vehicle_id = ? WHERE id = ?")
                        .params(replacement, replacementBlocker.booking().id())
                        .update());
        CountDownLatch vehicleHeld = new CountDownLatch(1);
        CountDownLatch releaseVehicle = new CountDownLatch(1);
        ExecutorService workers = Executors.newFixedThreadPool(3);
        Future<?> lockHolder = null;
        try {
            lockHolder =
                    workers.submit(() ->
                            TenantContext.call(
                                    TenantContext.Scope.of(org.id()),
                                    () ->
                                            tx.execute(status -> {
                                                jdbc.sql(
                                                                "SELECT id FROM vehicle WHERE id = ? FOR NO KEY UPDATE")
                                                        .param(sourceVehicleId)
                                                        .query(UUID.class)
                                                        .single();
                                                vehicleHeld.countDown();
                                                await(releaseVehicle);
                                                return null;
                                            })));
            assertThat(vehicleHeld.await(5, TimeUnit.SECONDS)).isTrue();

            Future<CreateBooking.Result> creator =
                    workers.submit(
                            () -> create(start.plus(4, ChronoUnit.HOURS), "race-new-booking"));
            awaitLockWaiters(1);

            Future<Boolean> relocation =
                    workers.submit(() -> {
                        try {
                            inOrganizationTransaction(() ->
                                    reassignment.reassignAllForRelocation(
                                            org.id(), sourceVehicleId, Instant.now()));
                            return false;
                        } catch (BookingsPreventRelocationException expected) {
                            return true;
                        }
                    });
            awaitLockWaiters(2);
            releaseVehicle.countDown();

            assertThat(creator.get(15, TimeUnit.SECONDS).booking().vehicleId())
                    .isEqualTo(sourceVehicleId);
            assertThat(relocation.get(15, TimeUnit.SECONDS)).isTrue();
            assertThat(countConfirmedOn(sourceVehicleId)).isEqualTo(2);
        } finally {
            releaseVehicle.countDown();
            workers.shutdownNow();
            if (lockHolder != null) {
                lockHolder.get(10, TimeUnit.SECONDS);
            }
        }
    }

    private CreateBooking.Result create(Instant start, String key) {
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
                                        60,
                                        null,
                                        key)));
    }

    private UUID registerVehicle(String label) {
        return fleet.registerIfAbsent(
                        label + "-" + UUID.randomUUID().toString().substring(0, 8),
                        "ELECTRIC_BIKE",
                        Map.of("model", "Model X"),
                        org.id(),
                        hubId)
                .id();
    }

    private void insertPreviousBooking(
            UUID vehicleId, Instant requestStart, long gapMinutes, long turnaroundMinutes) {
        Instant previousEnd = requestStart.minus(gapMinutes, ChronoUnit.MINUTES);
        Instant previousStart = previousEnd.minus(30, ChronoUnit.MINUTES);
        db.system(() -> {
            jdbc.sql(
                            "INSERT INTO booking (id, organization_id, department_id, subject, hub_id, destination_hub_id, vehicle_id, vehicle_type, status, cancel_reason, start_at, end_at, quota_end, blocked_until, no_show_deadline, rules_version, max_duration_min, min_battery_pct, no_show_min, deposit_cents, deposit_currency, client_request_id, request_fingerprint, created_at, status_changed_at, version)"
                                    + " VALUES (?, ?, ?, ?, ?, NULL, ?, 'ELECTRIC_BIKE', 'CONFIRMED', NULL, ?, ?, ?, ?, ?, 0, 120, 20, 15, 0, 'EUR', NULL, NULL, now(), NULL, 0)")
                    .params(
                            UUID.randomUUID(),
                            org.id(),
                            org.defaultDepartment(),
                            "br20-reassignment-prior",
                            hubId,
                            vehicleId,
                            Timestamp.from(previousStart),
                            Timestamp.from(previousEnd),
                            Timestamp.from(previousEnd),
                            Timestamp.from(previousEnd.plus(turnaroundMinutes, ChronoUnit.MINUTES)),
                            Timestamp.from(previousStart.plus(15, ChronoUnit.MINUTES)))
                    .update();
            return null;
        });
    }

    private void setBattery(UUID vehicleId, int percent) {
        Instant observedAt = Instant.now().minusSeconds(10);
        db.system(() -> {
            jdbc.sql(
                            "INSERT INTO vehicle_telemetry_state (vehicle_id, battery_percent, hub_id, locked, fault_codes, observed_at, received_at)"
                                    + " VALUES (?, ?, ?, false, '{}', ?, ?)")
                    .params(
                            vehicleId,
                            percent,
                            hubId.toString(),
                            Timestamp.from(observedAt),
                            Timestamp.from(observedAt))
                    .update();
            return null;
        });
    }

    private int inOrganizationTransaction(java.util.function.Supplier<Integer> work) {
        return TenantContext.call(
                TenantContext.Scope.of(org.id()), () -> tx.execute(status -> work.get()));
    }

    private UUID vehicleOf(UUID bookingId) {
        return db.system(() ->
                jdbc.sql("SELECT vehicle_id FROM booking WHERE id = ?")
                        .param(bookingId)
                        .query(UUID.class)
                        .single());
    }

    private int countConfirmedOn(UUID vehicleId) {
        return db.system(() ->
                jdbc.sql(
                                "SELECT COUNT(*) FROM booking WHERE organization_id = ? AND vehicle_id = ? AND status = 'CONFIRMED'")
                        .params(org.id(), vehicleId)
                        .query(Integer.class)
                        .single());
    }

    private void awaitLockWaiters(int expected) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(8);
        while (System.nanoTime() < deadline) {
            Integer waiting =
                    jdbc.sql(
                                    "SELECT COUNT(*) FROM pg_stat_activity WHERE datname = current_database() "
                                            + "AND wait_event_type = 'Lock' AND pid <> pg_backend_pid()")
                            .query(Integer.class)
                            .single();
            if (waiting >= expected) {
                return;
            }
            Thread.sleep(10);
        }
        throw new AssertionError("expected " + expected + " PostgreSQL lock waiters");
    }

    private static void await(CountDownLatch latch) {
        try {
            if (!latch.await(10, TimeUnit.SECONDS)) {
                throw new AssertionError("timed out waiting for test release");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AssertionError("interrupted while holding test lock", e);
        }
    }
}
