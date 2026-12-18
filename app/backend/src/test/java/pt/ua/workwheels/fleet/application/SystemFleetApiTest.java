package pt.ua.workwheels.fleet.application;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import pt.ua.workwheels.fleet.api.MaintenanceChange;
import pt.ua.workwheels.fleet.api.VehicleBusyException;
import pt.ua.workwheels.fleet.domain.VehicleVersionConflictException;

/** The maintenance moves are one attempt under a row lock; a conflict is never retried. */
class SystemFleetApiTest {
    private final VehicleService vehicles = mock(VehicleService.class);
    private final SystemFleetApi fleet = new SystemFleetApi(vehicles);
    private final UUID id = UUID.randomUUID();
    private final MaintenanceChange change = new MaintenanceChange(UUID.randomUUID(), "tech-1");

    @Test
    void aConflictIsReportedAsTheFleetApiBusyExceptionAfterOneAttempt() {
        doThrow(new VehicleVersionConflictException())
                .when(vehicles)
                .markUnderMaintenanceUnlessInUse(id, change);
        doThrow(new VehicleVersionConflictException()).when(vehicles).markUnderMaintenance(id);
        when(vehicles.releaseFromMaintenance(id, change))
                .thenThrow(new VehicleVersionConflictException());

        assertThatThrownBy(() -> fleet.markUnderMaintenanceUnlessInUse(id, change))
                .isInstanceOf(VehicleBusyException.class);
        assertThatThrownBy(() -> fleet.markUnderMaintenance(id))
                .isInstanceOf(VehicleBusyException.class);
        assertThatThrownBy(() -> fleet.releaseFromMaintenance(id, change))
                .isInstanceOf(VehicleBusyException.class);
        verify(vehicles, times(1)).markUnderMaintenanceUnlessInUse(id, change);
        verify(vehicles, times(1)).markUnderMaintenance(id);
        verify(vehicles, times(1)).releaseFromMaintenance(id, change);
    }
}
