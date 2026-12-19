package pt.ua.workwheels.fleet;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;
import pt.ua.workwheels.fleet.api.ReturnResult;
import pt.ua.workwheels.fleet.api.VehicleHubs;
import pt.ua.workwheels.organization.api.CapacityDecision;
import pt.ua.workwheels.organization.api.HubCapacity;
import pt.ua.workwheels.organization.api.TenantContext;
import pt.ua.workwheels.support.HubFixtures;
import pt.ua.workwheels.support.PostgresTestConfiguration;
import pt.ua.workwheels.support.TestJwtConfiguration;

/** Real PostgreSQL races for WW-88 return admission against the shared hub capacity rule. */
@SpringBootTest
@Import({PostgresTestConfiguration.class, TestJwtConfiguration.class})
class VehicleReturnConcurrencyIT {
    @Autowired private VehicleHubs vehicles;
    @Autowired private HubCapacity capacity;
    @Autowired private JdbcClient jdbc;
    @Autowired private TransactionTemplate tx;

    private HubFixtures fixtures;
    private ExecutorService pool;
    private UUID organizationId;

    @BeforeEach
    void setUp() {
        fixtures = new HubFixtures(jdbc, tx);
        organizationId = fixtures.clientOrganization("WW-88 Return Concurrency");
        pool = Executors.newFixedThreadPool(2);
    }

    @AfterEach
    void tearDown() {
        pool.shutdownNow();
    }

    @Test
    void twoReturnsToTheLastPlaceAdmitExactlyOneVehicleAcrossFiftyRaces() throws Exception {
        for (int run = 0; run < 50; run++) {
            UUID hubId = fixtures.hub(organizationId, "Last place " + run, 1);
            UUID firstVehicle = fixtures.vehicle(organizationId, "IN_USE", true, null);
            UUID secondVehicle = fixtures.vehicle(organizationId, "IN_USE", true, null);
            CyclicBarrier barrier = new CyclicBarrier(2);

            Future<ReturnResult.Outcome> first =
                    pool.submit(returnRace(barrier, firstVehicle, hubId));
            Future<ReturnResult.Outcome> second =
                    pool.submit(returnRace(barrier, secondVehicle, hubId));

            assertThat(
                            java.util.List.of(
                                    first.get(20, TimeUnit.SECONDS),
                                    second.get(20, TimeUnit.SECONDS)))
                    .containsExactlyInAnyOrder(
                            ReturnResult.Outcome.PARKED, ReturnResult.Outcome.HUB_FULL);
            assertThat(fixtures.occupancy(hubId)).isEqualTo(1);
            assertThat(java.util.List.of(state(firstVehicle), state(secondVehicle)))
                    .containsExactlyInAnyOrder("AVAILABLE", "IN_USE");
        }
    }

    @Test
    void returningToTheLastPlaceRacingACapacityDecreaseNeverOverfillsTheHub() throws Exception {
        for (int run = 0; run < 50; run++) {
            UUID hubId = fixtures.hub(organizationId, "Capacity race " + run, 2);
            fixtures.hub(organizationId, "Other capacity " + run, 1);
            fixtures.vehicle(organizationId, "AVAILABLE", true, hubId);
            UUID returningVehicle = fixtures.vehicle(organizationId, "IN_USE", true, null);
            CyclicBarrier barrier = new CyclicBarrier(2);

            Future<ReturnResult.Outcome> returned =
                    pool.submit(returnRace(barrier, returningVehicle, hubId));
            Future<CapacityDecision.Outcome> decreased =
                    pool.submit(() -> {
                        barrier.await(10, TimeUnit.SECONDS);
                        return TenantContext.call(
                                TenantContext.Scope.of(organizationId),
                                () ->
                                        tx.execute(ignored ->
                                                capacity.changePhysicalCapacity(hubId, 1)
                                                        .outcome()));
                    });

            ReturnResult.Outcome returnOutcome = returned.get(20, TimeUnit.SECONDS);
            CapacityDecision.Outcome capacityOutcome = decreased.get(20, TimeUnit.SECONDS);
            assertThat(returnOutcome + "/" + capacityOutcome)
                    .as("run %s return/capacity decisions", run)
                    .isIn(
                            ReturnResult.Outcome.PARKED
                                    + "/"
                                    + CapacityDecision.Outcome.BELOW_HUB_OCCUPANCY,
                            ReturnResult.Outcome.HUB_FULL + "/" + CapacityDecision.Outcome.ACCEPTED,
                            ReturnResult.Outcome.HUB_FULL
                                    + "/"
                                    + CapacityDecision.Outcome.ACCEPTED_WITH_MARGIN_WARNING);
            int physicalCapacity = fixtures.physical(hubId);
            assertThat(fixtures.occupancy(hubId)).isLessThanOrEqualTo(physicalCapacity);
            assertThat(physicalCapacity).isIn(1, 2);
        }
    }

    private Callable<ReturnResult.Outcome> returnRace(
            CyclicBarrier barrier, UUID vehicleId, UUID hubId) {
        return () -> {
            barrier.await(10, TimeUnit.SECONDS);
            return TenantContext.call(
                    TenantContext.Scope.of(organizationId),
                    () ->
                            tx.execute(ignored ->
                                    vehicles.parkAtReturn(vehicleId, hubId, () -> false)
                                            .outcome()));
        };
    }

    private String state(UUID vehicleId) {
        return fixtures.system(() ->
                jdbc.sql("SELECT state FROM vehicle WHERE id = ?")
                        .param(vehicleId)
                        .query(String.class)
                        .single());
    }
}
