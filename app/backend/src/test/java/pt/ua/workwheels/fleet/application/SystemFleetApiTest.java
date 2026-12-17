package pt.ua.workwheels.fleet.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import pt.ua.workwheels.fleet.api.VehicleBusyException;
import pt.ua.workwheels.fleet.domain.VehicleVersionConflictException;

/** The bounded retry of the maintenance move, and what the caller sees when it runs out. */
class SystemFleetApiTest {
    private final VehicleService vehicles = mock(VehicleService.class);
    private final SystemFleetApi fleet = new SystemFleetApi(vehicles);
    private final UUID id = UUID.randomUUID();

    @Test
    void aConflictThatClearsIsRetriedAndTheCallerNeverSeesIt() {
        doThrow(new VehicleVersionConflictException())
                .doThrow(new VehicleVersionConflictException())
                .doNothing()
                .when(vehicles)
                .markUnderMaintenanceUnlessInUse(id);

        fleet.markUnderMaintenanceUnlessInUse(id);

        verify(vehicles, times(3)).markUnderMaintenanceUnlessInUse(id);
    }

    @Test
    void whenEveryAttemptConflictsTheCallerGetsTheFleetApiBusyExceptionNotADomainException() {
        doThrow(new VehicleVersionConflictException())
                .when(vehicles)
                .markUnderMaintenanceUnlessInUse(id);

        assertThatThrownBy(() -> fleet.markUnderMaintenanceUnlessInUse(id))
                .isInstanceOf(VehicleBusyException.class);
        verify(vehicles, times(5)).markUnderMaintenanceUnlessInUse(id);
    }

    @Test
    void theUnguardedMoveReportsBusyTheSameWay() {
        doThrow(new VehicleVersionConflictException()).when(vehicles).markUnderMaintenance(id);

        assertThatThrownBy(() -> fleet.markUnderMaintenance(id))
                .isInstanceOf(VehicleBusyException.class);
    }

    @Test
    void theReleaseIsOneAttemptBecauseTheRowIsLockedAndAConflictIsReportedAsBusy() {
        when(vehicles.releaseFromMaintenance(id)).thenReturn(true);
        assertThat(fleet.releaseFromMaintenance(id)).isTrue();
        verify(vehicles, times(1)).releaseFromMaintenance(id);

        UUID other = UUID.randomUUID();
        when(vehicles.releaseFromMaintenance(other))
                .thenThrow(new VehicleVersionConflictException());
        assertThatThrownBy(() -> fleet.releaseFromMaintenance(other))
                .isInstanceOf(VehicleBusyException.class);
        verify(vehicles, times(1)).releaseFromMaintenance(other);
    }
}
