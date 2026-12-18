package pt.ua.workwheels.booking;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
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
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;
import pt.ua.workwheels.booking.application.BookingRefusalException;
import pt.ua.workwheels.booking.application.CreateBooking;
import pt.ua.workwheels.booking.domain.BookingRefusalCode;
import pt.ua.workwheels.fleet.api.FleetApi;
import pt.ua.workwheels.organization.api.Role;
import pt.ua.workwheels.organization.api.TenantContext;
import pt.ua.workwheels.support.OrganizationFixtures;
import pt.ua.workwheels.support.OrganizationFixtures.Org;
import pt.ua.workwheels.support.PostgresTestConfiguration;
import pt.ua.workwheels.support.TestJwtConfiguration;

/** Deterministic last-slot race and a reusable negative-control oracle for quota locking. */
@SpringBootTest
@org.springframework.context.annotation.Import({
    PostgresTestConfiguration.class,
    TestJwtConfiguration.class
})
class BookingQuotaNegativeControlIT {
    private static final long TEST_LOCK_KEY = 30_512_030L;

    @Autowired private CreateBooking createBooking;
    @Autowired private FleetApi fleet;
    @Autowired private JdbcClient jdbc;
    @Autowired private TransactionTemplate tx;
    @Autowired private DataSource dataSource;
    @Autowired private Environment environment;

    private OrganizationFixtures db;
    private Org org;
    private UUID hubId;

    @BeforeEach
    void setUp() {
        db = new OrganizationFixtures(jdbc, tx);
        org = db.client("Quota negative control");
        hubId = UUID.randomUUID();
        db.system(() -> {
            jdbc.sql(
                            "INSERT INTO hub (id, organization_id, name, location, latitude, longitude, physical_capacity, version)"
                                    + " VALUES (?, ?, 'Negative Control Hub', 'Aveiro', 40.63, -8.65, 10, 0)")
                    .params(hubId, org.id())
                    .update();
            jdbc.sql("UPDATE department SET quota = 1 WHERE id = ?")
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
        for (int i = 0; i < 2; i++) {
            fleet.registerIfAbsent(
                    "NC-" + UUID.randomUUID().toString().substring(0, 8),
                    "ELECTRIC_BIKE",
                    Map.of("model", "Synthetic test vehicle"),
                    org.id(),
                    hubId);
        }
    }

    @Test
    void quotaLockPreventsDeterministicallyForcedDoubleAdmission() throws Exception {
        installInsertBarrier();
        List<String> subjects =
                List.of(
                        db.member(org.id(), org.defaultDepartment(), Role.EMPLOYEE),
                        db.member(org.id(), org.defaultDepartment(), Role.EMPLOYEE));
        Instant start = Instant.now().plus(3, ChronoUnit.HOURS).truncatedTo(ChronoUnit.MINUTES);
        ExecutorService workers = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch go = new CountDownLatch(1);
        AtomicInteger accepted = new AtomicInteger();
        AtomicInteger quotaRefused = new AtomicInteger();
        AtomicInteger unexpected = new AtomicInteger();
        List<Future<?>> requests = new ArrayList<>();

        try (Connection blocker = dataSource.getConnection()) {
            try (Statement statement = blocker.createStatement()) {
                statement.execute("SELECT pg_advisory_lock(0, " + TEST_LOCK_KEY + ")");
            }
            for (int i = 0; i < subjects.size(); i++) {
                String subject = subjects.get(i);
                String key = "quota-negative-control-" + i;
                requests.add(
                        workers.submit(() -> {
                            ready.countDown();
                            if (!go.await(10, TimeUnit.SECONDS)) {
                                throw new AssertionError("race release timed out");
                            }
                            try {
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
                                accepted.incrementAndGet();
                            } catch (BookingRefusalException refused) {
                                if (refused.code() == BookingRefusalCode.QUOTA_EXCEEDED) {
                                    quotaRefused.incrementAndGet();
                                } else {
                                    unexpected.incrementAndGet();
                                }
                            }
                            return null;
                        }));
            }
            assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
            go.countDown();
            awaitDatabaseWaiters(2);

            try (Statement statement = blocker.createStatement()) {
                statement.execute("SELECT pg_advisory_unlock(0, " + TEST_LOCK_KEY + ")");
            }
            for (Future<?> request : requests) {
                request.get(15, TimeUnit.SECONDS);
            }
        } finally {
            go.countDown();
            workers.shutdownNow();
            dropInsertBarrier();
        }

        Integer committed =
                db.system(() ->
                        jdbc.sql(
                                        "SELECT count(*) FROM booking WHERE organization_id = ? AND start_at = ?")
                                .params(org.id(), Timestamp.from(start))
                                .query(Integer.class)
                                .single());
        assertThat(accepted.get()).isEqualTo(1);
        assertThat(quotaRefused.get()).isEqualTo(1);
        assertThat(unexpected.get()).isZero();
        assertThat(committed).isEqualTo(1);
    }

    private void installInsertBarrier() {
        try (Connection owner = ownerConnection();
                Statement statement = owner.createStatement()) {
            statement.execute("DROP TRIGGER IF EXISTS ww30_quota_negative_control ON booking");
            statement.execute("DROP FUNCTION IF EXISTS ww30_quota_negative_control()");
            statement.execute(
                    "CREATE FUNCTION ww30_quota_negative_control() RETURNS trigger LANGUAGE plpgsql AS $$ "
                            + "BEGIN PERFORM pg_advisory_xact_lock(0, "
                            + TEST_LOCK_KEY
                            + "); RETURN NEW; END $$");
            statement.execute(
                    "CREATE TRIGGER ww30_quota_negative_control BEFORE INSERT ON booking "
                            + "FOR EACH ROW EXECUTE FUNCTION ww30_quota_negative_control()");
        } catch (SQLException e) {
            throw new IllegalStateException("Could not install deterministic insert barrier", e);
        }
    }

    private void dropInsertBarrier() {
        try (Connection owner = ownerConnection();
                Statement statement = owner.createStatement()) {
            statement.execute("DROP TRIGGER IF EXISTS ww30_quota_negative_control ON booking");
            statement.execute("DROP FUNCTION IF EXISTS ww30_quota_negative_control()");
        } catch (SQLException e) {
            throw new IllegalStateException("Could not remove deterministic insert barrier", e);
        }
    }

    private Connection ownerConnection() throws SQLException {
        return DriverManager.getConnection(
                environment.getRequiredProperty("spring.datasource.url"),
                environment.getRequiredProperty("spring.flyway.user"),
                environment.getRequiredProperty("spring.flyway.password"));
    }

    private void awaitDatabaseWaiters(int expected) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (System.nanoTime() < deadline) {
            Integer waiting =
                    jdbc.sql(
                                    "SELECT count(*) FROM pg_stat_activity WHERE datname = current_database() "
                                            + "AND wait_event_type = 'Lock' AND pid <> pg_backend_pid()")
                            .query(Integer.class)
                            .single();
            if (waiting >= expected) {
                return;
            }
            Thread.sleep(10);
        }
        throw new AssertionError("negative-control race did not force both contenders to wait");
    }
}
