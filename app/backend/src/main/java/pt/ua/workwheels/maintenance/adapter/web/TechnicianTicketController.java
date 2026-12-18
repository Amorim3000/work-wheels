package pt.ua.workwheels.maintenance.adapter.web;

import java.util.List;
import java.util.UUID;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import pt.ua.workwheels.iam.Identity;
import pt.ua.workwheels.maintenance.application.StatusChange;
import pt.ua.workwheels.maintenance.application.TechnicianTicketService;
import pt.ua.workwheels.maintenance.application.TicketService;
import pt.ua.workwheels.maintenance.application.TicketWorkService;
import pt.ua.workwheels.maintenance.domain.FieldError;
import pt.ua.workwheels.maintenance.domain.TicketValidationException;
import pt.ua.workwheels.organization.api.PersonDirectory;

/**
 * WW-34. The role gate (technician only) lives in SecurityConfiguration. The technician is always
 * the caller's token subject; there is no parameter that names another one (BR17).
 */
@RestController
@RequestMapping("/api/v1/technician/tickets")
class TechnicianTicketController {
    private final TechnicianTicketService tickets;
    private final TicketWorkService work;
    private final TicketService views;
    private final PersonDirectory people;

    TechnicianTicketController(
            TechnicianTicketService tickets,
            TicketWorkService work,
            TicketService views,
            PersonDirectory people) {
        this.tickets = tickets;
        this.work = work;
        this.views = views;
        this.people = people;
    }

    @GetMapping
    List<TechnicianTicketResponse> mine(Authentication authentication) {
        return tickets.list(Identity.subject(authentication)).stream()
                .map(TechnicianTicketResponse::of)
                .toList();
    }

    @GetMapping("/{id}")
    TechnicianTicketResponse detail(@PathVariable UUID id, Authentication authentication) {
        return TechnicianTicketResponse.of(tickets.detail(id, Identity.subject(authentication)));
    }

    /**
     * WW-35: start work ({@code IN_PROGRESS}) or resolve ({@code RESOLVED}) the caller's ticket,
     * with the version last seen. PUT: the request is idempotent (W35-D1, W35-D2).
     */
    @PutMapping("/{id}/status")
    StatusChangeResponse changeStatus(
            @PathVariable UUID id,
            @RequestBody StatusRequest request,
            Authentication authentication) {
        if (request.version() == null) {
            throw new TicketValidationException(
                    List.of(new FieldError("version", "must be given")));
        }
        if (request.version() < 0) {
            throw new TicketValidationException(
                    List.of(new FieldError("version", "must be zero or more")));
        }
        StatusChange result =
                work.changeStatus(
                        id, Identity.subject(authentication), request.status(), request.version());
        return StatusChangeResponse.of(result, views.view(result.ticket()), people);
    }

    /** WW-35 AC5: every change of the caller's ticket, in the order of its versions. */
    @GetMapping("/{id}/history")
    List<TicketEventResponse> history(@PathVariable UUID id, Authentication authentication) {
        return TicketEventResponse.of(
                work.historyFor(id, Identity.subject(authentication)), people);
    }
}
