package pt.ua.workwheels.booking;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;
import pt.ua.workwheels.booking.application.BookingRefusalException;
import pt.ua.workwheels.booking.application.CreateBooking;
import pt.ua.workwheels.booking.domain.BookingRefusalCode;
import pt.ua.workwheels.fleet.api.FleetApi;
import pt.ua.workwheels.organization.MembershipAdministration;
import pt.ua.workwheels.organization.api.Role;
import pt.ua.workwheels.organization.api.TenantContext;
import pt.ua.workwheels.support.OrganizationFixtures;
import pt.ua.workwheels.support.OrganizationFixtures.Org;
import pt.ua.workwheels.support.PostgresTestConfiguration;
import pt.ua.workwheels.support.TestJwtConfiguration;

/**
 * SLO4 & concurrency verification: 200 concurrent attempts on the last vehicle and on the last
 * department quota slot, asserting zero overlaps and zero quota overruns directly on committed
 * PostgreSQL rows.
 */
@SpringBootTest
@Import({PostgresTestConfiguration.class, TestJwtConfiguration.class})
class BookingConcurrencyIT {
    @Autowired private CreateBooking createBooking;
    @Autowired private MembershipAdministration membershipAdmin;
    @Autowired private FleetApi fleet;
    @Autowired private JdbcClient jdbc;
    @Autowired private TransactionTemplate tx;

    private OrganizationFixtures db;
    private Org org;
    private UUID hubId;

    @BeforeEach
    void setUp() {
        db = new OrganizationFixtures(jdbc, tx);
        org = db.client("SLO4 Org");
        hubId = UUID.randomUUID();
        db.system(() -> {
            jdbc.sql(
                            "INSERT INTO hub (id, organization_id, name, location, latitude, longitude, physical_capacity, version)"
                                    + " VALUES (?, ?, 'SLO4 Hub', 'Aveiro Campus', 40.6300, -8.6500, 10, 0)")
                    .params(hubId, org.id())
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

    @Test
    void slo4LastVehicle200ConcurrentAttemptsProducesAtMostOneBookingAndZeroOverlaps()
            throws Exception {
        fleet.registerIfAbsent(
                "SLO4-V1-" + UUID.randomUUID().toString().substring(0, 8),
                "ELECTRIC_BIKE",
                Map.of("model", "Model X"),
                org.id(),
                hubId);
        // Second active vehicle of another type so effectiveQuota = min(50, 2) = 2 (testing last
        // ELECTRIC_BIKE contention -> OVERLAP, not QUOTA_EXCEEDED).
        fleet.registerIfAbsent(
                "SLO4-C1-" + UUID.randomUUID().toString().substring(0, 8),
                "CARGO_BIKE",
                Map.of("model", "Cargo X"),
                org.id(),
                hubId);
        db.system(() -> {
            jdbc.sql("UPDATE department SET quota = 50 WHERE id = ?")
                    .param(org.defaultDepartment())
                    .update();
            return null;
        });

        int threads = 200;
        List<String> subjects = new ArrayList<>(threads);
        for (int i = 0; i < threads; i++) {
            subjects.add(db.member(org.id(), org.defaultDepartment(), Role.EMPLOYEE));
        }

        Instant start = Instant.now().plusSeconds(7200).truncatedTo(ChronoUnit.MINUTES);
        RaceCounts counts = runRace(subjects, start.toString());

        assertThat(counts.accepted.get()).isEqualTo(1);
        assertThat(counts.unexpected.get())
                .withFailMessage("Unexpected errors: " + counts.firstError.get())
                .isZero();
        assertThat(counts.overlapRefusals.get() + counts.busy.get())
                .withFailMessage(
                        "Expected overlap/busy=199, got overlap=%d, busy=%d, quota=%d, unavailable=%d, unexpected=%d (%s)",
                        counts.overlapRefusals.get(),
                        counts.busy.get(),
                        counts.quotaRefusals.get(),
                        counts.unavailableRefusals.get(),
                        counts.unexpected.get(),
                        counts.firstError.get())
                .isEqualTo(threads - 1);
        assertZeroOverlapsAndZeroQuotaOverruns(1);
    }

    @Test
    void sameIdempotencyKeySixteenConcurrentAttemptsCreatesOneBookingAndEveryCallReplays()
            throws Exception {
        // effectiveQuota = min(configured, allocated vehicles): give every thread a slot so the race
        // reaches the unique index instead of stopping at the quota check.
        for (int i = 0; i < 17; i++) {
            fleet.registerIfAbsent(
                    "SLO4-IDEM" + i + "-" + UUID.randomUUID().toString().substring(0, 8),
                    "ELECTRIC_BIKE",
                    Map.of("model", "Model X"),
                    org.id(),
                    hubId);
        }
        db.system(() -> {
            jdbc.sql("UPDATE department SET quota = 20 WHERE id = ?")
                    .param(org.defaultDepartment())
                    .update();
            return null;
        });

        String subject = db.member(org.id(), org.defaultDepartment(), Role.EMPLOYEE);
        Instant start = Instant.now().plusSeconds(7200).truncatedTo(ChronoUnit.MINUTES);
        String key = "race-idem-" + UUID.randomUUID().toString().substring(0, 8);

        int threads = 16;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch go = new CountDownLatch(1);
        List<Future<?>> futures = new ArrayList<>();
        java.util.Set<UUID> bookingIds = java.util.concurrent.ConcurrentHashMap.newKeySet();
        AtomicInteger accepted = new AtomicInteger();
        AtomicInteger replays = new AtomicInteger();
        java.util.concurrent.atomic.AtomicReference<String> firstError =
                new java.util.concurrent.atomic.AtomicReference<>();
        try {
            for (int i = 0; i < threads; i++) {
                futures.add(
                        pool.submit(
                                () -> {
                                    ready.countDown();
                                    try {
                                        go.await();
                                        CreateBooking.Result result =
                                                TenantContext.call(
                                                        TenantContext.Scope.of(org.id()),
                                                        () ->
                                                                createBooking.create(
                                                                        new CreateBooking.Command(
                                                                                subject,
                                                                                org.id(),
                                                                                hubId,
                                                                                "ELECTRIC_BIKE",
                                                                                start.toString(),
                                                                                60,
                                                                                null,
                                                                                key)));
                                        bookingIds.add(result.booking().id());
                                        if (result.replayed()) {
                                            replays.incrementAndGet();
                                        }
                                        accepted.incrementAndGet();
                                    } catch (Throwable t) {
                                        firstError.compareAndSet(
                                                null,
                                                t.getClass().getName() + ": " + t.getMessage());
                                    }
                                }));
            }
            ready.await(20, TimeUnit.SECONDS);
            go.countDown();
            for (Future<?> f : futures) {
                f.get(30, TimeUnit.SECONDS);
            }
        } finally {
            pool.shutdownNow();
        }

        assertThat(firstError.get()).withFailMessage("Unexpected errors: %s", firstError.get()).isNull();
        assertThat(accepted.get()).isEqualTo(threads);
        assertThat(replays.get()).isEqualTo(threads - 1);
        assertThat(bookingIds).hasSize(1);
        db.system(() -> {
            Integer rows =
                    jdbc.sql(
                                    "SELECT COUNT(*) FROM booking WHERE organization_id = ? AND client_request_id = ?")
                            .params(org.id(), key)
                            .query(Integer.class)
                            .single();
            assertThat(rows).isEqualTo(1);
            return null;
        });
    }

    @Test
    void slo4LastDepartmentQuotaSlot200ConcurrentAttemptsProducesAtMostOneBookingAndZeroOverruns()
            throws Exception {
        // 5 vehicles free, but department quota = 1
        for (int i = 0; i < 5; i++) {
            fleet.registerIfAbsent(
                    "SLO4-Q" + i + "-" + UUID.randomUUID().toString().substring(0, 8),
                    "ELECTRIC_BIKE",
                    Map.of("model", "Model X"),
                    org.id(),
                    hubId);
        }
        db.system(() -> {
            jdbc.sql("UPDATE department SET quota = 1 WHERE id = ?")
                    .param(org.defaultDepartment())
                    .update();
            return null;
        });

        int threads = 200;
        List<String> subjects = new ArrayList<>(threads);
        for (int i = 0; i < threads; i++) {
            subjects.add(db.member(org.id(), org.defaultDepartment(), Role.EMPLOYEE));
        }

        Instant start = Instant.now().plusSeconds(10800).truncatedTo(ChronoUnit.MINUTES);
        RaceCounts counts = runRace(subjects, start.toString());

        assertThat(counts.accepted.get()).isEqualTo(1);
        assertThat(counts.quotaRefusals.get() + counts.busy.get()).isEqualTo(threads - 1);
        assertThat(counts.unexpected.get()).isZero();
        assertZeroOverlapsAndZeroQuotaOverruns(1);
    }

    @Test
    void concurrentBookingAndMembershipTransferPreservesBr19AndZeroDeadlocks() throws Exception {
        fleet.registerIfAbsent(
                "BR19-V-" + UUID.randomUUID().toString().substring(0, 8),
                "ELECTRIC_BIKE",
                Map.of("model", "Model X"),
                org.id(),
                hubId);
        UUID dept2 = db.department(org.id(), "Second Dept");
        db.system(() -> {
            jdbc.sql("UPDATE department SET quota = 10 WHERE id IN (?, ?)")
                    .params(org.defaultDepartment(), dept2)
                    .update();
            return null;
        });
        String subject = db.member(org.id(), org.defaultDepartment(), Role.EMPLOYEE);
        Instant start = Instant.now().plusSeconds(14400).truncatedTo(ChronoUnit.MINUTES);

        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            CountDownLatch ready = new CountDownLatch(2);
            CountDownLatch go = new CountDownLatch(1);
            Future<?> bookFuture =
                    pool.submit(() -> {
                        ready.countDown();
                        go.await(10, TimeUnit.SECONDS);
                        return TenantContext.call(
                                TenantContext.Scope.of(org.id()),
                                () ->
                                        createBooking.create(
                                                new CreateBooking.Command(
                                                        subject,
                                                        org.id(),
                                                        hubId,
                                                        "ELECTRIC_BIKE",
                                                        start.toString(),
                                                        60,
                                                        null,
                                                        "br19-key")));
                    });
            Future<?> moveFuture =
                    pool.submit(() -> {
                        ready.countDown();
                        go.await(10, TimeUnit.SECONDS);
                        return TenantContext.call(
                                TenantContext.Scope.of(org.id()),
                                () ->
                                        membershipAdmin.apply(
                                                "admin",
                                                java.util.EnumSet.of(Role.CLIENT_MANAGER),
                                                org.id(),
                                                subject,
                                                dept2,
                                                java.util.Set.of(Role.EMPLOYEE)));
                    });
            ready.await(10, TimeUnit.SECONDS);
            go.countDown();
            CreateBooking.Result res = (CreateBooking.Result) bookFuture.get(15, TimeUnit.SECONDS);
            moveFuture.get(15, TimeUnit.SECONDS);
            assertThat(res.booking().departmentId()).isIn(org.defaultDepartment(), dept2);
        } finally {
            pool.shutdownNow();
        }
    }

    private RaceCounts runRace(List<String> subjects, String startIso) throws Exception {
        int threads = subjects.size();
        ExecutorService pool = Executors.newFixedThreadPool(32);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch go = new CountDownLatch(1);
        RaceCounts counts = new RaceCounts();
        List<Future<?>> futures = new ArrayList<>(threads);
        try {
            for (int i = 0; i < threads; i++) {
                String sub = subjects.get(i);
                futures.add(
                        pool.submit(() -> {
                            ready.countDown();
                            try {
                                go.await(20, TimeUnit.SECONDS);
                                TenantContext.call(
                                        TenantContext.Scope.of(org.id()),
                                        () ->
                                                createBooking.create(
                                                        new CreateBooking.Command(
                                                                sub,
                                                                org.id(),
                                                                hubId,
                                                                "ELECTRIC_BIKE",
                                                                startIso,
                                                                60,
                                                                null,
                                                                null)));
                                counts.accepted.incrementAndGet();
                            } catch (BookingRefusalException e) {
                                if (e.code() == BookingRefusalCode.QUOTA_EXCEEDED) {
                                    counts.quotaRefusals.incrementAndGet();
                                } else if (e.code() == BookingRefusalCode.OVERLAP) {
                                    counts.overlapRefusals.incrementAndGet();
                                } else if (e.code() == BookingRefusalCode.VEHICLE_UNAVAILABLE) {
                                    counts.unavailableRefusals.incrementAndGet();
                                } else {
                                    counts.firstError.compareAndSet(
                                            null, e.code() + ": " + e.getMessage());
                                    counts.unexpected.incrementAndGet();
                                }
                            } catch (org.springframework.dao.PessimisticLockingFailureException e) {
                                counts.busy.incrementAndGet();
                            } catch (Throwable t) {
                                counts.firstError.compareAndSet(
                                        null, t.getClass().getName() + ": " + t.getMessage());
                                counts.unexpected.incrementAndGet();
                            }
                        }));
            }
            ready.await(20, TimeUnit.SECONDS);
            go.countDown();
            for (Future<?> f : futures) {
                f.get(30, TimeUnit.SECONDS);
            }
            return counts;
        } finally {
            pool.shutdownNow();
        }
    }

    private void assertZeroOverlapsAndZeroQuotaOverruns(int expectedBookings) {
        db.system(() -> {
            Integer total =
                    jdbc.sql(
                                    "SELECT COUNT(*) FROM booking WHERE organization_id = ? AND status = 'CONFIRMED'")
                            .param(org.id())
                            .query(Integer.class)
                            .single();
            Integer overlaps =
                    jdbc.sql(
                                    """
                                    SELECT COUNT(*) FROM booking a
                                    JOIN booking b ON a.vehicle_id = b.vehicle_id AND a.id < b.id
                                    WHERE a.status IN ('CONFIRMED', 'STARTED')
                                      AND b.status IN ('CONFIRMED', 'STARTED')
                                      AND tstzrange(a.start_at, a.blocked_until, '[)') && tstzrange(b.start_at, b.blocked_until, '[)')
                                    """)
                            .query(Integer.class)
                            .single();
            assertThat(total).isEqualTo(expectedBookings);
            assertThat(overlaps).isZero();
            return null;
        });
    }

    private static final class RaceCounts {
        final AtomicInteger accepted = new AtomicInteger();
        final AtomicInteger quotaRefusals = new AtomicInteger();
        final AtomicInteger overlapRefusals = new AtomicInteger();
        final AtomicInteger unavailableRefusals = new AtomicInteger();
        final AtomicInteger busy = new AtomicInteger();
        final AtomicInteger unexpected = new AtomicInteger();
        final java.util.concurrent.atomic.AtomicReference<String> firstError =
                new java.util.concurrent.atomic.AtomicReference<>();
    }
}
