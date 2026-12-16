package pt.ua.workwheels.fleet.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import pt.ua.workwheels.fleet.api.ReturnResult;
import pt.ua.workwheels.fleet.domain.LifecycleCause;
import pt.ua.workwheels.fleet.domain.Vehicle;
import pt.ua.workwheels.fleet.domain.VehicleLifecycleLog;
import pt.ua.workwheels.fleet.domain.VehicleRepository;
import pt.ua.workwheels.fleet.domain.VehicleState;
import pt.ua.workwheels.fleet.domain.VehicleType;
import pt.ua.workwheels.organization.api.CapacityDecision;
import pt.ua.workwheels.organization.api.HubCapacity;
import pt.ua.workwheels.organization.api.HubView;
import pt.ua.workwheels.organization.api.Hubs;

class VehiclePlacementReturnTest {
    private final UUID hubId = UUID.randomUUID();
    private final UUID organizationId = UUID.randomUUID();
    private final UUID vehicleId = UUID.randomUUID();
    private final Vehicle inUse =
            new Vehicle(
                    vehicleId,
                    "WW-RET-1",
                    VehicleType.ELECTRIC_BIKE,
                    VehicleState.IN_USE,
                    true,
                    Map.of("model", "test"),
                    organizationId,
                    null,
                    null,
                    2L);
    private final VehicleRepository vehicles = mock(VehicleRepository.class);
    private final HubCapacity capacity = mock(HubCapacity.class);
    private final Hubs hubs = mock(Hubs.class);
    private final VehicleLifecycleLog history = mock(VehicleLifecycleLog.class);
    private final ApplicationEventPublisher events = mock(ApplicationEventPublisher.class);
    private final VehiclePlacementService service =
            new VehiclePlacementService(
                    vehicles,
                    capacity,
                    hubs,
                    history,
                    events,
                    Clock.fixed(Instant.parse("2026-12-16T10:00:00Z"), ZoneOffset.UTC));

    @AfterEach
    void clearTransactionSynchronization() {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    @Test
    void readsBlockingFactsOnlyAfterTheVehicleIsLockedAndParksAtTheHub() {
        AtomicBoolean vehicleLocked = new AtomicBoolean();
        when(vehicles.findByIdForUpdate(vehicleId))
                .thenAnswer(call -> {
                    vehicleLocked.set(true);
                    return Optional.of(inUse);
                });
        when(hubs.find(hubId)).thenReturn(Optional.of(hub()));
        when(capacity.admitVehicle(hubId, organizationId)).thenReturn(accepted());
        when(vehicles.update(any())).thenAnswer(call -> call.getArgument(0));

        ReturnResult result =
                service.parkAtReturn(
                        vehicleId,
                        hubId,
                        () -> {
                            assertThat(vehicleLocked).isTrue();
                            return false;
                        });

        assertThat(result.outcome()).isEqualTo(ReturnResult.Outcome.PARKED);
        verify(vehicles)
                .update(
                        argThat(vehicle ->
                                vehicle.currentHubId().equals(hubId)
                                        && vehicle.state() == VehicleState.AVAILABLE));
        verify(history)
                .append(argThat(transition -> transition.cause() == LifecycleCause.TRIP_ENDED));
    }

    @Test
    void fullHubDoesNotWriteVehicleStateAfterBlockerReadUnderLock() {
        AtomicBoolean vehicleLocked = new AtomicBoolean();
        when(vehicles.findByIdForUpdate(vehicleId))
                .thenAnswer(call -> {
                    vehicleLocked.set(true);
                    return Optional.of(inUse);
                });
        when(hubs.find(hubId)).thenReturn(Optional.of(hub()));
        when(capacity.admitVehicle(hubId, organizationId))
                .thenReturn(new CapacityDecision(CapacityDecision.Outcome.HUB_FULL, 10, 10));

        ReturnResult result =
                service.parkAtReturn(
                        vehicleId,
                        hubId,
                        () -> {
                            assertThat(vehicleLocked).isTrue();
                            return false;
                        });

        assertThat(result.outcome()).isEqualTo(ReturnResult.Outcome.HUB_FULL);
        verify(vehicles, never()).update(any());
        verifyNoInteractions(history, events);
    }

    @Test
    void blockingFaultParksVehicleInMaintenanceAndPublishesWithdrawalOnlyAfterCommit() {
        TransactionSynchronizationManager.initSynchronization();
        when(vehicles.findByIdForUpdate(vehicleId)).thenReturn(Optional.of(inUse));
        when(hubs.find(hubId)).thenReturn(Optional.of(hub()));
        when(capacity.admitVehicle(hubId, organizationId)).thenReturn(accepted());
        when(vehicles.update(any())).thenAnswer(call -> call.getArgument(0));

        ReturnResult result = service.parkAtReturn(vehicleId, hubId, () -> true);

        assertThat(result.outcome()).isEqualTo(ReturnResult.Outcome.PARKED_IN_MAINTENANCE);
        verify(vehicles)
                .update(
                        argThat(vehicle ->
                                vehicle.state() == VehicleState.MAINTENANCE
                                        && vehicle.currentHubId().equals(hubId)));
        verify(events, never()).publishEvent(any(Object.class));
        TransactionSynchronizationManager.getSynchronizations().forEach(sync -> sync.afterCommit());
        verify(events)
                .publishEvent(
                        argThat((Object event) ->
                                event instanceof pt.ua.workwheels.fleet.api.VehicleWithdrawn));
    }

    private HubView hub() {
        return new HubView(
                hubId,
                organizationId,
                "Return Hub",
                java.math.BigDecimal.ZERO,
                java.math.BigDecimal.ZERO,
                10,
                5);
    }

    private static CapacityDecision accepted() {
        return new CapacityDecision(CapacityDecision.Outcome.ACCEPTED, 10, 0);
    }
}
