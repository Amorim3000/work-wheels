package pt.ua.workwheels.prototype;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * THROWAWAY PROTOTYPE (I4 specs, 2026-12-11), not for merge. Replays, statement by statement on
 * the real V1..V9 schema, the lock sequences of WW-35 ticket resolution against (a) WW-28
 * telemetry as planned (vehicle row lock first, then the ticket) and the proposed order (maintenance
 * advisory lock first), and (b) WW-13 allocation with the ticket check after the vehicle rows
 * versus the proposed port that takes the advisory locks first. Every interleaving is forced: the
 * test waits until PostgreSQL reports the blocked backend before taking the next step.
 */
class LockOrderPrototypeIT {
    private static final int VEHICLE_LOCK = 0x57574D56; // PostgresTicketRepository.VEHICLE_LOCK
    private static final String DEADLOCK = "40P01";

    private static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:18-alpine");
    private static final ExecutorService POOL = Executors.newCachedThreadPool();

    private UUID v1;
    private UUID v2;
    private UUID ticket;

    @BeforeAll
    static void start() {
        POSTGRES.start();
        Flyway.configure()
                .dataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())
                .load()
                .migrate();
    }

    @AfterAll
    static void stop() {
        POOL.shutdownNow();
        POSTGRES.stop();
    }

    @BeforeEach
    void fixtures() throws SQLException {
        v1 = UUID.randomUUID();
        v2 = UUID.randomUUID();
        ticket = UUID.randomUUID();
        try (Connection c = connect(true)) {
            for (UUID v : List.of(v1, v2)) {
                exec(c, "insert into vehicle (id, identifier, type, state, version) values ('" + v
                        + "', 'P-" + v + "', 'CAR', 'MAINTENANCE', 0)");
            }
            exec(c, "insert into maintenance_ticket (id, vehicle_id, kind, priority, blocking, fault_category,"
                    + " description, status, assignee_subject, created_at, deadline, created_by) values ('" + ticket
                    + "', '" + v1 + "', 'REPAIR', 'P1', true, 'BRAKES', 'x', 'IN_PROGRESS', 'tech', now(),"
                    + " now() + interval '4 hours', 'system')");
        }
    }

    /** WW-35 resolve, first half: advisory lock, then the ticket row (PostgresTicketRepository.update). */
    private void resolveFirstHalf(Connection resolve, UUID vehicle) throws SQLException {
        advisory(resolve, vehicle);
        exec(resolve, "update maintenance_ticket set status = 'RESOLVED', version = version + 1 where id = '" + ticket + "'");
    }

    /** WW-35 resolve, second half: fleet.releaseFromMaintenance locks the vehicle row (PESSIMISTIC_WRITE). */
    private static String lockVehicle(UUID vehicle) {
        return "select id from vehicle where id = '" + vehicle + "' for update";
    }

    private String insertTicket(UUID vehicle) {
        return "insert into maintenance_ticket (id, vehicle_id, kind, priority, blocking, fault_category, description,"
                + " status, created_at, deadline, created_by) values ('" + UUID.randomUUID() + "', '" + vehicle
                + "', 'REPAIR', 'P1', true, 'BRAKES', 'telemetry', 'OPEN', now(), now() + interval '4 hours', 'telemetry')";
    }

    @RepeatedTest(3)
    void telemetryAsPlannedDeadlocksWithResolution() throws Exception {
        try (Connection resolve = connect(false); Connection telemetry = connect(false)) {
            resolveFirstHalf(resolve, v1);
            exec(telemetry, lockVehicle(v1)); // WW-28 plan: vehicle row first
            Future<?> resolveTail = async(resolve, lockVehicle(v1));
            awaitBlocked(resolve);
            Future<?> telemetryTail = async(telemetry, insertTicket(v1)); // waits on uq_ticket_unresolved
            List<String> failures = outcomes(resolveTail, telemetryTail);
            // PostgreSQL picks the victim. If it is the resolution, its rollback restores the IN_PROGRESS
            // ticket and the telemetry insert then fails on BR6 (23505): both writers lost work.
            assertThat(failures).as("one side is chosen as the deadlock victim").contains(DEADLOCK);
        }
    }

    @RepeatedTest(3)
    void telemetryWithAdvisoryLockFirstSerialisesWithResolution() throws Exception {
        try (Connection resolve = connect(false); Connection telemetry = connect(false)) {
            resolveFirstHalf(resolve, v1);
            Future<?> telemetryAll = async(telemetry, advisorySql(v1), insertTicket(v1), lockVehicle(v1), "commit");
            awaitBlocked(telemetry); // waits on the advisory lock, holds nothing else
            exec(resolve, lockVehicle(v1));
            exec(resolve, "commit");
            telemetryAll.get(20, TimeUnit.SECONDS);
        }
        try (Connection c = connect(true); Statement s = c.createStatement();
                ResultSet r = s.executeQuery("select status from maintenance_ticket where vehicle_id = '" + v1 + "' order by status")) {
            List<String> statuses = new ArrayList<>();
            while (r.next()) statuses.add(r.getString(1));
            assertThat(statuses).containsExactly("OPEN", "RESOLVED"); // BR6 holds: one unresolved ticket
        }
    }

    @RepeatedTest(3)
    void allocationCheckingTicketsAfterVehicleRowsDeadlocksWithResolution() throws Exception {
        try (Connection resolve = connect(false); Connection allocation = connect(false)) {
            resolveFirstHalf(resolve, v1);
            exec(allocation, "select id from vehicle where id in ('" + v1 + "', '" + v2 + "') order by id for update");
            Future<?> resolveTail = async(resolve, lockVehicle(v1));
            awaitBlocked(resolve);
            Future<?> allocationTail = async(allocation, advisorySql(v1)); // ticket guard taken too late
            assertThat(outcomes(resolveTail, allocationTail)).containsExactly(DEADLOCK);
        }
    }

    @RepeatedTest(3)
    void allocationPortTakingAdvisoryLocksFirstSerialisesWithResolution() throws Exception {
        List<UUID> sorted = new ArrayList<>(List.of(v1, v2));
        sorted.sort(null);
        try (Connection resolve = connect(false); Connection allocation = connect(false)) {
            resolveFirstHalf(resolve, v1);
            List<String> steps = new ArrayList<>();
            for (UUID v : sorted) steps.add(advisorySql(v)); // VehicleTicketGuard: advisory locks in id order
            steps.add("select id from vehicle where id in ('" + v1 + "', '" + v2 + "') order by id for update");
            steps.add("select 1 from maintenance_ticket where vehicle_id in ('" + v1 + "', '" + v2 + "') and status <> 'RESOLVED'");
            steps.add("commit");
            Future<?> allocationAll = async(allocation, steps.toArray(String[]::new));
            awaitBlocked(allocation);
            exec(resolve, lockVehicle(v1));
            exec(resolve, "commit");
            allocationAll.get(20, TimeUnit.SECONDS);
        }
    }

    /**
     * ARCH-06: the advisory key is UUID.hashCode(), so two vehicles can share a key. Ordering by id
     * then gives two allocations opposite key orders. new UUID(0, 1) and new UUID(0, 1L << 32) both
     * hash to 1; new UUID(0, 5) hashes to 5 and sorts between them.
     */
    @RepeatedTest(3)
    void batchLockingInIdOrderDeadlocksOnAHashCollision() throws Exception {
        UUID a = new UUID(0, 1), b = new UUID(0, 5), c = new UUID(0, 1L << 32);
        assertThat(a.hashCode()).isEqualTo(c.hashCode());
        assertThat(a.compareTo(b)).isNegative();
        assertThat(b.compareTo(c)).isNegative();
        try (Connection first = connect(false); Connection second = connect(false)) {
            advisory(first, a); // first allocation: {a, b} in id order -> keys 1, 5
            advisory(second, b); // second allocation: {b, c} in id order -> keys 5, 1
            Future<?> firstTail = async(first, advisorySql(b));
            awaitBlocked(first);
            Future<?> secondTail = async(second, advisorySql(c));
            assertThat(outcomes(firstTail, secondTail)).containsExactly(DEADLOCK);
        }
    }

    @RepeatedTest(3)
    void batchLockingInKeyOrderSerialisesDespiteACollision() throws Exception {
        UUID a = new UUID(0, 1), b = new UUID(0, 5), c = new UUID(0, 1L << 32);
        try (Connection first = connect(false); Connection second = connect(false)) {
            advisory(first, a); // keys sorted and de-duplicated: {1, 5} for both
            Future<?> secondAll = async(second, advisorySql(c), advisorySql(b), "commit");
            awaitBlocked(second);
            exec(first, advisorySql(b));
            exec(first, "commit");
            secondAll.get(20, TimeUnit.SECONDS);
        }
    }

    // --- helpers -------------------------------------------------------------------------------

    private static Connection connect(boolean autoCommit) throws SQLException {
        Connection c = DriverManager.getConnection(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        c.setAutoCommit(autoCommit);
        exec(c, "set lock_timeout = '15s'"); // a wrong order never hangs the build
        pidOf(c); // read now: the connection is busy on another thread when we poll it
        return c;
    }

    private static String advisorySql(UUID vehicle) {
        return "select pg_advisory_xact_lock(" + VEHICLE_LOCK + ", " + vehicle.hashCode() + ")";
    }

    private static void advisory(Connection c, UUID vehicle) throws SQLException {
        exec(c, advisorySql(vehicle));
    }

    private static void exec(Connection c, String sql) throws SQLException {
        try (Statement s = c.createStatement()) {
            s.execute(sql);
        }
    }

    private static Future<?> async(Connection c, String... sqls) {
        return POOL.submit(() -> {
            try {
                for (String sql : sqls) exec(c, sql);
            } catch (SQLException e) {
                c.rollback();
                throw e;
            }
            return null;
        });
    }

    /** Waits until the backend of {@code c} is waiting on a heavyweight lock. */
    private static void awaitBlocked(Connection c) throws Exception {
        int pid;
        try (Connection probe = connect(true)) {
            pid = pidOf(c);
            long until = System.nanoTime() + Duration.ofSeconds(10).toNanos();
            while (System.nanoTime() < until) {
                try (PreparedStatement p = probe.prepareStatement(
                        "select wait_event_type from pg_stat_activity where pid = ?")) {
                    p.setInt(1, pid);
                    try (ResultSet r = p.executeQuery()) {
                        if (r.next() && "Lock".equals(r.getString(1))) return;
                    }
                }
                Thread.sleep(20);
            }
        }
        throw new AssertionError("backend " + pid + " never blocked");
    }

    private static final java.util.Map<Connection, Integer> PIDS = new java.util.concurrent.ConcurrentHashMap<>();

    private static int pidOf(Connection c) {
        return PIDS.computeIfAbsent(c, k -> {
            try (Statement s = k.createStatement(); ResultSet r = s.executeQuery("select pg_backend_pid()")) {
                r.next();
                return r.getInt(1);
            } catch (SQLException e) {
                throw new IllegalStateException(e);
            }
        });
    }

    /** SQLStates of the futures that failed, after the others were allowed to finish. */
    private static List<String> outcomes(Future<?>... futures) throws Exception {
        List<String> failed = new ArrayList<>();
        for (Future<?> f : futures) {
            try {
                f.get(30, TimeUnit.SECONDS);
            } catch (ExecutionException e) {
                failed.add(((SQLException) e.getCause()).getSQLState());
            }
        }
        return failed;
    }
}
