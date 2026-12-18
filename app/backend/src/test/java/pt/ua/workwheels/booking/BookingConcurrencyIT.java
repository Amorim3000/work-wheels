package pt.ua.workwheels.booking;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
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
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;
import pt.ua.workwheels.booking.api.QuotaUsageQuery;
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
    @Autowired private QuotaUsageQuery quotaUsage;
    @Autowired private MembershipAdministration membershipAdmin;
    @Autowired private FleetApi fleet;
    @Autowired private JdbcClient jdbc;
    @Autowired private TransactionTemplate tx;
    @Autowired private Environment environment;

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
                                    + " VALUES (?, ?, 'SLO4 Hub', 'Aveiro Campus', 40.6300, -8.6500, 30, 0)")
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
        List<UUID> departments = new ArrayList<>();
        departments.add(org.defaultDepartment());
        for (int d = 1; d < 10; d++) {
            UUID department = db.department(org.id(), "Vehicle race department " + d);
            db.system(() -> {
                jdbc.sql("UPDATE department SET quota = 50 WHERE id = ?")
                        .param(department)
                        .update();
                return null;
            });
            departments.add(department);
        }
        for (int i = 0; i < threads; i++) {
            subjects.add(
                    db.member(org.id(), departments.get(i % departments.size()), Role.EMPLOYEE));
        }

        Instant firstStart = Instant.now().plusSeconds(7200).truncatedTo(ChronoUnit.MINUTES);
        for (int round = 0; round < 50; round++) {
            Instant start = firstStart.plusSeconds(round * 7200L);
            RaceCounts counts = runRace(subjects, start.toString());

            assertThat(counts.accepted.get()).as("round %s", round).isEqualTo(1);
            assertThat(counts.unexpected.get())
                    .as("round %s: %s", round, counts.firstError.get())
                    .isZero();
            assertThat(counts.overlapRefusals.get())
                    .as("round %s", round)
                    .withFailMessage(
                            "Expected 199 business overlap refusals, got overlap=%d, busy=%d, quota=%d, unavailable=%d, unexpected=%d (%s)",
                            counts.overlapRefusals.get(),
                            counts.busy.get(),
                            counts.quotaRefusals.get(),
                            counts.unavailableRefusals.get(),
                            counts.unexpected.get(),
                            counts.firstError.get())
                    .isEqualTo(threads - 1);
            assertCommittedInvariants(round + 1);
        }
    }

    @Test
    void sameIdempotencyKeySixteenConcurrentAttemptsCreatesOneBookingAndEveryCallReplays()
            throws Exception {
        // effectiveQuota = min(configured, allocated vehicles): give every thread a slot so the
        // race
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
                        pool.submit(() -> {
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
                                        null, t.getClass().getName() + ": " + t.getMessage());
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

        assertThat(firstError.get())
                .withFailMessage("Unexpected errors: %s", firstError.get())
                .isNull();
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

        Instant firstStart = Instant.now().plusSeconds(10800).truncatedTo(ChronoUnit.MINUTES);
        for (int round = 0; round < 50; round++) {
            Instant start = firstStart.plusSeconds(round * 7200L);
            RaceCounts counts = runRace(subjects, start.toString());

            assertThat(counts.accepted.get()).as("round %s", round).isEqualTo(1);
            assertThat(counts.quotaRefusals.get()).as("round %s", round).isEqualTo(threads - 1);
            assertThat(counts.unexpected.get())
                    .as("round %s: %s", round, counts.firstError.get())
                    .isZero();
            assertCommittedInvariants(round + 1);
        }
    }

    @Test
    void bookingWinsMembershipTransferInterleavingAndChargesOldDepartmentQuota() throws Exception {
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

        ExecutorService pool = Executors.newFixedThreadPool(3);
        try {
            CountDownLatch rowHeld = new CountDownLatch(1);
            CountDownLatch releaseRow = new CountDownLatch(1);
            Future<?> holder =
                    holdDepartmentRow(pool, org.defaultDepartment(), rowHeld, releaseRow);
            assertThat(rowHeld.await(10, TimeUnit.SECONDS)).isTrue();
            Future<CreateBooking.Result> booking = pool.submit(() -> createFor(subject, start));
            try (Connection observer = openObserverConnection()) {
                assertThat(awaitDatabaseWaiter(observer, "FROM department")).isTrue();
                Future<?> transfer = pool.submit(() -> moveTo(subject, dept2));
                assertThat(awaitDatabaseWaiter(observer, "FROM account")).isTrue();
                releaseRow.countDown();
                CreateBooking.Result result = booking.get(15, TimeUnit.SECONDS);
                transfer.get(15, TimeUnit.SECONDS);
                assertThat(result.booking().departmentId()).isEqualTo(org.defaultDepartment());
                assertThat(quotaAt(start))
                        .containsEntry(org.defaultDepartment(), 1)
                        .doesNotContainKey(dept2);
            } finally {
                releaseRow.countDown();
                holder.get(15, TimeUnit.SECONDS);
            }
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void membershipTransferWinsBookingInterleavingAndChargesNewDepartmentQuota() throws Exception {
        fleet.registerIfAbsent(
                "BR19-V2-" + UUID.randomUUID().toString().substring(0, 8),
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

        ExecutorService pool = Executors.newFixedThreadPool(3);
        try {
            CountDownLatch rowHeld = new CountDownLatch(1);
            CountDownLatch releaseRow = new CountDownLatch(1);
            Future<?> holder = holdMembershipRow(pool, subject, rowHeld, releaseRow);
            assertThat(rowHeld.await(10, TimeUnit.SECONDS)).isTrue();
            Future<?> transfer = pool.submit(() -> moveTo(subject, dept2));
            try (Connection observer = openObserverConnection()) {
                assertThat(awaitDatabaseWaiter(observer, "FROM membership")).isTrue();
                Future<CreateBooking.Result> booking = pool.submit(() -> createFor(subject, start));
                assertThat(awaitDatabaseWaiter(observer, "FROM account")).isTrue();
                releaseRow.countDown();
                transfer.get(15, TimeUnit.SECONDS);
                CreateBooking.Result result = booking.get(15, TimeUnit.SECONDS);
                assertThat(result.booking().departmentId()).isEqualTo(dept2);
                assertThat(quotaAt(start))
                        .containsEntry(dept2, 1)
                        .doesNotContainKey(org.defaultDepartment());
            } finally {
                releaseRow.countDown();
                holder.get(15, TimeUnit.SECONDS);
            }
        } finally {
            pool.shutdownNow();
        }
    }

    private Future<?> holdDepartmentRow(
            ExecutorService pool, UUID department, CountDownLatch held, CountDownLatch release) {
        return pool.submit(() ->
                TenantContext.system(() -> {
                    return tx.execute(status -> {
                        jdbc.sql("SELECT id FROM department WHERE id = ? FOR UPDATE")
                                .param(department)
                                .query(UUID.class)
                                .single();
                        held.countDown();
                        awaitRelease(release);
                        return null;
                    });
                }));
    }

    private Map<UUID, Integer> quotaAt(Instant start) {
        return TenantContext.call(
                TenantContext.Scope.of(org.id()),
                () -> tx.execute(status -> quotaUsage.usageAt(org.id(), start)));
    }

    private Future<?> holdMembershipRow(
            ExecutorService pool, String subject, CountDownLatch held, CountDownLatch release) {
        return pool.submit(() ->
                TenantContext.system(() -> {
                    return tx.execute(status -> {
                        jdbc.sql(
                                        "SELECT subject FROM membership WHERE subject = ? AND organization_id = ? AND role = 'EMPLOYEE' FOR UPDATE")
                                .params(subject, org.id())
                                .query(String.class)
                                .single();
                        held.countDown();
                        awaitRelease(release);
                        return null;
                    });
                }));
    }

    private static void awaitRelease(CountDownLatch release) {
        try {
            if (!release.await(10, TimeUnit.SECONDS)) {
                throw new IllegalStateException("Interleaving lock was not released");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    private CreateBooking.Result createFor(String subject, Instant start) {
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
                                        null)));
    }

    private Object moveTo(String subject, UUID department) {
        return TenantContext.call(
                TenantContext.Scope.of(org.id()),
                () ->
                        membershipAdmin.apply(
                                "admin",
                                java.util.EnumSet.of(Role.CLIENT_MANAGER),
                                org.id(),
                                subject,
                                department,
                                java.util.Set.of(Role.EMPLOYEE)));
    }

    private RaceCounts runRace(List<String> subjects, String startIso) throws Exception {
        int threads = subjects.size();
        // Every participant must reach the start gate. A smaller pool makes the ready latch
        // impossible to satisfy and used to let its timeout expire silently.
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        ExecutorService holderPool = Executors.newSingleThreadExecutor();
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
                                if (!go.await(20, TimeUnit.SECONDS)) {
                                    throw new AssertionError("race start gate timed out");
                                }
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
            assertThat(ready.await(20, TimeUnit.SECONDS))
                    .as("all %s contenders reached the synchronized start gate", threads)
                    .isTrue();
            // The default department row is held until a waiter is seen, so contention is
            // guaranteed and
            // observable. Sampling pg_stat_activity after an unheld start missed waiters when the
            // first
            // transaction committed before the next poll (run 50343064672, round-dependent).
            CountDownLatch rowHeld = new CountDownLatch(1);
            CountDownLatch releaseRow = new CountDownLatch(1);
            Future<?> holder =
                    holdDepartmentRow(holderPool, org.defaultDepartment(), rowHeld, releaseRow);
            try (Connection observer = openObserverConnection()) {
                assertThat(rowHeld.await(10, TimeUnit.SECONDS)).isTrue();
                go.countDown();
                assertThat(awaitDatabaseWaiter(observer, "FROM department"))
                        .as("the synchronized race creates observable PostgreSQL lock contention")
                        .isTrue();
            } finally {
                releaseRow.countDown();
                holder.get(15, TimeUnit.SECONDS);
            }
            for (Future<?> f : futures) {
                f.get(30, TimeUnit.SECONDS);
            }
            return counts;
        } finally {
            pool.shutdownNow();
            holderPool.shutdownNow();
        }
    }

    private Connection openObserverConnection() throws SQLException {
        return DriverManager.getConnection(
                environment.getRequiredProperty("spring.datasource.url"),
                environment.getRequiredProperty("spring.datasource.username"),
                environment.getRequiredProperty("spring.datasource.password"));
    }

    private boolean awaitDatabaseWaiter(Connection observer)
            throws InterruptedException, SQLException {
        return awaitDatabaseWaiter(observer, null);
    }

    private boolean awaitDatabaseWaiter(Connection observer, String queryFragment)
            throws InterruptedException, SQLException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        String sql =
                "SELECT count(*) FROM pg_stat_activity WHERE datname = current_database()"
                        + " AND wait_event_type = 'Lock' AND pid <> pg_backend_pid()"
                        + (queryFragment == null ? "" : " AND query ILIKE ?");
        try (PreparedStatement query = observer.prepareStatement(sql)) {
            if (queryFragment != null) {
                query.setString(1, "%" + queryFragment + "%");
            }
            while (System.nanoTime() < deadline) {
                try (ResultSet result = query.executeQuery()) {
                    if (result.next() && result.getInt(1) > 0) {
                        return true;
                    }
                }
                Thread.sleep(5);
            }
        }
        return false;
    }

    private void assertCommittedInvariants(int expectedBookings) {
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
            Integer quotaOverruns =
                    jdbc.sql(
                                    """
                                    SELECT COUNT(*) FROM (
                                      SELECT boundary.department_id, boundary.start_at, COUNT(*) AS active
                                      FROM booking boundary
                                      JOIN booking active ON active.organization_id = boundary.organization_id
                                        AND active.department_id = boundary.department_id
                                        AND active.status IN ('CONFIRMED', 'STARTED')
                                        AND active.start_at <= boundary.start_at
                                        AND boundary.start_at < active.end_at
                                      WHERE boundary.organization_id = ?
                                        AND boundary.status IN ('CONFIRMED', 'STARTED')
                                      GROUP BY boundary.department_id, boundary.start_at
                                    ) peaks
                                    JOIN department d ON d.id = peaks.department_id
                                    WHERE peaks.active > d.quota
                                    """)
                            .param(org.id())
                            .query(Integer.class)
                            .single();
            assertThat(total).isEqualTo(expectedBookings);
            assertThat(overlaps).isZero();
            assertThat(quotaOverruns).isZero();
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
