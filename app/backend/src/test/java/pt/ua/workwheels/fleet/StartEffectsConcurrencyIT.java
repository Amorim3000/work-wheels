package pt.ua.workwheels.fleet;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;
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
import pt.ua.workwheels.fleet.api.FleetApi;
import pt.ua.workwheels.fleet.api.MaintenanceChange;
import pt.ua.workwheels.fleet.api.RelocationRefusedException;
import pt.ua.workwheels.fleet.api.ReservationOutcome;
import pt.ua.workwheels.fleet.api.VehicleHubs;
import pt.ua.workwheels.fleet.application.VehicleService;
import pt.ua.workwheels.fleet.domain.VehicleLifecycleConflictException;
import pt.ua.workwheels.fleet.domain.VehicleVersionConflictException;
import pt.ua.workwheels.organization.api.TenantContext;
import pt.ua.workwheels.organization.api.TenantContext.Scope;
import pt.ua.workwheels.support.HubFixtures;
import pt.ua.workwheels.support.PostgresTestConfiguration;
import pt.ua.workwheels.support.TestJwtConfiguration;

/** Fleet row-lock races at the boundary between booking start and lifecycle operations. */
@SpringBootTest
@Import({PostgresTestConfiguration.class, TestJwtConfiguration.class})
class StartEffectsConcurrencyIT {
    private static final int REPETITIONS = 50;

    @Autowired private VehicleHubs placements;
    @Autowired private FleetApi fleet;
    @Autowired private JdbcClient jdbc;
    @Autowired private TransactionTemplate tx;
    @Autowired private VehicleService vehicles;

    private HubFixtures fixtures;
    private ExecutorService callers;
    private UUID organizationId;
    private UUID sourceHub;
    private UUID destinationHub;

    @BeforeEach
    void setUp() {
        fixtures = new HubFixtures(jdbc, tx);
        organizationId = fixtures.clientOrganization("WW-87 start effects race");
        sourceHub = fixtures.hub(organizationId, "Start source", REPETITIONS * 2 + 1);
        destinationHub =
                fixtures.hub(organizationId, "Relocation destination", REPETITIONS * 2 + 1);
        callers = Executors.newFixedThreadPool(2);
    }

    @AfterEach
    void tearDown() {
        callers.shutdownNow();
    }

    @Test
    void startingATripAndOpeningBlockingMaintenanceNeverBothWin() throws Exception {
        for (int run = 0; run < REPETITIONS; run++) {
            UUID vehicleId = fixtures.vehicle(organizationId, "RESERVED", true, sourceHub);
            CyclicBarrier start = new CyclicBarrier(2);

            Future<ReservationOutcome> tripStarted =
                    callers.submit(() -> {
                        start.await(5, TimeUnit.SECONDS);
                        return TenantContext.call(
                                Scope.of(organizationId),
                                () -> tx.execute(ignored -> placements.leaveHubForTrip(vehicleId)));
                    });
            Future<?> maintenanceOpened =
                    callers.submit(() -> {
                        start.await(5, TimeUnit.SECONDS);
                        fleet.markUnderMaintenanceUnlessInUse(
                                vehicleId, new MaintenanceChange(null, "ww87-race"));
                        return null;
                    });

            ReservationOutcome startOutcome = tripStarted.get(10, TimeUnit.SECONDS);
            maintenanceOpened.get(10, TimeUnit.SECONDS);
            String[] persisted = vehicleState(vehicleId);

            assertThat(persisted[0]).as("run %s state", run).isIn("IN_USE", "MAINTENANCE");
            if ("IN_USE".equals(persisted[0])) {
                assertThat(startOutcome).isEqualTo(ReservationOutcome.APPLIED);
                assertThat(persisted[1]).isNull();
            } else {
                assertThat(startOutcome).isEqualTo(ReservationOutcome.NOT_APPLICABLE);
                assertThat(persisted[1]).isEqualTo(sourceHub.toString());
            }
        }
    }

    @Test
    void bookingReservationAndRelocationStartNeverLeaveAVehicleReservedInTransit()
            throws Exception {
        for (int run = 0; run < REPETITIONS; run++) {
            UUID vehicleId = fixtures.vehicle(organizationId, "AVAILABLE", true, sourceHub);
            CyclicBarrier start = new CyclicBarrier(2);
            Future<ReservationOutcome> reserved =
                    callers.submit(() -> {
                        start.await(5, TimeUnit.SECONDS);
                        return TenantContext.call(
                                Scope.of(organizationId),
                                () -> tx.execute(ignored -> placements.reserve(vehicleId)));
                    });
            Future<Boolean> relocated =
                    callers.submit(() -> {
                        start.await(5, TimeUnit.SECONDS);
                        try {
                            TenantContext.call(
                                    Scope.of(organizationId),
                                    () -> {
                                        tx.executeWithoutResult(ignored ->
                                                placements.startRelocation(
                                                        vehicleId, sourceHub, destinationHub));
                                        return null;
                                    });
                            return true;
                        } catch (RelocationRefusedException refused) {
                            return false;
                        }
                    });

            ReservationOutcome reserveOutcome = reserved.get(10, TimeUnit.SECONDS);
            boolean relocationStarted = relocated.get(10, TimeUnit.SECONDS);
            String[] persisted = vehicleState(vehicleId);

            if (relocationStarted) {
                assertThat(reserveOutcome).isEqualTo(ReservationOutcome.NOT_APPLICABLE);
                assertThat(persisted).containsExactly("AVAILABLE", null, destinationHub.toString());
            } else {
                assertThat(reserveOutcome).isEqualTo(ReservationOutcome.APPLIED);
                assertThat(persisted).containsExactly("RESERVED", sourceHub.toString(), null);
            }
        }
    }

    @Test
    void tripStartAndVehicleDeactivationNeverProduceAnInactiveVehicleInUse() throws Exception {
        for (int run = 0; run < REPETITIONS; run++) {
            UUID vehicleId = fixtures.vehicle(organizationId, "RESERVED", true, sourceHub);
            CyclicBarrier start = new CyclicBarrier(2);
            Future<String> tripStarted =
                    callers.submit(() -> {
                        start.await(5, TimeUnit.SECONDS);
                        try {
                            return TenantContext.call(
                                    Scope.of(organizationId),
                                    () ->
                                            tx.execute(ignored -> {
                                                ReservationOutcome outcome =
                                                        placements.leaveHubForTrip(vehicleId);
                                                return outcome.name();
                                            }));
                        } catch (IllegalStateException refused) {
                            return "REFUSED";
                        }
                    });
            Future<?> deactivated =
                    callers.submit(() -> {
                        start.await(5, TimeUnit.SECONDS);
                        try {
                            TenantContext.system(
                                    () -> vehicles.deactivate(vehicleId, 0L, "ww87-race"));
                        } catch (VehicleLifecycleConflictException
                                | VehicleVersionConflictException refused) {
                            // Whichever actor locks the row first owns this lifecycle change.
                        }
                        return null;
                    });

            tripStarted.get(10, TimeUnit.SECONDS);
            deactivated.get(10, TimeUnit.SECONDS);
            String[] persisted = vehicleStatus(vehicleId);

            assertThat(!("IN_USE".equals(persisted[0]) && !Boolean.parseBoolean(persisted[1])))
                    .as("run %s cannot deactivate an active trip vehicle", run)
                    .isTrue();
            assertThat(persisted[0]).isIn("IN_USE", "RESERVED");
        }
    }

    private String[] vehicleState(UUID vehicleId) {
        return fixtures.system(() ->
                jdbc.sql(
                                "SELECT state, current_hub_id::text, relocating_to_hub_id::text FROM vehicle WHERE id=?")
                        .param(vehicleId)
                        .query((rs, row) ->
                                new String[] {rs.getString(1), rs.getString(2), rs.getString(3)})
                        .single());
    }

    private String[] vehicleStatus(UUID vehicleId) {
        return fixtures.system(() ->
                jdbc.sql("SELECT state, active::text FROM vehicle WHERE id=?")
                        .param(vehicleId)
                        .query((rs, row) -> new String[] {rs.getString(1), rs.getString(2)})
                        .single());
    }
}
