package pt.ua.workwheels.fleet;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import com.jayway.jsonpath.JsonPath;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.mock.web.MockHttpServletResponse;
import pt.ua.workwheels.fleet.api.PlacementResult;
import pt.ua.workwheels.fleet.api.VehicleHubs;
import pt.ua.workwheels.fleet.api.VehicleLifecycleChange;
import pt.ua.workwheels.fleet.application.VehicleAllocationService;
import pt.ua.workwheels.maintenance.application.OpenTicketCommand;
import pt.ua.workwheels.maintenance.application.TicketService;
import pt.ua.workwheels.organization.api.TenantContext;
import pt.ua.workwheels.organization.api.TenantContext.Scope;
import pt.ua.workwheels.support.AllocationITSupport;
import pt.ua.workwheels.support.FleetTestConfiguration;
import pt.ua.workwheels.support.LifecycleITSupport;
import pt.ua.workwheels.support.PostgresTestConfiguration;
import pt.ua.workwheels.support.TestJwtConfiguration;

/**
 * WW-13 races on real PostgreSQL (test design C-1 to C-7, plus lock-key collisions). A forced race
 * runs one side inside a transaction that is held open, observes the other side waiting for it and
 * then commits; the holder runs the production operation, not a copy of its SQL.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({
    PostgresTestConfiguration.class,
    TestJwtConfiguration.class,
    FleetTestConfiguration.class,
    LifecycleITSupport.Consumer.class
})
class VehicleAllocationConcurrencyIT extends AllocationITSupport {
    private static final int VEHICLE_LOCK = 0x57574D56;

    @Autowired private VehicleAllocationService allocation;
    @Autowired private TicketService ticketService;
    @Autowired private VehicleHubs vehicleHubs;

    @Test
    void twoOrganizationsSharingTheSupplyNeverGetTheSameVehicle() throws Exception {
        for (int run = 0; run < 25; run++) {
            UUID acme = client(80);
            UUID beta = client(80);
            pool(10);

            List<MockHttpServletResponse> responses =
                    together(List.of(() -> allocate(acme, 6), () -> allocate(beta, 6)));

            assertThat(responses)
                    .extracting(MockHttpServletResponse::getStatus)
                    .containsExactlyInAnyOrder(200, 409);
            MockHttpServletResponse refused =
                    responses.stream().filter(r -> r.getStatus() == 409).findFirst().orElseThrow();
            assertThat(read(refused, "$.available")).isEqualTo("4");
            assertThat(List.of(countOf(acme), countOf(beta))).containsExactlyInAnyOrder(6L, 0L);
            assertThat(eligible()).isEqualTo(4);
            drainThePool();
        }
    }

    @Test
    void manyOrganizationsAreServedUntilFewerThanTheyAskRemain() throws Exception {
        for (int run = 0; run < 10; run++) {
            pool(10);
            List<UUID> organizations = new ArrayList<>();
            List<Call> calls = new ArrayList<>();
            for (int i = 0; i < 5; i++) {
                UUID organization = client(80);
                organizations.add(organization);
                calls.add(() -> allocate(organization, 3));
            }

            List<MockHttpServletResponse> responses = together(calls);

            assertThat(responses.stream().filter(r -> r.getStatus() == 200)).hasSize(3);
            for (MockHttpServletResponse r : responses) {
                if (r.getStatus() != 200) {
                    assertThat(read(r, "$.available")).isEqualTo("1");
                }
            }
            assertThat(organizations.stream().mapToLong(this::countOf).sum()).isEqualTo(9);
            drainThePool();
        }
    }

    /** C-3: F is read under the organization lock, so BR23 holds for both together. */
    @Test
    void twoAllocationsForOneOrganizationSerializeAndKeepBr23() throws Exception {
        UUID organization = client(80);
        allocatedAlready(organization, 50);
        pool(40);

        MockHttpServletResponse second =
                whileHolding(
                        () -> allocation.allocate(organization, 20, null, "first"),
                        () -> allocate(organization, 20));

        assertThat(second.getStatus()).as(second.getContentAsString()).isEqualTo(409);
        assertThat(read(second, "$.code")).isEqualTo("HUB_CAPACITY_BELOW_FLEET");
        assertThat(read(second, "$.allocatedVehicles")).isEqualTo("70");
        assertThat(countOf(organization)).isEqualTo(70);
    }

    /** C-4, both orders: an allocation and a capacity reduction cannot break BR23 together. */
    @Test
    void anAllocationAndACapacityReductionSerializeOnTheOrganization() throws Exception {
        UUID organization = client(0);
        UUID north = fixtures().hub(organization, "North", 50);
        fixtures().hub(organization, "South", 30);
        allocatedAlready(organization, 60);
        pool(20);
        String reduce = "{\"physicalCapacity\":30,\"version\":0}";

        MockHttpServletResponse reduction =
                whileHolding(
                        () -> allocation.allocate(organization, 10, null, "first"),
                        () -> send(put("/api/v1/hubs/" + north + "/capacity"), fleet, reduce));

        assertThat(reduction.getStatus()).as(reduction.getContentAsString()).isEqualTo(409);
        assertThat(read(reduction, "$.code")).isEqualTo("HUB_CAPACITY_BELOW_FLEET");
        assertThat(fixtures().physical(north)).isEqualTo(50);
        fixtures().assertInvariants(organization);

        UUID other = client(0);
        UUID hub = fixtures().hub(other, "North", 50);
        fixtures().hub(other, "South", 30);
        allocatedAlready(other, 60);
        MockHttpServletResponse allocationAfter =
                whileHolding(
                        () ->
                                holder.queryForList(
                                        "WITH o AS (SELECT id FROM organization WHERE id = ? FOR UPDATE)"
                                                + " UPDATE hub SET physical_capacity = 30 WHERE id = ? AND EXISTS (SELECT 1 FROM o) RETURNING id",
                                        other,
                                        hub),
                        () -> allocate(other, 10));
        assertThat(read(allocationAfter, "$.code")).isEqualTo("HUB_CAPACITY_BELOW_FLEET");
        fixtures().assertInvariants(other);
    }

    /** C-5: vehicles another allocation holds are waited for, not reported as missing. */
    @Test
    void anAllocationWaitsForVehiclesHeldByAnotherAndTakesTheRest() throws Exception {
        UUID acme = client(80);
        UUID beta = client(80);
        List<UUID> pool = pool(10);

        MockHttpServletResponse second =
                whileHolding(
                        () -> allocation.allocate(acme, 6, null, "first"), () -> allocate(beta, 4));

        assertThat(second.getStatus()).as(second.getContentAsString()).isEqualTo(200);
        assertThat(countOf(acme)).isEqualTo(6);
        assertThat(ids(second)).hasSize(4).isSubsetOf(pool);
        assertThat(eligible()).isZero();
    }

    @Test
    void anAllocationThatRollsBackLeavesItsVehiclesToTheWaitingOne() throws Exception {
        UUID acme = client(80);
        UUID beta = client(80);
        List<UUID> pool = pool(10);

        MockHttpServletResponse second =
                whileHolding(
                        () -> {
                            allocation.allocate(acme, 6, null, "first");
                            // Joins the holder's transaction and dooms it.
                            transaction.executeWithoutResult(status -> status.setRollbackOnly());
                        },
                        () -> allocate(beta, 4));

        assertThat(second.getStatus()).as(second.getContentAsString()).isEqualTo(200);
        assertThat(countOf(acme)).isZero();
        assertThat(ids(second)).containsExactlyElementsOf(inLockOrder(pool).subList(0, 4));
    }

    /** No SKIP LOCKED: a busy vehicle is waited for and judged on what it became. */
    @Test
    void aVehicleChangingStateIsWaitedForAndCountedAsItEndsUp() throws Exception {
        UUID organization = client(80);
        List<UUID> pool = pool(2);

        MockHttpServletResponse response =
                whileHolding(
                        () ->
                                holder.update(
                                        "UPDATE vehicle SET state = 'MAINTENANCE', version = version + 1 WHERE id = ?",
                                        pool.getFirst()),
                        () -> allocate(organization, 2));

        assertThat(read(response, "$.code")).isEqualTo("INSUFFICIENT_VEHICLES");
        assertThat(read(response, "$.available")).isEqualTo("1");
        assertThat(countOf(organization)).isZero();
    }

    /** C-6: an edit that read the vehicle before the allocation cannot put it back in the pool. */
    @Test
    void anEditThatOverlapsTheAllocationConflictsAndKeepsTheOrganization() throws Exception {
        UUID organization = client(80);
        UUID id = register();
        String edit = "{\"type\":\"ELECTRIC_BIKE\",\"attributes\":{\"model\":\"N\"},\"version\":0}";

        MockHttpServletResponse response =
                whileHolding(
                        () -> allocation.allocate(organization, 1, null, "first"),
                        () -> send(put("/api/v1/vehicles/" + id), fleet, edit));

        assertThat(response.getStatus()).as(response.getContentAsString()).isEqualTo(409);
        assertThat(read(response, "$.code")).isEqualTo("VEHICLE_VERSION_CONFLICT");
        assertThat(stored(id)).contains(organization.toString());
    }

    /** C-7, allocation first: the open waits and the ticket carries the new organization. */
    @Test
    void aTicketOpenedDuringAnAllocationCarriesTheNewOrganization() throws Exception {
        UUID organization = client(80);
        UUID id = pool(1).getFirst();

        MockHttpServletResponse response =
                whileHolding(
                        () -> allocation.allocate(organization, 1, null, "first"),
                        () -> openBlockingTicket(id));

        assertThat(response.getStatus()).as(response.getContentAsString()).isEqualTo(201);
        assertThat(
                        jdbc().sql(
                                        "SELECT organization_id FROM maintenance_ticket WHERE vehicle_id = ?")
                                .param(id)
                                .query(UUID.class)
                                .single())
                .isEqualTo(organization);
        assertThat(stored(id)).startsWith("MAINTENANCE/true/" + organization);
    }

    /** C-7, ticket first: the allocation waits and then does not take the vehicle. */
    @Test
    void anAllocationWaitsForATicketBeingOpenedAndLeavesThatVehicle() throws Exception {
        UUID organization = client(80);
        List<UUID> pool = pool(3);
        UUID ticketed = pool.get(1);

        MockHttpServletResponse response =
                whileHolding(
                        () ->
                                ticketService.open(
                                        new OpenTicketCommand(
                                                ticketed,
                                                "REPAIR",
                                                "P3",
                                                false,
                                                "BRAKES",
                                                "Synthetic",
                                                "ines.duarte")),
                        () -> allocate(organization, 3));

        assertThat(read(response, "$.code")).isEqualTo("INSUFFICIENT_VEHICLES");
        assertThat(read(response, "$.available")).isEqualTo("2");
        assertThat(countOf(organization)).isZero();
    }

    /**
     * The first vehicle by id has the higher lock key, and a ticket for it is being opened: not yet
     * committed, so both allocations still see it as a candidate and only learn of the ticket under
     * its lock. In key order the small allocation takes the other vehicle; the large one waits and
     * then finds too few. Choosing candidates in id order would make each of the two hold the lock
     * the other needs (XD-17).
     */
    @Test
    void allocationsThatHaveToLookFurtherDoNotDeadlock() throws Exception {
        for (int run = 0; run < 5; run++) {
            int low = 1_000 + run * 10;
            UUID ticketed = fixtureVehicle(new UUID(0x10L + run, (0x10L + run) ^ (low + 1)));
            UUID free = fixtureVehicle(new UUID(0x1000L + run, (0x1000L + run) ^ low));
            assertThat(free.hashCode()).isLessThan(ticketed.hashCode());
            UUID small = client(80);
            UUID large = client(80);

            List<MockHttpServletResponse> responses =
                    whileHolding(
                            () -> {
                                holder.queryForObject(
                                        "select count(*) from (select pg_advisory_xact_lock(?, ?)) as held",
                                        Long.class,
                                        VEHICLE_LOCK,
                                        ticketed.hashCode());
                                insertOpenTicket(holder::update, ticketed);
                            },
                            List.of(() -> allocate(small, 1), () -> allocate(large, 2)),
                            1);

            assertThat(responses)
                    .extracting(MockHttpServletResponse::getStatus)
                    .containsExactly(200, 409);
            assertThat(countOf(small)).isEqualTo(1);
            assertThat(countOf(large)).isZero();
            drainThePool();
        }
    }

    /**
     * Vehicles that already have an unresolved ticket are left out before anything is locked: each
     * lock takes a slot of PostgreSQL's shared lock table until the transaction ends, so a pool with
     * many ticketed vehicles must not grow the number of locks.
     */
    @Test
    void vehiclesAlreadyTicketedAreNotLocked() {
        UUID organization = client(80);
        List<UUID> pool = inLockOrder(pool(4));
        pool.subList(0, 3).forEach(id -> insertOpenTicket(jdbcUpdate(), id));

        Long locks =
                TenantContext.call(
                        Scope.ALL,
                        () ->
                                transaction.execute(status -> {
                                    allocation.allocate(organization, 1, null, "first");
                                    return holder.queryForObject(
                                            "select count(*) from pg_locks where locktype = 'advisory' and pid = pg_backend_pid()",
                                            Long.class);
                                }));

        assertThat(locks).isEqualTo(1);
        assertThat(countOf(organization)).isEqualTo(1);
    }

    @Test
    void vehiclesSharingALockKeyAreAllocatedOnce() throws Exception {
        for (int run = 0; run < 10; run++) {
            // Both ids fold to the same 32-bit hash.
            long a = 0x7000L + run * 4L;
            UUID first = fixtureVehicle(new UUID(a, a ^ 42));
            UUID second = fixtureVehicle(new UUID(a + 1, (a + 1) ^ 42));
            assertThat(first.hashCode()).isEqualTo(second.hashCode());
            UUID acme = client(80);
            UUID beta = client(80);

            List<MockHttpServletResponse> responses =
                    together(List.of(() -> allocate(acme, 1), () -> allocate(beta, 1)));

            assertThat(responses)
                    .extracting(MockHttpServletResponse::getStatus)
                    .containsExactly(200, 200);
            assertThat(List.of(countOf(acme), countOf(beta))).containsExactly(1L, 1L);
            drainThePool();
        }
    }

    /** The allocation holds no lock of a ticketed vehicle, so its resolution does not wait. */
    @Test
    void aTicketOfAVehicleLeftOutCanBeResolvedWhileTheAllocationRuns() throws Exception {
        UUID organization = client(80);
        UUID ticketed = inLockOrder(pool(3)).getFirst();
        UUID ticket = UUID.fromString(read(openTicket(ticketed), "$.id"));
        ExecutorService other = Executors.newSingleThreadExecutor();
        try {
            TenantContext.call(
                    Scope.ALL,
                    () ->
                            transaction.execute(status -> {
                                allocation.allocate(organization, 2, null, "first");
                                Future<?> resolution =
                                        other.submit(() -> {
                                            resolve(ticket, "carlos.mendes");
                                            return null;
                                        });
                                try {
                                    return resolution.get(20, TimeUnit.SECONDS);
                                } catch (Exception e) {
                                    throw new AssertionError("the resolution had to wait", e);
                                }
                            }));
        } finally {
            other.shutdownNow();
        }

        assertThat(countOf(organization)).isEqualTo(2);
        assertThat(stored(ticketed)).isEqualTo("AVAILABLE/true/-/-");
        allocated(organization, 1);
    }

    /** Allocation first: the placement waits for the row and keeps the new organization. */
    @Test
    void aPlacementWaitsForTheAllocationAndKeepsTheNewOrganization() throws Exception {
        UUID organization = client(0);
        UUID hub = fixtures().hub(organization, "North", 5);
        UUID id = pool(1).getFirst();

        MockHttpServletResponse placement =
                whileHolding(
                        () -> allocation.allocate(organization, 1, null, "first"),
                        () -> place(id, hub));

        assertThat(placement.getStatus()).as(placement.getContentAsString()).isEqualTo(200);
        assertThat(stored(id)).isEqualTo("AVAILABLE/true/" + organization + "/" + hub);
        assertThat(version(id)).isEqualTo(2);
        // The hub is not part of the lifecycle history; the allocation is its only entry.
        assertThat(entries(id)).extracting(VehicleLifecycleChange::cause)
                .containsExactly("ALLOCATED");
        fixtures().assertInvariants(organization);
    }

    /** Placement first: a pool vehicle cannot be parked; the allocation then takes it, unparked. */
    @Test
    void aPoolVehicleCannotBeParkedBeforeItIsAllocated() throws Exception {
        UUID organization = client(0);
        UUID hub = fixtures().hub(organization, "North", 5);
        UUID id = pool(1).getFirst();
        List<PlacementResult.Outcome> outcomes = new ArrayList<>();

        MockHttpServletResponse response =
                whileHolding(
                        () ->
                                outcomes.add(
                                        vehicleHubs.placeFromOperatorLocation(id, hub).outcome()),
                        () -> allocate(organization, 1));

        assertThat(outcomes).containsExactly(PlacementResult.Outcome.VEHICLE_NOT_PLACEABLE);
        assertThat(response.getStatus()).as(response.getContentAsString()).isEqualTo(200);
        assertThat(stored(id)).isEqualTo("AVAILABLE/true/" + organization + "/-");
    }

    /** Whoever wins, a vehicle is never at a hub of an organization it is not allocated to. */
    @Test
    void racingAllocationsAndPlacementsNeverCrossOrganizations() throws Exception {
        for (int run = 0; run < 15; run++) {
            UUID acme = client(0);
            UUID own = fixtures().hub(acme, "North", 5);
            UUID foreign = fixtures().hub(client(0), "North", 5);
            UUID id = pool(1).getFirst();

            List<MockHttpServletResponse> responses =
                    together(
                            List.of(
                                    () -> allocate(acme, 1),
                                    () -> place(id, own),
                                    () -> place(id, foreign)));

            assertThat(responses.get(0).getStatus()).isEqualTo(200);
            assertThat(responses.get(1).getStatus()).isIn(200, 409);
            assertThat(responses.get(2).getStatus()).isEqualTo(409);
            assertThat(stored(id))
                    .isIn(
                            "AVAILABLE/true/" + acme + "/" + own,
                            "AVAILABLE/true/" + acme + "/-");
            assertThat(countOf(acme)).isEqualTo(1);
            fixtures().assertInvariants(acme);
            drainThePool();
        }
    }

    private MockHttpServletResponse place(UUID vehicle, UUID hub) throws Exception {
        return send(
                put("/api/v1/vehicles/" + vehicle + "/current-hub"),
                fleet,
                "{\"hubId\":\"" + hub + "\"}");
    }

    /** Non-blocking, so the vehicle stays AVAILABLE. */
    private MockHttpServletResponse openTicket(UUID vehicle) throws Exception {
        return send(
                post("/api/v1/tickets"),
                fleet,
                "{\"vehicleId\":\""
                        + vehicle
                        + "\",\"kind\":\"REPAIR\",\"priority\":\"P3\",\"blocking\":false,"
                        + "\"faultCategory\":\"BRAKES\",\"description\":\"Synthetic\"}");
    }

    private interface Update {
        int update(String sql, Object... args);
    }

    private Update jdbcUpdate() {
        return (sql, args) -> jdbc().sql(sql).params(args).update();
    }

    private void insertOpenTicket(Update database, UUID vehicle) {
        database.update(
                "INSERT INTO maintenance_ticket (id, vehicle_id, kind, priority, blocking, fault_category, description, status, created_by, created_at, deadline)"
                        + " VALUES (gen_random_uuid(), ?, 'REPAIR', 'P3', false, 'BRAKES', 'Synthetic', 'OPEN', 'test', now(), now() + interval '1 day')",
                vehicle);
    }

    private UUID fixtureVehicle(UUID id) {
        jdbc().sql(
                        "INSERT INTO vehicle (id, identifier, type, state, version, active) VALUES (?, ?, 'ELECTRIC_BIKE', 'AVAILABLE', 0, false)")
                .params(id, "KEY-" + id.toString().replace("-", ""))
                .update();
        jdbc().sql(
                        "INSERT INTO vehicle_attribute (vehicle_id, attribute_name, attribute_value) VALUES (?, 'model', 'Synthetic')")
                .param(id)
                .update();
        return id;
    }

    private void drainThePool() {
        jdbc().sql(
                        "UPDATE vehicle SET state = 'RESERVED' WHERE organization_id IS NULL AND state = 'AVAILABLE'")
                .update();
    }

    private static List<UUID> inLockOrder(List<UUID> ids) {
        return ids.stream()
                .sorted(Comparator.<UUID>comparingInt(UUID::hashCode).thenComparing(id -> id))
                .toList();
    }

    private List<UUID> ids(MockHttpServletResponse response) throws Exception {
        return JsonPath.<List<String>>read(response.getContentAsString(), "$.allocatedVehicleIds")
                .stream()
                .map(UUID::fromString)
                .toList();
    }

    private List<MockHttpServletResponse> together(List<Call> calls) throws Exception {
        ExecutorService threads = Executors.newFixedThreadPool(calls.size());
        try {
            CyclicBarrier start = new CyclicBarrier(calls.size());
            List<Future<MockHttpServletResponse>> futures =
                    calls.stream()
                            .map(call ->
                                    threads.submit(() -> {
                                        start.await(30, TimeUnit.SECONDS);
                                        return call.run();
                                    }))
                            .toList();
            List<MockHttpServletResponse> responses = new ArrayList<>();
            for (Future<MockHttpServletResponse> future : futures) {
                responses.add(future.get(60, TimeUnit.SECONDS));
            }
            return responses;
        } finally {
            threads.shutdownNow();
        }
    }
}
