package pt.ua.workwheels.hub;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.fail;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.IntFunction;
import java.util.function.Supplier;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;
import pt.ua.workwheels.fleet.api.VehicleHubs;
import pt.ua.workwheels.organization.api.CapacityDecision;
import pt.ua.workwheels.organization.api.HubCapacity;
import pt.ua.workwheels.organization.api.TenantContext;
import pt.ua.workwheels.organization.application.HubService;
import pt.ua.workwheels.support.HubFixtures;
import pt.ua.workwheels.support.PostgresTestConfiguration;
import pt.ua.workwheels.support.TestJwtConfiguration;

/**
 * Concurrency cases C-1..C-10 of test-design/concurrency-and-isolation.md: real parallel
 * transactions on PostgreSQL, each with its own scope bound before it begins. Races are released
 * together by a barrier and repeated on fresh data; forced orders hold the first transaction open
 * after its decision and prove that the second one waits on a lock before reading. Invariants I1–I4
 * are asserted on persisted rows after every run. A deadlock (40P01) fails the test.
 */
@SpringBootTest
@Import({PostgresTestConfiguration.class, TestJwtConfiguration.class})
class HubConcurrencyIT {
    private static final String OK = "OK";
    private static final String WARN = "OK_WARN";

    @Autowired private HubCapacity capacity;
    @Autowired private HubService hubService;
    @Autowired private VehicleHubs vehicleHubs;
    @Autowired private JdbcClient jdbc;
    @Autowired private TransactionTemplate tx;
    private HubFixtures fx;
    private ExecutorService pool;

    @BeforeEach
    void setUp() {
        fx = new HubFixtures(jdbc, tx);
        pool = Executors.newFixedThreadPool(24);
    }

    @AfterEach
    void tearDown() {
        pool.shutdownNow();
    }

    // ---- helpers --------------------------------------------------------------------------

    /** Runs {@code work} in its own operator-scope transaction; returns an outcome label. */
    private String inTransaction(Supplier<String> work) {
        try {
            return TenantContext.system(() -> tx.execute(s -> work.get()));
        } catch (PessimisticLockingFailureException e) {
            throw new AssertionError("Deadlock or lock failure: lock order breached (XD-17)", e);
        } catch (RuntimeException e) {
            return e.getClass().getSimpleName();
        }
    }

    private static String label(CapacityDecision d) {
        return switch (d.outcome()) {
            case ACCEPTED -> OK;
            case ACCEPTED_WITH_MARGIN_WARNING -> WARN;
            default -> d.outcome().name();
        };
    }

    private String place(UUID vehicle, UUID hub) {
        return inTransaction(
                () -> vehicleHubs.placeFromOperatorLocation(vehicle, hub).outcome().name());
    }

    private String changePhysical(UUID hub, int capacity) {
        return inTransaction(() -> label(this.capacity.changePhysicalCapacity(hub, capacity)));
    }

    /** n tasks released together. */
    private List<String> race(int n, IntFunction<Callable<String>> task) throws Exception {
        CyclicBarrier barrier = new CyclicBarrier(n);
        List<Future<String>> futures = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            Callable<String> work = task.apply(i);
            futures.add(
                    pool.submit(() -> {
                        barrier.await(10, TimeUnit.SECONDS);
                        return work.call();
                    }));
        }
        List<String> results = new ArrayList<>();
        for (Future<String> f : futures) {
            results.add(f.get(60, TimeUnit.SECONDS));
        }
        return results;
    }

    private static long count(List<String> results, String label) {
        return results.stream().filter(label::equals).count();
    }

    /** Waits until another backend of this database waits on a lock (forced-order proof). */
    private void awaitBlockedBackend() throws InterruptedException {
        Instant deadline = Instant.now().plus(Duration.ofSeconds(5));
        while (Instant.now().isBefore(deadline)) {
            Long waiting =
                    jdbc.sql(
                                    "SELECT count(*) FROM pg_stat_activity WHERE datname = current_database() AND wait_event_type = 'Lock'")
                            .query(Long.class)
                            .single();
            if (waiting > 0) {
                return;
            }
            Thread.sleep(20);
        }
        fail("The second transaction did not block: the lock is missing");
    }

    /**
     * Forced order: {@code first} runs and decides inside a transaction that stays open; {@code
     * second} must then block on a lock; the first commits, the second finishes.
     */
    private List<String> forced(Supplier<String> first, Supplier<String> second) throws Exception {
        CountDownLatch decided = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        Future<String> one =
                pool.submit(() ->
                        inTransaction(() -> {
                            String result = first.get();
                            decided.countDown();
                            try {
                                assertThat(release.await(10, TimeUnit.SECONDS)).isTrue();
                            } catch (InterruptedException e) {
                                Thread.currentThread().interrupt();
                            }
                            return result;
                        }));
        assertThat(decided.await(10, TimeUnit.SECONDS)).isTrue();
        Future<String> two = pool.submit(() -> inTransaction(second));
        awaitBlockedBackend();
        release.countDown();
        return List.of(one.get(30, TimeUnit.SECONDS), two.get(30, TimeUnit.SECONDS));
    }

    // ---- C-1 last free place (AC6, FR-011, SC-002) -----------------------------------------

    @Test
    void c1_twoPlacementsOnTheLastFreePlace_fiftyRuns() throws Exception {
        for (int run = 0; run < 50; run++) {
            UUID org = fx.clientOrganization("C1");
            UUID north = fx.hub(org, "North", 5);
            fx.hub(org, "Spare", 100); // keeps the fixture within BR23 (I2)
            fx.vehicles(4, org, north);
            List<UUID> v = fx.vehicles(2, org, null);

            List<String> results = race(2, i -> () -> place(v.get(i), north));

            assertThat(count(results, "PLACED")).as("run %d: %s", run, results).isEqualTo(1);
            assertThat(count(results, "HUB_FULL")).as("run %d: %s", run, results).isEqualTo(1);
            assertThat(fx.occupancy(north)).isEqualTo(5);
            UUID loser = results.get(0).equals("HUB_FULL") ? v.get(0) : v.get(1);
            assertThat(fx.currentHub(loser)).isNull();
            fx.assertInvariants(org);
        }
    }

    @Test
    void c1_twentyPlacementsOnOneFreePlaceAndTenOnThree() throws Exception {
        UUID org = fx.clientOrganization("C1-20");
        UUID north = fx.hub(org, "North", 5);
        fx.hub(org, "Spare", 100); // keeps the fixture within BR23 (I2)
        fx.vehicles(4, org, north);
        List<UUID> twenty = fx.vehicles(20, org, null);
        List<String> results = race(20, i -> () -> place(twenty.get(i), north));
        assertThat(count(results, "PLACED")).isEqualTo(1);
        assertThat(count(results, "HUB_FULL")).isEqualTo(19);
        assertThat(fx.occupancy(north)).isEqualTo(5);

        UUID south = fx.hub(org, "South", 30);
        fx.vehicles(27, org, south);
        List<UUID> ten = fx.vehicles(10, org, null);
        results = race(10, i -> () -> place(ten.get(i), south));
        assertThat(count(results, "PLACED")).isEqualTo(3);
        assertThat(count(results, "HUB_FULL")).isEqualTo(7);
        assertThat(fx.occupancy(south)).isEqualTo(30);
        fx.assertInvariants(org);
    }

    @Test
    void c1_forcedOrder_theSecondPlacementWaitsOnTheHubRow() throws Exception {
        UUID org = fx.clientOrganization("C1-forced");
        UUID north = fx.hub(org, "North", 5);
        fx.hub(org, "Spare", 100);
        fx.vehicles(4, org, north);
        List<UUID> v = fx.vehicles(2, org, null);

        List<String> results =
                forced(
                        () ->
                                vehicleHubs
                                        .placeFromOperatorLocation(v.get(0), north)
                                        .outcome()
                                        .name(),
                        () ->
                                vehicleHubs
                                        .placeFromOperatorLocation(v.get(1), north)
                                        .outcome()
                                        .name());

        assertThat(results).containsExactly("PLACED", "HUB_FULL");
        assertThat(fx.occupancy(north)).isEqualTo(5);
    }

    // ---- C-2 two decreases on different hubs of one organization (SC-003) -------------------

    @Test
    void c2_twoDecreasesNeverBreakBr23Together_fiftyRuns() throws Exception {
        for (int run = 0; run < 50; run++) {
            UUID org = fx.clientOrganization("C2");
            UUID north = fx.hub(org, "North", 40);
            UUID south = fx.hub(org, "South", 30);
            fx.vehicles(60, org, null);

            List<String> results =
                    race(
                            2,
                            i ->
                                    () ->
                                            i == 0
                                                    ? changePhysical(north, 30)
                                                    : changePhysical(south, 25));

            assertThat(count(results, WARN)).as("run %d: %s", run, results).isEqualTo(1);
            assertThat(count(results, "BELOW_ALLOCATED_FLEET")).as("run %d", run).isEqualTo(1);
            assertThat(fx.sumEffective(org)).isIn(60L, 65L);
            fx.assertInvariants(org);
        }
    }

    @Test
    void c2_forcedOrderBothWays_theSecondDecreaseWaitsOnTheOrganizationRow() throws Exception {
        for (boolean northFirst : new boolean[] {true, false}) {
            UUID org = fx.clientOrganization("C2-forced");
            UUID north = fx.hub(org, "North", 40);
            UUID south = fx.hub(org, "South", 30);
            fx.vehicles(60, org, null);
            Supplier<String> lowerNorth = () -> label(capacity.changePhysicalCapacity(north, 30));
            Supplier<String> lowerSouth = () -> label(capacity.changePhysicalCapacity(south, 25));

            List<String> results =
                    northFirst ? forced(lowerNorth, lowerSouth) : forced(lowerSouth, lowerNorth);

            assertThat(results).containsExactly(WARN, "BELOW_ALLOCATED_FLEET");
            assertThat(fx.sumEffective(org)).isEqualTo(northFirst ? 60L : 65L);
        }
    }

    // ---- C-3 placement racing a decrease on the same hub ------------------------------------

    @Test
    void c3_placementRacingADecreaseNeverOverfillsTheHub_fiftyRuns() throws Exception {
        for (int run = 0; run < 50; run++) {
            UUID org = fx.clientOrganization("C3");
            UUID north = fx.hub(org, "North", 5);
            fx.hub(org, "Spare", 100);
            fx.vehicles(4, org, north);
            UUID v = fx.vehicle(org, "AVAILABLE", true, null);

            List<String> results =
                    race(2, i -> () -> i == 0 ? place(v, north) : changePhysical(north, 4));

            boolean placed = results.get(0).equals("PLACED");
            assertThat(results)
                    .as("run %d", run)
                    .isIn(
                            List.of("PLACED", "BELOW_HUB_OCCUPANCY"),
                            List.of("HUB_FULL", WARN),
                            List.of("HUB_FULL", OK));
            assertThat(fx.occupancy(north)).isEqualTo(placed ? 5 : 4);
            assertThat(fx.physical(north)).isEqualTo(placed ? 5 : 4);
            fx.assertInvariants(org);
        }
    }

    @Test
    void c3_forcedOrderBothWays() throws Exception {
        for (boolean placeFirst : new boolean[] {true, false}) {
            UUID org = fx.clientOrganization("C3-forced");
            UUID north = fx.hub(org, "North", 5);
            fx.hub(org, "Spare", 100);
            fx.vehicles(4, org, north);
            UUID v = fx.vehicle(org, "AVAILABLE", true, null);
            Supplier<String> placeIt =
                    () -> vehicleHubs.placeFromOperatorLocation(v, north).outcome().name();
            Supplier<String> lower = () -> label(capacity.changePhysicalCapacity(north, 4));

            List<String> results = placeFirst ? forced(placeIt, lower) : forced(lower, placeIt);

            assertThat(results)
                    .containsExactly(
                            placeFirst ? "PLACED" : OK,
                            placeFirst ? "BELOW_HUB_OCCUPANCY" : "HUB_FULL");
            fx.assertInvariants(org);
        }
    }

    // ---- C-4 one vehicle placed at two hubs ------------------------------------------------

    @Test
    void c4_oneVehicleRacingToTwoHubsEndsAtExactlyOne_fiftyRuns() throws Exception {
        for (int run = 0; run < 50; run++) {
            UUID org = fx.clientOrganization("C4");
            UUID north = fx.hub(org, "North", 5);
            UUID south = fx.hub(org, "South", 5);
            UUID v = fx.vehicle(org, "AVAILABLE", true, null);

            List<String> results = race(2, i -> () -> place(v, i == 0 ? north : south));

            assertThat(results)
                    .as("run %d", run)
                    .containsExactlyInAnyOrder("PLACED", "VEHICLE_NOT_PLACEABLE");
            assertThat(fx.occupancy(north) + fx.occupancy(south)).isEqualTo(1);

            // Same hub twice: both succeed, the count rises by exactly one.
            UUID w = fx.vehicle(org, "AVAILABLE", true, null);
            assertThat(race(2, i -> () -> place(w, north))).containsExactly("PLACED", "PLACED");
            assertThat(fx.occupancy(north) + fx.occupancy(south)).isEqualTo(2);
            fx.assertInvariants(org);
        }
    }

    // ---- C-5 registration racing a decrease: C is read under the organization lock ---------

    @Test
    void c5_forcedOrderBothWays_registrationAndDecreaseSeeEachOther() throws Exception {
        for (boolean registerFirst : new boolean[] {true, false}) {
            UUID org = fx.clientOrganization("C5");
            UUID north = fx.hub(org, "North", 60);
            fx.vehicles(60, org, null);
            Supplier<String> register =
                    () ->
                            hubService
                                            .register(
                                                    org.toString(),
                                                    "South",
                                                    "South gate",
                                                    new BigDecimal("40.62"),
                                                    new BigDecimal("-8.66"),
                                                    BigDecimal.TEN)
                                            .decision()
                                            .marginWarning()
                                    ? WARN
                                    : OK;
            Supplier<String> lower = () -> label(capacity.changePhysicalCapacity(north, 55));

            List<String> results =
                    registerFirst ? forced(register, lower) : forced(lower, register);

            if (registerFirst) {
                // If the decrease were refused here, C was read before the lock (stale read).
                assertThat(results).containsExactly(WARN, WARN);
                assertThat(fx.sumEffective(org)).isEqualTo(65);
            } else {
                assertThat(results).containsExactly("BELOW_ALLOCATED_FLEET", WARN);
                assertThat(fx.sumEffective(org)).isEqualTo(70);
            }
            fx.assertInvariants(org);
        }
    }

    // ---- C-6 duplicate name registered twice at the same time -------------------------------

    @Test
    void c6_duplicateNamesAtTheSameTimeStoreOneHub_thirtyRuns() throws Exception {
        for (int run = 0; run < 30; run++) {
            UUID org = fx.clientOrganization("C6");
            List<String> results =
                    race(
                            2,
                            i ->
                                    () ->
                                            inTransaction(() -> {
                                                hubService.register(
                                                        org.toString(),
                                                        i == 0 ? "North" : "north",
                                                        "Gate",
                                                        BigDecimal.ONE,
                                                        BigDecimal.ONE,
                                                        BigDecimal.TEN);
                                                return OK;
                                            }));

            assertThat(results)
                    .as("run %d", run)
                    .containsExactlyInAnyOrder(OK, "HubNameTakenException");
            assertThat(fx.hubCount(org)).isEqualTo(1);
        }
    }

    // ---- C-7 two capacity changes with the same version --------------------------------------

    @Test
    void c7_sameVersionTwiceKeepsOneChange_thirtyRuns() throws Exception {
        for (int run = 0; run < 30; run++) {
            UUID org = fx.clientOrganization("C7");
            UUID north = fx.hub(org, "North", 20);
            long version = fx.version(north);
            int[] values = {22, 30};

            List<String> results =
                    race(
                            2,
                            i ->
                                    () ->
                                            inTransaction(() -> {
                                                hubService.changePhysicalCapacity(
                                                        north,
                                                        BigDecimal.valueOf(values[i]),
                                                        version);
                                                return "OK" + values[i];
                                            }));

            assertThat(count(results, "HubVersionConflictException"))
                    .as("run %d", run)
                    .isEqualTo(1);
            String winner =
                    results.stream().filter(r -> r.startsWith("OK")).findFirst().orElseThrow();
            assertThat(fx.physical(north)).isEqualTo(Integer.parseInt(winner.substring(2)));
            assertThat(fx.version(north)).isEqualTo(version + 1);
        }
    }

    // ---- C-8 rule capacity versus physical capacity (I4) ------------------------------------

    @Test
    void c8_forcedOrderBothWays_ruleAndPhysicalNeverCross() throws Exception {
        for (boolean ruleFirst : new boolean[] {true, false}) {
            UUID org = fx.clientOrganization("C8");
            UUID north = fx.hub(org, "North", 20);
            Supplier<String> rule = () -> label(capacity.changeRuleCapacity(north, 15));
            Supplier<String> physical = () -> label(capacity.changePhysicalCapacity(north, 12));

            List<String> results = ruleFirst ? forced(rule, physical) : forced(physical, rule);

            assertThat(results)
                    .containsExactly(OK, ruleFirst ? "BELOW_RULE_CAPACITY" : "RULE_ABOVE_PHYSICAL");
            assertThat(fx.physical(north)).isEqualTo(ruleFirst ? 20 : 12);
            assertThat(fx.rule(north)).isEqualTo(ruleFirst ? 15 : null);
            fx.assertInvariants(org);
        }
    }

    // ---- C-9 allocation admission racing a decrease (contract level) ------------------------

    @Test
    void c9_forcedOrderBothWays_allocationAndDecreaseKeepFBelowC() throws Exception {
        for (boolean allocateFirst : new boolean[] {true, false}) {
            UUID org = fx.clientOrganization("C9");
            UUID north = fx.hub(org, "North", 50);
            fx.hub(org, "South", 30);
            fx.vehicles(60, org, null);
            List<UUID> pool10 = fx.vehicles(10, null, null);
            Supplier<String> allocate =
                    () -> {
                        CapacityDecision d = capacity.admitAllocation(org, 10);
                        if (d.accepted()) {
                            jdbc.sql(
                                            "UPDATE vehicle SET organization_id = ? WHERE id IN (:ids)"
                                                    .replace(":ids", "?,?,?,?,?,?,?,?,?,?"))
                                    .params(prepend(org, pool10))
                                    .update();
                        }
                        return label(d);
                    };
            Supplier<String> lower = () -> label(capacity.changePhysicalCapacity(north, 30));

            List<String> results =
                    allocateFirst ? forced(allocate, lower) : forced(lower, allocate);

            // Allocate first: F 70 <= C 80 (warning), then C 60 < 70 refused. Lower first: C 60 = F
            // 60
            // (warning), then F 70 > 60 refused.
            assertThat(results).containsExactly(WARN, "BELOW_ALLOCATED_FLEET");
            fx.assertInvariants(org);
        }
    }

    private static Object[] prepend(Object first, List<UUID> rest) {
        List<Object> all = new ArrayList<>();
        all.add(first);
        all.addAll(rest);
        return all.toArray();
    }

    // ---- C-10 lock-order watch -------------------------------------------------------------

    @Test
    void c10_mixedLoadForThirtySecondsHasNoDeadlockAndKeepsTheInvariants() throws Exception {
        UUID org = fx.clientOrganization("C10");
        List<UUID> hubs =
                new ArrayList<>(
                        List.of(
                                fx.hub(org, "H1", 30),
                                fx.hub(org, "H2", 30),
                                fx.hub(org, "H3", 30)));
        List<UUID> vehicles =
                Collections.synchronizedList(new ArrayList<>(fx.vehicles(60, org, null)));
        Instant end = Instant.now().plusSeconds(30);
        List<Future<?>> workers = new ArrayList<>();
        for (int w = 0; w < 8; w++) {
            int seed = w;
            workers.add(
                    pool.submit(() -> {
                        Random rnd = new Random(seed);
                        int n = 0;
                        while (Instant.now().isBefore(end)) {
                            UUID hub = hubs.get(rnd.nextInt(hubs.size()));
                            switch (rnd.nextInt(4)) {
                                case 0 -> place(vehicles.get(rnd.nextInt(vehicles.size())), hub);
                                case 1 -> changePhysical(hub, 15 + rnd.nextInt(30));
                                case 2 ->
                                        inTransaction(() ->
                                                label(
                                                        capacity.changeRuleCapacity(
                                                                hub,
                                                                rnd.nextBoolean()
                                                                        ? null
                                                                        : 10 + rnd.nextInt(20))));
                                default ->
                                        inTransaction(() -> {
                                            hubService.register(
                                                    org.toString(),
                                                    "R" + seed + "-" + System.nanoTime(),
                                                    "Gate",
                                                    BigDecimal.ONE,
                                                    BigDecimal.ONE,
                                                    BigDecimal.ONE);
                                            return OK;
                                        });
                            }
                            n++;
                        }
                        return n;
                    }));
        }
        for (Future<?> w : workers) {
            w.get(90, TimeUnit.SECONDS); // a deadlock surfaces here as an AssertionError
        }
        fx.assertInvariants(org);
    }

    /**
     * The caller may have read the vehicle before placing it (telemetry reads, then moves). The
     * locked read must come from the row, not from the persistence context.
     */
    @Test
    void placementAfterAReadInTheSameTransactionSeesTheCommittedVehicle() throws Exception {
        UUID organization = fx.clientOrganization("Stale");
        UUID hub = fx.hub(organization, "Main", 3);
        UUID vehicle = fx.vehicle(organization, "AVAILABLE", true, null);

        String outcome =
                inTransaction(() -> {
                    vehicleHubs.placement(vehicle).orElseThrow();
                    try {
                        pool.submit(() ->
                                        fx.system(() ->
                                                jdbc.sql(
                                                                "UPDATE vehicle SET version = version + 1 WHERE id = ?")
                                                        .param(vehicle)
                                                        .update()))
                                .get(10, TimeUnit.SECONDS);
                    } catch (Exception e) {
                        throw new AssertionError(e);
                    }
                    return vehicleHubs.placeFromOperatorLocation(vehicle, hub).outcome().name();
                });

        assertThat(outcome).isEqualTo("PLACED");
    }
}
