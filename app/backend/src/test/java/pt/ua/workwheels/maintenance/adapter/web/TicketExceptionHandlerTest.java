package pt.ua.workwheels.maintenance.adapter.web;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import pt.ua.workwheels.maintenance.domain.UnresolvedTicketExistsException;

class TicketExceptionHandlerTest {
    @Test
    void aLostRaceWhoseWinnerVanishedIsARetryableConflictNotAServerError() {
        var response = new TicketExceptionHandler().lostRace(new UnresolvedTicketExistsException());

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(response.getBody().getProperties()).containsEntry("code", "TICKET_CONFLICT");
    }
}
