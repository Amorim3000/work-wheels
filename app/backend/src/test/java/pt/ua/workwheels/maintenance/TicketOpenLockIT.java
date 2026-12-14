package pt.ua.workwheels.maintenance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.jayway.jsonpath.JsonPath;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;
import pt.ua.workwheels.maintenance.adapter.persistence.TicketJpaRepository;
import pt.ua.workwheels.organization.api.TenantContext;
import pt.ua.workwheels.support.FleetTestConfiguration;
import pt.ua.workwheels.support.PostgresTestConfiguration;
import pt.ua.workwheels.support.TestJwtConfiguration;
import pt.ua.workwheels.support.TestTokens;

/**
 * W116-F-26, decision E6 (WW-153 register): opening a ticket takes the vehicle's maintenance lock
 * first and reads the vehicle after it, in the same transaction as the ticket and the block. Here
 * another transaction plays WW-13's allocation, which under decision E1 takes the same lock before
 * it changes the vehicle's organization. The open must wait for it and store the organization the
 * vehicle has when the open commits.
 *
 * <p>The other order (the open commits first, then the allocation sees the unresolved ticket) is
 * WW-13's side of the contract (its case C-7), since the allocation does not exist yet.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({PostgresTestConfiguration.class, TestJwtConfiguration.class, FleetTestConfiguration.class})
class TicketOpenLockIT {
    /** Same keys as the adapter: "maintenance, per vehicle" ("WWMV") and the vehicle's hash. */
    private static final int VEHICLE_LOCK = 0x57574D56;

    private static final UUID HOSPITAL_DA_RIA =
            UUID.fromString("c5a995de-49f9-4541-9e48-57186f68e851");

    @Autowired private MockMvc mvc;
    @Autowired private TicketJpaRepository stored;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private TransactionTemplate transaction;

    private final String fleet = TestTokens.fleetManager();

    @Test
    void aTicketOpenedWhileTheVehicleIsBeingAllocatedCarriesTheOrganizationItHasAtCommit()
            throws Exception {
        String vehicleId = unallocatedVehicle();
        CountDownLatch allocationHoldsTheLock = new CountDownLatch(1);
        CountDownLatch commitAllocation = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<?> allocation =
                    pool.submit(() ->
                            TenantContext.system(() ->
                                    transaction.execute(status -> {
                                        jdbc.queryForObject(
                                                "select count(*) from (select pg_advisory_xact_lock(?, ?)) as held",
                                                Long.class,
                                                VEHICLE_LOCK,
                                                UUID.fromString(vehicleId).hashCode());
                                        jdbc.update(
                                                "update vehicle set organization_id = ? where id = ?",
                                                HOSPITAL_DA_RIA,
                                                UUID.fromString(vehicleId));
                                        allocationHoldsTheLock.countDown();
                                        awaitQuietly(commitAllocation);
                                        return null;
                                    })));
            assertThat(allocationHoldsTheLock.await(30, TimeUnit.SECONDS)).isTrue();

            Future<MockHttpServletResponse> open = pool.submit(() -> openBlocking(vehicleId));
            boolean openWaited = waitUntilSomeoneWaitsForAnAdvisoryLock(Duration.ofSeconds(10));
            commitAllocation.countDown();
            allocation.get(30, TimeUnit.SECONDS);
            MockHttpServletResponse response = open.get(30, TimeUnit.SECONDS);

            assertThat(openWaited)
                    .as("the open waits for the maintenance lock the allocation holds")
                    .isTrue();
            assertThat(response.getStatus()).as(response.getContentAsString()).isEqualTo(201);
            UUID ticketId = UUID.fromString(JsonPath.read(response.getContentAsString(), "$.id"));
            assertThat(
                            TenantContext.system(() -> stored.findById(ticketId).orElseThrow())
                                    .getOrganizationId())
                    .as("read after the lock, not before it (a pool vehicle would leave it null)")
                    .isEqualTo(HOSPITAL_DA_RIA);
            assertThat(state(vehicleId))
                    .as("the block commits with the ticket")
                    .isEqualTo("MAINTENANCE");
        } finally {
            commitAllocation.countDown();
            pool.shutdownNow();
        }
    }

    private String unallocatedVehicle() throws Exception {
        String identifier = "IT-" + UUID.randomUUID().toString().substring(0, 8);
        MockHttpServletResponse response =
                mvc.perform(
                                post("/api/v1/vehicles")
                                        .header("Authorization", "Bearer " + fleet)
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(
                                                "{\"identifier\":\""
                                                        + identifier
                                                        + "\",\"type\":\"ELECTRIC_BIKE\",\"attributes\":{\"model\":\"M\"}}"))
                        .andReturn()
                        .getResponse();
        assertThat(response.getStatus()).as(response.getContentAsString()).isEqualTo(201);
        String id = JsonPath.read(response.getContentAsString(), "$.id");
        assertThat(organizationOf(id)).as("a new vehicle is in the pool").isNull();
        return id;
    }

    private MockHttpServletResponse openBlocking(String vehicleId) throws Exception {
        return mvc.perform(
                        post("/api/v1/tickets")
                                .header("Authorization", "Bearer " + fleet)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        "{\"vehicleId\":\""
                                                + vehicleId
                                                + "\",\"kind\":\"REPAIR\",\"priority\":\"P1\",\"blocking\":true,"
                                                + "\"faultCategory\":\"BRAKES\",\"description\":\"Brakes fail\"}"))
                .andReturn()
                .getResponse();
    }

    private boolean waitUntilSomeoneWaitsForAnAdvisoryLock(Duration limit)
            throws InterruptedException {
        Instant end = Instant.now().plus(limit);
        while (Instant.now().isBefore(end)) {
            Long waiting =
                    jdbc.queryForObject(
                            "select count(*) from pg_locks where locktype = 'advisory' and not granted",
                            Long.class);
            if (waiting != null && waiting > 0) {
                return true;
            }
            Thread.sleep(20);
        }
        return false;
    }

    private UUID organizationOf(String vehicleId) {
        return TenantContext.system(() ->
                transaction.execute(status ->
                        jdbc.queryForObject(
                                "select organization_id from vehicle where id = ?",
                                UUID.class,
                                UUID.fromString(vehicleId))));
    }

    private String state(String vehicleId) {
        return TenantContext.system(() ->
                transaction.execute(status ->
                        jdbc.queryForObject(
                                "select state from vehicle where id = ?",
                                String.class,
                                UUID.fromString(vehicleId))));
    }

    private static void awaitQuietly(CountDownLatch latch) {
        try {
            latch.await(60, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
