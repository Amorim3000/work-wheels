package pt.ua.workwheels.maintenance.adapter.web;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import pt.ua.workwheels.fleet.api.VehicleBusyException;
import pt.ua.workwheels.maintenance.domain.TicketVersionConflictException;
import pt.ua.workwheels.maintenance.domain.UnresolvedTicketExistsException;

class TicketExceptionHandlerTest {
    @Test
    void aLostRaceWhoseWinnerVanishedIsARetryableConflictNotAServerError() {
        var response = new TicketExceptionHandler().lostRace(new UnresolvedTicketExistsException());

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(response.getBody().getProperties()).containsEntry("code", "TICKET_CONFLICT");
    }

    @Test
    void aVehicleThatStaysBusyIsARetryableConflictNotAServerError() {
        var response = new TicketExceptionHandler().vehicleBusy(new VehicleBusyException());

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(response.getBody().getProperties()).containsEntry("code", "VEHICLE_BUSY");
        assertThat(response.getBody().getDetail()).contains("saved");
    }

    @Test
    void aVersionConflictCarriesTheStoredVersionSoTheClientCanReload() {
        var response =
                new TicketExceptionHandler().versionConflict(new TicketVersionConflictException(7));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(response.getBody().getProperties())
                .containsEntry("code", "TICKET_VERSION_CONFLICT")
                .containsEntry("currentVersion", 7L);
    }
}
