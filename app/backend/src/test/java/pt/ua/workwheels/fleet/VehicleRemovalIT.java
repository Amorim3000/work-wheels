package pt.ua.workwheels.fleet;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.transaction.support.TransactionTemplate;
import pt.ua.workwheels.fleet.api.VehicleLifecycleChange;
import pt.ua.workwheels.organization.api.TenantContext;
import pt.ua.workwheels.support.FleetTestConfiguration;
import pt.ua.workwheels.support.HubFixtures;
import pt.ua.workwheels.support.LifecycleITSupport;
import pt.ua.workwheels.support.PostgresTestConfiguration;
import pt.ua.workwheels.support.TestJwtConfiguration;

/**
 * WW-91 physical removal (FR-006a, XD-12) and the lifecycle races. Each race is one fixed
 * interleaving: another transaction takes the lock first and holds it, the operation under test is
 * observed waiting for it, then the holder commits. Trip start and WW-13's allocation do not exist:
 * the holder writes what they would write.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({
    PostgresTestConfiguration.class,
    TestJwtConfiguration.class,
    FleetTestConfiguration.class,
    LifecycleITSupport.Consumer.class
})
class VehicleRemovalIT extends LifecycleITSupport {
    private static final int VEHICLE_LOCK = 0x57574D56;

    @Autowired private JdbcTemplate holder;
    @Autowired private TransactionTemplate transaction;

    private final ExecutorService pool = Executors.newFixedThreadPool(4);

    @AfterEach
    void stop() {
        pool.shutdownNow();
    }

    private HubFixtures hubs() {
        return new HubFixtures(
                org.springframework.jdbc.core.simple.JdbcClient.create(holder), transaction);
    }

    private long allocated(UUID organization) {
        return jdbc().sql("SELECT count(*) FROM vehicle WHERE organization_id = ?")
                .param(organization)
                .query(Long.class)
                .single();
    }

    @Test
    void aRetiredVehicleKeepsItsPlaceUntilTheRemovalIsConfirmedAndThenLosesItOnce()
            throws Exception {
        UUID organization = hubs().clientOrganization("Removal");
        UUID hub = hubs().hub(organization, "North", 2);
        UUID id = hubs().vehicle(organization, "AVAILABLE", true, hub);

        assertThat(operate(id, "retire").getStatus()).isEqualTo(200);
        assertThat(stored(id)).isEqualTo("RETIRED/false/" + organization + "/" + hub);
        assertThat(hubs().occupancy(hub)).as("it still occupies the hub").isEqualTo(1);
        assertThat(allocated(organization)).as("it still counts in F").isEqualTo(1);

        MockHttpServletResponse confirmed = operate(id, "confirm-removal");

        assertThat(confirmed.getStatus()).as(confirmed.getContentAsString()).isEqualTo(200);
        assertThat(stored(id)).isEqualTo("RETIRED/false/-/-");
        assertThat(hubs().occupancy(hub)).isZero();
        assertThat(allocated(organization)).isZero();
        VehicleLifecycleChange last = entries(id).getLast();
        assertThat(last.cause()).isEqualTo("DEALLOCATED");
        assertThat(last.organizationId()).as("the organization it left").isEqualTo(organization);
        assertThat(last.vehicleVersion()).isEqualTo(version(id));
        // Row-level security: the previous organization still sees that the vehicle left.
        List<String> seenByThem =
                TenantContext.call(
                        TenantContext.Scope.of(organization),
                        () ->
                                transaction.execute(status ->
                                        holder.queryForList(
                                                "SELECT cause FROM vehicle_lifecycle_change WHERE vehicle_id = ?",
                                                String.class,
                                                id)));
        assertThat(seenByThem).contains("DEALLOCATED");

        MockHttpServletResponse repeat = operate(fleet, id, "confirm-removal", 0);
        assertThat(repeat.getStatus()).isEqualTo(200);
        assertThat(entries(id)).filteredOn(e -> e.cause().equals("DEALLOCATED")).hasSize(1);
    }

    @Test
    void onlyARetiredVehicleIsConfirmed() throws Exception {
        UUID id = vehicle("AVAILABLE", true, HOSPITAL_DA_RIA);

        MockHttpServletResponse response = operate(id, "confirm-removal");

        assertThat(response.getStatus()).isEqualTo(409);
        assertThat(read(response, "$.code")).isEqualTo("VEHICLE_LIFECYCLE_CONFLICT");
        assertThat(read(response, "$.currentState")).isEqualTo("AVAILABLE");
        assertThat(stored(id)).isEqualTo("AVAILABLE/true/" + HOSPITAL_DA_RIA + "/-");
    }

    /** Q16, provisional until the PO confirms it. */
    @Test
    void anUnresolvedTicketKeepsTheVehicleInItsOrganizationUntilItIsResolved() throws Exception {
        UUID id = vehicle("AVAILABLE", true, HOSPITAL_DA_RIA);
        MockHttpServletResponse opened = openBlockingTicket(id);
        assertThat(opened.getStatus()).isEqualTo(201);
        assertThat(operate(id, "retire").getStatus()).isEqualTo(200);

        MockHttpServletResponse refused = operate(id, "confirm-removal");

        assertThat(refused.getStatus()).isEqualTo(409);
        assertThat(read(refused, "$.code")).isEqualTo("VEHICLE_HAS_UNRESOLVED_TICKETS");
        assertThat(stored(id)).startsWith("RETIRED/false/" + HOSPITAL_DA_RIA);
        resolve(UUID.fromString(read(opened, "$.id")), "carlos.mendes");
        assertThat(operate(id, "confirm-removal").getStatus()).isEqualTo(200);
    }

    @Test
    void theRemovalWaitsForATicketBeingWrittenAndThenSeesIt() throws Exception {
        UUID id = vehicle("RETIRED", false, HOSPITAL_DA_RIA);
        long version = version(id);

        MockHttpServletResponse response =
                whileHolding(
                        () -> {
                            holder.queryForObject(
                                    "select count(*) from (select pg_advisory_xact_lock(?, ?)) as held",
                                    Long.class,
                                    VEHICLE_LOCK,
                                    id.hashCode());
                            holder.update(
                                    "INSERT INTO maintenance_ticket (id, vehicle_id, organization_id, kind, priority, blocking, fault_category, description, status, created_by, created_at, deadline)"
                                            + " VALUES (gen_random_uuid(), ?, ?, 'REPAIR', 'P2', false, 'BRAKES', 'Synthetic', 'OPEN', 'test', now(), now() + interval '1 day')",
                                    id,
                                    HOSPITAL_DA_RIA);
                        },
                        () -> operate(fleet, id, "confirm-removal", version));

        assertThat(response.getStatus()).as(response.getContentAsString()).isEqualTo(409);
        assertThat(read(response, "$.code")).isEqualTo("VEHICLE_HAS_UNRESOLVED_TICKETS");
        assertThat(stored(id)).startsWith("RETIRED/false/" + HOSPITAL_DA_RIA);
    }

    /** WW-23's quota change holds the organization FOR SHARE while it reads F. */
    @Test
    void theRemovalWaitsForAQuotaDecisionBeforeItChangesF() throws Exception {
        UUID organization = hubs().clientOrganization("Quota race");
        UUID id = hubs().vehicle(organization, "RETIRED", false, null);

        MockHttpServletResponse response =
                whileHolding(
                        () ->
                                holder.queryForList(
                                        "SELECT id FROM organization WHERE id = ? FOR SHARE",
                                        organization),
                        () -> operate(fleet, id, "confirm-removal", 0));

        assertThat(response.getStatus()).as(response.getContentAsString()).isEqualTo(200);
        assertThat(allocated(organization)).isZero();
    }

    /** A trip start (WW-87, not built) moves the vehicle to IN_USE under the row lock. */
    @Test
    void aRetirementThatLosesToATripStartIsRefusedAndTheTripKeepsItsVehicle() throws Exception {
        UUID id = vehicle("AVAILABLE", true, HOSPITAL_DA_RIA);
        long version = version(id);

        MockHttpServletResponse response =
                whileHolding(
                        () ->
                                holder.update(
                                        "UPDATE vehicle SET state = 'IN_USE', version = version + 1 WHERE id = ?",
                                        id),
                        () -> operate(fleet, id, "retire", version));

        assertThat(response.getStatus()).as(response.getContentAsString()).isEqualTo(409);
        assertThat(read(response, "$.code")).isEqualTo("VEHICLE_VERSION_CONFLICT");
        assertThat(stored(id)).startsWith("IN_USE/true");
        MockHttpServletResponse reloaded = operate(id, "retire");
        assertThat(read(reloaded, "$.currentState")).isEqualTo("IN_USE");
        assertThat(entries(id)).hasSize(1);
    }

    @Test
    void aDeactivationThatLosesToAStateChangeIsAVersionConflict() throws Exception {
        UUID id = vehicle("AVAILABLE", true, HOSPITAL_DA_RIA);
        long version = version(id);

        MockHttpServletResponse response =
                whileHolding(
                        () ->
                                holder.update(
                                        "UPDATE vehicle SET state = 'MAINTENANCE', version = version + 1 WHERE id = ?",
                                        id),
                        () -> operate(fleet, id, "deactivate", version));

        assertThat(response.getStatus()).isEqualTo(409);
        assertThat(read(response, "$.code")).isEqualTo("VEHICLE_VERSION_CONFLICT");
        assertThat(stored(id)).startsWith("MAINTENANCE/true");
        assertThat(entries(id)).hasSize(1);
    }

    @Test
    void twoOverlappingConfirmationsDeallocateTheVehicleOnce() throws Exception {
        UUID organization = hubs().clientOrganization("Double");
        UUID id = hubs().vehicle(organization, "RETIRED", false, null);
        Call confirm = () -> operate(fleet, id, "confirm-removal", 0);

        // Both have read the organization and queue for its lock before either can write.
        List<MockHttpServletResponse> responses =
                whileHolding(
                        () ->
                                holder.queryForList(
                                        "SELECT id FROM organization WHERE id = ? FOR SHARE",
                                        organization),
                        List.of(confirm, confirm));

        assertThat(responses).allSatisfy(r -> assertThat(r.getStatus()).isEqualTo(200));
        assertThat(entries(id))
                .extracting(VehicleLifecycleChange::cause)
                .containsExactly("DEALLOCATED");
    }

    @Test
    void aStaleConfirmationAndAMissingVersionAreRefused() throws Exception {
        UUID id = vehicle("RETIRED", false, HOSPITAL_DA_RIA);

        MockHttpServletResponse stale = operate(fleet, id, "confirm-removal", version(id) - 1);
        assertThat(stale.getStatus()).isEqualTo(409);
        assertThat(read(stale, "$.code")).isEqualTo("VEHICLE_VERSION_CONFLICT");
        MockHttpServletResponse missing =
                send(post("/api/v1/vehicles/" + id + "/confirm-removal"), fleet, "{}");
        assertThat(missing.getStatus()).isEqualTo(422);
        assertThat(operate(fleet, UUID.randomUUID(), "confirm-removal", 0).getStatus())
                .isEqualTo(404);
        assertThat(stored(id)).startsWith("RETIRED/false/" + HOSPITAL_DA_RIA);
    }

    private interface Call {
        MockHttpServletResponse run() throws Exception;
    }

    /** Takes a lock in another transaction, sees the call wait for it, then commits. */
    private MockHttpServletResponse whileHolding(Runnable take, Call call) throws Exception {
        return whileHolding(take, List.of(call)).getFirst();
    }

    private List<MockHttpServletResponse> whileHolding(Runnable take, List<Call> calls)
            throws Exception {
        CompletableFuture<Integer> taken = new CompletableFuture<>();
        CountDownLatch commit = new CountDownLatch(1);
        try {
            Future<?> holding =
                    pool.submit(() ->
                            TenantContext.system(() ->
                                    transaction.execute(status -> {
                                        take.run();
                                        taken.complete(
                                                holder.queryForObject(
                                                        "SELECT pg_backend_pid()", Integer.class));
                                        try {
                                            commit.await(30, TimeUnit.SECONDS);
                                        } catch (InterruptedException e) {
                                            Thread.currentThread().interrupt();
                                        }
                                        return null;
                                    })));
            int holderPid = taken.get(30, TimeUnit.SECONDS);
            List<Future<MockHttpServletResponse>> waiting =
                    calls.stream().map(call -> pool.submit(call::run)).toList();
            boolean waited = waitsForTheHolder(holderPid, calls.size(), Duration.ofSeconds(10));
            commit.countDown();
            holding.get(30, TimeUnit.SECONDS);
            assertThat(waited).as("every operation waits for the holder").isTrue();
            List<MockHttpServletResponse> responses = new ArrayList<>();
            for (Future<MockHttpServletResponse> response : waiting) {
                responses.add(response.get(30, TimeUnit.SECONDS));
            }
            return responses;
        } finally {
            commit.countDown();
        }
    }

    private boolean waitsForTheHolder(int holderPid, int callers, Duration limit)
            throws InterruptedException {
        Instant deadline = Instant.now().plus(limit);
        while (Instant.now().isBefore(deadline)) {
            // Blocked by the holder, directly or queued behind another caller it blocks.
            long blocked =
                    holder.queryForObject(
                            "WITH RECURSIVE w(pid) AS (SELECT pid FROM pg_stat_activity WHERE ? = ANY(pg_blocking_pids(pid))"
                                    + " UNION SELECT a.pid FROM pg_stat_activity a JOIN w ON w.pid = ANY(pg_blocking_pids(a.pid)))"
                                    + " SELECT count(*) FROM w",
                            Long.class,
                            holderPid);
            if (blocked >= callers) {
                return true;
            }
            Thread.sleep(20);
        }
        return false;
    }
}
