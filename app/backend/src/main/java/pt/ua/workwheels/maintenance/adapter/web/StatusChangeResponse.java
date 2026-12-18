package pt.ua.workwheels.maintenance.adapter.web;

import java.util.List;
import pt.ua.workwheels.maintenance.application.StatusChange;
import pt.ua.workwheels.maintenance.application.TicketView;
import pt.ua.workwheels.organization.api.PersonDirectory;

/**
 * WW-35 answer to a status change. {@code change} is the history row written, null for a repeat
 * (W35-D2). {@code vehicleRelease} is set only when this request resolved the ticket (BR18); {@code
 * vehicleState} and {@code vehicleActive} describe the vehicle after the change.
 */
record StatusChangeResponse(
        TicketResponse ticket,
        TicketEventResponse change,
        String vehicleRelease,
        String vehicleState,
        Boolean vehicleActive) {
    static StatusChangeResponse of(StatusChange result, TicketView ticket, PersonDirectory people) {
        TicketEventResponse change =
                result.recorded() == null
                        ? null
                        : TicketEventResponse.of(
                                result.recorded(),
                                TicketEventResponse.names(List.of(result.recorded()), people));
        return new StatusChangeResponse(
                TicketResponse.of(ticket),
                change,
                result.release() == null ? null : result.release().name(),
                result.vehicle() == null ? null : result.vehicle().state(),
                result.vehicle() == null ? null : result.vehicle().active());
    }
}
