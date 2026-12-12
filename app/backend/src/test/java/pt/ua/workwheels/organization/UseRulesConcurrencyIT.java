package pt.ua.workwheels.organization;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.fail;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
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
import pt.ua.workwheels.organization.api.DepartmentQuota;
import pt.ua.workwheels.organization.api.HubCapacity;
import pt.ua.workwheels.organization.api.TenantContext;
import pt.ua.workwheels.organization.api.TenantContext.Scope;
import pt.ua.workwheels.organization.api.UseRulesApi;
import pt.ua.workwheels.organization.application.HubRuleCapacityService;
import pt.ua.workwheels.organization.application.UseRulesService;
import pt.ua.workwheels.organization.domain.HubCapacityRefusedException;
import pt.ua.workwheels.support.HubFixtures;
import pt.ua.workwheels.support.PostgresTestConfiguration;
import pt.ua.workwheels.support.TestJwtConfiguration;

/**
 * WW-23 concurrency cases of test-design/concurrency-and-isolation.md on real PostgreSQL: one
 * thread and one transaction per party, each with its scope bound before it begins. Forced orders
 * hold the first transaction open after it decided and prove, through {@code pg_stat_activity},
 * that the second waits on a lock; races are released by a barrier and repeated on fresh data.
 * WW-13 allocation and WW-30 booking do not exist yet: they are stood in for by their contracts
 * ({@link HubCapacity#admitAllocation} plus vehicle rows; {@link UseRulesApi#lockQuota}), never
 * claimed as integrated. A deadlock (40P01) fails the run.
 */
@SpringBootTest
@Import({PostgresTestConfiguration.class, TestJwtConfiguration.class})
class UseRulesConcurrencyIT {
    private static final String OK = "OK";

    @Autowired private UseRulesService service;
    @Autowired private UseRulesApi api;
    @Autowired private HubCapacity capacity;
    @Autowired private HubRuleCapacityService ruleCapacity;
    @Autowired private VehicleHubs vehicleHubs;
    @Autowired private JdbcClient jdbc;
    @Autowired private TransactionTemplate tx;
    private HubFixtures fx;
    private ExecutorService pool;

    @BeforeEach
    void setUp() {
        fx = new HubFixtures(jdbc, tx);
        pool = Executors.newFixedThreadPool(8);
    }

    @AfterEach
    void tearDown() {
        pool.shutdownNow();
    }

    // ---- fixtures and harness ------------------------------------------------------------

    private record Org(UUID id, UUID department) {}

    private Org organization(int vehicles, int quota) {
        UUID org = fx.clientOrganization("Concurrency");
        UUID dept = UUID.randomUUID();
        fx.system(() -> {
            service.ensureDefaultRules(org);
            return jdbc.sql(
                            "INSERT INTO department (id, organization_id, name, is_default, quota) VALUES (?, ?, 'Administration', false, ?)")
                    .params(dept, org, quota)
                    .update();
        });
        // A large hub keeps BR23 out of the way, so the allocation stand-in is accepted.
        fx.hub(org, "Spare", 1000);
        fx.vehicles(vehicles, org, null);
        return new Org(org, dept);
    }

    private int storedQuota(UUID department) {
        return fx.system(() ->
                jdbc.sql("SELECT quota FROM department WHERE id = ?")
                        .param(department)
                        .query(Integer.class)
                        .single());
    }

    /** {@code work} in its own transaction under {@code scope}; an exception becomes its name. */
    private String inTransaction(Scope scope, boolean rollback, Supplier<String> work) {
        try {
            return TenantContext.call(
                    scope,
                    () ->
                            tx.execute(status -> {
                                String result = work.get();
                                if (rollback) {
                                    status.setRollbackOnly();
                                }
                                return result;
                            }));
        } catch (PessimisticLockingFailureException e) {
            throw new AssertionError("Deadlock or lock failure: lock order breached (XD-17)", e);
        } catch (HubCapacityRefusedException e) {
            return e.decision().outcome().name();
        } catch (RuntimeException e) {
            return e.getClass().getSimpleName();
        }
    }

    /** Waits until some backend is blocked by the first transaction's backend specifically. */
    private void awaitBlockedBackend(int firstPid) throws InterruptedException {
        Instant deadline = Instant.now().plus(Duration.ofSeconds(5));
        while (Instant.now().isBefore(deadline)) {
            Long waiting =
                    jdbc.sql(
                                    "SELECT count(*) FROM pg_stat_activity WHERE ? = ANY(pg_blocking_pids(pid))")
                            .param(firstPid)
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
     * {@code first} decides in a transaction kept open; {@code second} must then wait on a lock;
     * the first commits (or rolls back), the second finishes.
     */
    private List<String> forced(
            Scope firstScope,
            Supplier<String> first,
            boolean rollbackFirst,
            Scope secondScope,
            Supplier<String> second)
            throws Exception {
        CountDownLatch decided = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        AtomicInteger firstPid = new AtomicInteger();
        Future<String> one =
                pool.submit(() ->
                        inTransaction(
                                firstScope,
                                rollbackFirst,
                                () -> {
                                    String result = first.get();
                                    firstPid.set(
                                            jdbc.sql("SELECT pg_backend_pid()")
                                                    .query(Integer.class)
                                                    .single());
                                    decided.countDown();
                                    try {
                                        assertThat(release.await(10, TimeUnit.SECONDS)).isTrue();
                                    } catch (InterruptedException e) {
                                        Thread.currentThread().interrupt();
                                    }
                                    return result;
                                }));
        assertThat(decided.await(10, TimeUnit.SECONDS)).isTrue();
        Future<String> two = pool.submit(() -> inTransaction(secondScope, false, second));
        awaitBlockedBackend(firstPid.get());
        release.countDown();
        return List.of(one.get(30, TimeUnit.SECONDS), two.get(30, TimeUnit.SECONDS));
    }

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

    /** WW-13's allocation stood in for by its contract: organization FOR UPDATE, then rows. */
    private String allocate(UUID org, int n) {
        CapacityDecision decision = capacity.admitAllocation(org, n);
        fx.vehicles(n, org, null);
        return decision.outcome().name();
    }

    private String quota(UUID department, int value) {
        service.changeQuota(department, BigDecimal.valueOf(value));
        return OK;
    }

    private static String q(DepartmentQuota q) {
        return q.configuredQuota() + "/" + q.allocatedVehicles() + "/" + q.effectiveQuota();
    }

    // ---- C-1 quota change vs the booking quota lock -------------------------------------------

    @Test
    void c1_aQuotaChangeWaitsForABookingHoldingTheDepartmentAndTheBookingReadTheOldQuota()
            throws Exception {
        Org o = organization(5, 3);
        Scope s = Scope.of(o.id());
        List<String> r =
                forced(
                        s,
                        () -> q(api.lockQuota(o.department())),
                        false,
                        s,
                        () -> quota(o.department(), 1));
        assertThat(r).containsExactly("3/5/3", OK);
        assertThat(storedQuota(o.department())).isEqualTo(1);
    }

    @Test
    void c1_aBookingWaitsForAQuotaChangeAndThenCountsTheNewQuota() throws Exception {
        Org o = organization(5, 3);
        Scope s = Scope.of(o.id());
        List<String> r =
                forced(
                        s,
                        () -> quota(o.department(), 1),
                        false,
                        s,
                        () -> q(api.lockQuota(o.department())));
        assertThat(r).containsExactly(OK, "1/5/1");
    }

    @Test
    void c1_aQuotaChangeThatRollsBackLeavesTheBookingTheOldValue() throws Exception {
        Org o = organization(5, 3);
        Scope s = Scope.of(o.id());
        List<String> r =
                forced(
                        s,
                        () -> quota(o.department(), 1),
                        true,
                        s,
                        () -> q(api.lockQuota(o.department())));
        assertThat(r).containsExactly(OK, "3/5/3");
        assertThat(storedQuota(o.department())).isEqualTo(3);
    }

    // ---- C-2 quota change vs allocation (F under the organization lock) -----------------------

    @Test
    void c2_aQuotaChangeWaitsForAnAllocationAndSeesItsCommittedF() throws Exception {
        Org o = organization(10, 0);
        List<String> r =
                forced(
                        Scope.ALL,
                        () -> allocate(o.id(), 5),
                        false,
                        Scope.of(o.id()),
                        () -> quota(o.department(), 15));
        assertThat(r.get(1)).isEqualTo(OK);
        assertThat(storedQuota(o.department())).isEqualTo(15);
    }

    @Test
    void c2_aQuotaChangeAfterARolledBackAllocationIsRefusedAgainstTheOldF() throws Exception {
        Org o = organization(10, 0);
        List<String> r =
                forced(
                        Scope.ALL,
                        () -> allocate(o.id(), 5),
                        true,
                        Scope.of(o.id()),
                        () -> quota(o.department(), 15));
        assertThat(r.get(1)).isEqualTo("QuotaAboveAllocationException");
        assertThat(storedQuota(o.department())).isZero();
    }

    @Test
    void c2_anAllocationWaitsForAnOpenQuotaChange() throws Exception {
        // The quota change holds the organization row FOR SHARE: F cannot move under its check.
        Org o = organization(10, 0);
        List<String> r =
                forced(
                        Scope.of(o.id()),
                        () -> quota(o.department(), 10),
                        false,
                        Scope.ALL,
                        () -> allocate(o.id(), 5));
        assertThat(r).containsExactly(OK, "ACCEPTED");
    }

    // ---- lockQuota vs allocation: F stable for the whole booking transaction -----------------

    @Test
    void anAllocationWaitsForABookingThatLockedTheQuotaSoFCannotChangeUnderIt() throws Exception {
        Org o = organization(4, 4);
        List<String> r =
                forced(
                        Scope.of(o.id()),
                        () -> q(api.lockQuota(o.department())),
                        false,
                        Scope.ALL,
                        () -> allocate(o.id(), 2));
        assertThat(r).containsExactly("4/4/4", "ACCEPTED");
    }

    @Test
    void aBookingWaitsForAnOpenAllocationAndThenSeesTheNewF() throws Exception {
        Org o = organization(4, 4);
        List<String> r =
                forced(
                        Scope.ALL,
                        () -> allocate(o.id(), 2),
                        false,
                        Scope.of(o.id()),
                        () -> q(api.lockQuota(o.department())));
        assertThat(r).containsExactly("ACCEPTED", "4/6/4");
    }

    // ---- C-3 two quota changes; C-4 two rules changes -----------------------------------------

    @Test
    void c3_twoQuotaChangesOnOneDepartmentBothSucceedAndOneWins_thirtyRuns() throws Exception {
        for (int run = 0; run < 30; run++) {
            Org o = organization(3, 0);
            Scope s = Scope.of(o.id());
            List<String> r =
                    race(2, i -> () -> inTransaction(s, false, () -> quota(o.department(), i + 2)));
            assertThat(r).as("run %d", run).containsExactly(OK, OK);
            // A sanity race (no error, no lost row); the lock itself is proven by the forced C-1.
            assertThat(storedQuota(o.department())).isIn(2, 3);
        }
    }

    @Test
    void c4_twoRulesChangesWithTheSameVersionKeepExactlyOne_thirtyRuns() throws Exception {
        for (int run = 0; run < 30; run++) {
            Org o = organization(0, 0);
            Scope s = Scope.of(o.id());
            List<String> r =
                    race(
                            2,
                            i ->
                                    () ->
                                            inTransaction(
                                                    s,
                                                    false,
                                                    () -> {
                                                        service.changeRules(
                                                                o.id(),
                                                                BigDecimal.valueOf(90 - 30L * i),
                                                                BigDecimal.valueOf(20),
                                                                BigDecimal.TEN,
                                                                BigDecimal.valueOf(15),
                                                                0L,
                                                                "t" + i);
                                                        return OK;
                                                    }));
            assertThat(r)
                    .as("run %d", run)
                    .containsExactlyInAnyOrder(OK, "UseRulesVersionConflictException");
            int winner = r.get(0).equals(OK) ? 0 : 1;
            var stored = TenantContext.call(s, () -> api.rulesFor(o.id())).orElseThrow();
            assertThat(stored.version()).isEqualTo(1);
            assertThat(stored.maxDuration().toMinutes()).isEqualTo(90 - 30L * winner);
        }
    }

    // ---- C-9 two deny-list replacements -------------------------------------------------------

    @Test
    void c9_twoRestrictionReplacementsNeverMergeAndNeverFail_fiftyRuns() throws Exception {
        List<Set<String>> sets = List.of(Set.of("CARGO_BIKE"), Set.of("ELECTRIC_BIKE"));
        for (int run = 0; run < 50; run++) {
            Org o = organization(0, 0);
            Scope s = Scope.of(o.id());
            List<String> r =
                    race(
                            2,
                            i ->
                                    () ->
                                            inTransaction(
                                                    s,
                                                    false,
                                                    () -> {
                                                        service.changeRestrictions(
                                                                o.department(), sets.get(i));
                                                        return OK;
                                                    }));
            assertThat(r).as("run %d", run).containsExactly(OK, OK);
            Set<String> stored =
                    new TreeSet<>(
                            TenantContext.call(s, () -> service.vehicleTypes(o.department()))
                                    .restricted());
            assertThat(sets).as("run %d: %s", run, stored).contains(stored);
        }
    }

    // ---- C-5 rule capacity vs placement on the same hub ---------------------------------------

    @Test
    void c5_ruleCapacityAndAPlacementOnTheSameHubSeeEachOther_bothOrders() throws Exception {
        for (boolean ruleFirst : new boolean[] {true, false}) {
            UUID org = fx.clientOrganization("C5");
            UUID north = fx.hub(org, "North", 5);
            fx.hub(org, "Spare", 40);
            fx.vehicles(4, org, north);
            UUID v = fx.vehicle(org, "AVAILABLE", true, null);
            // A refusal propagates out of the transaction (rolled back); the harness labels it.
            Supplier<String> rule =
                    () -> {
                        ruleCapacity.change(north, false, BigDecimal.valueOf(4));
                        return OK;
                    };
            Supplier<String> place =
                    () -> vehicleHubs.placeFromOperatorLocation(v, north).outcome().name();
            List<String> r =
                    ruleFirst
                            ? forced(Scope.of(org), rule, false, Scope.ALL, place)
                            : forced(Scope.ALL, place, false, Scope.of(org), rule);
            if (ruleFirst) {
                assertThat(r).containsExactly(OK, "HUB_FULL");
                assertThat(fx.occupancy(north)).isEqualTo(4);
            } else {
                assertThat(r).containsExactly("PLACED", "BELOW_HUB_OCCUPANCY");
                assertThat(fx.rule(north)).isNull();
            }
            fx.assertInvariants(org);
        }
    }

    private Supplier<String> rule(UUID hub, int value) {
        return () -> {
            ruleCapacity.change(hub, false, BigDecimal.valueOf(value));
            return OK;
        };
    }

    /** Allocation stand-in that only adds the vehicles when admitted (BR23 refusal adds none). */
    private Supplier<String> allocateIfAdmitted(UUID org, int n) {
        return () -> {
            CapacityDecision decision = capacity.admitAllocation(org, n);
            if (decision.accepted()) {
                fx.vehicles(n, org, null);
            }
            return decision.outcome().name();
        };
    }

    @Test
    void c6_ruleDecreasesOnTwoHubsOfOneOrganizationAreSerializedByTheOrganizationRow()
            throws Exception {
        for (boolean northFirst : new boolean[] {true, false}) {
            UUID org = fx.clientOrganization("C6");
            UUID north = fx.hub(org, "North", 50);
            UUID south = fx.hub(org, "South", 40);
            fx.vehicles(60, org, null);
            // Alone: C = 70 or 75, both kept with the margin warning. Together: 55 < F = 60.
            List<String> r =
                    northFirst
                            ? forced(
                                    Scope.of(org),
                                    rule(north, 30),
                                    false,
                                    Scope.of(org),
                                    rule(south, 25))
                            : forced(
                                    Scope.of(org),
                                    rule(south, 25),
                                    false,
                                    Scope.of(org),
                                    rule(north, 30));
            assertThat(r).containsExactly(OK, "BELOW_ALLOCATED_FLEET");
            assertThat(fx.sumEffective(org)).isEqualTo(northFirst ? 70 : 75);
            fx.assertInvariants(org);
        }
    }

    @Test
    void c7_ruleCapacityAndPhysicalCapacityOnOneHubNeverEndInverted_bothOrders() throws Exception {
        for (boolean ruleFirst : new boolean[] {true, false}) {
            UUID org = fx.clientOrganization("C7");
            UUID hub = fx.hub(org, "North", 20);
            Supplier<String> physical =
                    () -> capacity.changePhysicalCapacity(hub, 12).outcome().name();
            List<String> r =
                    ruleFirst
                            ? forced(Scope.of(org), rule(hub, 15), false, Scope.ALL, physical)
                            : forced(Scope.ALL, physical, false, Scope.of(org), rule(hub, 15));
            // Refused by the service with its own outcome, never by the database CHECK (23514).
            if (ruleFirst) {
                assertThat(r).containsExactly(OK, "BELOW_RULE_CAPACITY");
                assertThat(List.of(fx.physical(hub), fx.rule(hub))).containsExactly(20, 15);
            } else {
                assertThat(r).containsExactly("ACCEPTED", "RULE_ABOVE_PHYSICAL");
                assertThat(fx.physical(hub)).isEqualTo(12);
                assertThat(fx.rule(hub)).isNull();
            }
            fx.assertInvariants(org);
        }
    }

    @Test
    void c8_ruleDecreaseAndAnAllocationNeverLeaveFAboveC_bothOrders() throws Exception {
        for (boolean ruleFirst : new boolean[] {true, false}) {
            UUID org = fx.clientOrganization("C8");
            UUID north = fx.hub(org, "North", 50);
            fx.hub(org, "South", 30);
            fx.vehicles(60, org, null);
            // C 80 -> 60 with F 60 is allowed; F 60 -> 70 with C 80 is allowed; both: 60 < 70.
            List<String> r =
                    ruleFirst
                            ? forced(
                                    Scope.of(org),
                                    rule(north, 30),
                                    false,
                                    Scope.ALL,
                                    allocateIfAdmitted(org, 10))
                            : forced(
                                    Scope.ALL,
                                    allocateIfAdmitted(org, 10),
                                    false,
                                    Scope.of(org),
                                    rule(north, 30));
            assertThat(r)
                    .containsExactly(
                            ruleFirst ? OK : "ACCEPTED_WITH_MARGIN_WARNING",
                            "BELOW_ALLOCATED_FLEET");
            fx.assertInvariants(org);
        }
    }

    // ---- C-10 lock-order watch ----------------------------------------------------------------

    /**
     * Mixed load on one organization for 30 s: quota saves, lockQuota holders, rule-capacity
     * changes, allocations and physical changes. Any 40P01 fails (the harness turns it into an
     * AssertionError); the invariants must hold afterwards. Not a proof of deadlock freedom
     * (XD-17).
     */
    @Test
    void c10_mixedLoadOnOneOrganizationNeverDeadlocks() throws Exception {
        Org o = organization(20, 5);
        UUID north = fx.hub(o.id(), "North", 60);
        Scope s = Scope.of(o.id());
        Instant end = Instant.now().plus(Duration.ofSeconds(30));
        List<Future<Integer>> workers = new ArrayList<>();
        for (int w = 0; w < 6; w++) {
            int kind = w;
            workers.add(
                    pool.submit(() -> {
                        int done = 0;
                        java.util.Random random = new java.util.Random(kind);
                        while (Instant.now().isBefore(end)) {
                            String result =
                                    switch (kind) {
                                        case 0 ->
                                                inTransaction(
                                                        s,
                                                        false,
                                                        () ->
                                                                quota(
                                                                        o.department(),
                                                                        random.nextInt(20)));
                                        case 1 ->
                                                inTransaction(
                                                        s,
                                                        false,
                                                        () -> q(api.lockQuota(o.department())));
                                        case 2 ->
                                                inTransaction(
                                                        s,
                                                        false,
                                                        rule(north, 40 + random.nextInt(20)));
                                        case 3 ->
                                                inTransaction(
                                                        Scope.ALL,
                                                        false,
                                                        () ->
                                                                capacity.changePhysicalCapacity(
                                                                                north,
                                                                                60
                                                                                        + random
                                                                                                .nextInt(
                                                                                                        5))
                                                                        .outcome()
                                                                        .name());
                                        case 4 ->
                                                inTransaction(
                                                        Scope.ALL,
                                                        false,
                                                        allocateIfAdmitted(o.id(), 1));
                                        default ->
                                                inTransaction(
                                                        s,
                                                        false,
                                                        () -> {
                                                            api.lockQuota(o.department());
                                                            service.changeRestrictions(
                                                                    o.department(), List.of());
                                                            return OK;
                                                        });
                                    };
                            assertThat(result).as("worker %d", kind).doesNotContain("Exception");
                            done++;
                        }
                        return done;
                    }));
        }
        for (Future<Integer> f : workers) {
            assertThat(f.get(90, TimeUnit.SECONDS)).isPositive();
        }
        fx.assertInvariants(o.id());
    }
}
