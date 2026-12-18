package pt.ua.workwheels.maintenance.adapter.web;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import pt.ua.workwheels.iam.Identity;
import pt.ua.workwheels.maintenance.application.OpenResult;
import pt.ua.workwheels.maintenance.application.OpenTicketCommand;
import pt.ua.workwheels.maintenance.application.TicketService;
import pt.ua.workwheels.maintenance.application.TicketWorkService;
import pt.ua.workwheels.maintenance.domain.FieldError;
import pt.ua.workwheels.maintenance.domain.TicketKind;
import pt.ua.workwheels.maintenance.domain.TicketValidationException;
import pt.ua.workwheels.organization.api.PersonDirectory;
import pt.ua.workwheels.telemetry.api.CategorySeverity;
import pt.ua.workwheels.telemetry.api.FaultCategories;

/** The role gate (fleet manager only) lives in SecurityConfiguration. */
@RestController
@RequestMapping("/api/v1/tickets")
class TicketController {
    private final TicketService tickets;
    private final TicketWorkService work;
    private final PersonDirectory people;

    TicketController(TicketService tickets, TicketWorkService work, PersonDirectory people) {
        this.tickets = tickets;
        this.work = work;
        this.people = people;
    }

    /**
     * 201 for a new ticket; 200 with the existing ticket when one is already unresolved (BR6),
     * raised to the stricter priority or blocking flag of this request (D8). {@code outcome} tells
     * which of the three happened.
     */
    @PostMapping
    ResponseEntity<TicketResponse> open(
            @RequestBody TicketRequest request, Authentication authentication) {
        List<FieldError> missing = new ArrayList<>();
        if (request.vehicleId() == null) {
            missing.add(new FieldError("vehicleId", "must be given"));
        }
        if (request.blocking() == null) {
            missing.add(new FieldError("blocking", "must be given"));
        }
        // WW-33: a relocation needs a route, so it is only opened with POST /api/v1/relocations.
        if (TicketKind.RELOCATION.name().equals(request.kind())) {
            missing.add(new FieldError("kind", "relocations are opened with /api/v1/relocations"));
        }
        if (!missing.isEmpty()) {
            throw new TicketValidationException(missing);
        }
        OpenResult result =
                tickets.open(
                        new OpenTicketCommand(
                                request.vehicleId(),
                                request.kind(),
                                request.priority(),
                                request.blocking(),
                                request.faultCategory(),
                                request.description(),
                                Identity.subject(authentication)));
        TicketResponse body =
                TicketResponse.of(tickets.view(result.ticket())).withOutcome(outcomeOf(result));
        // No Location header: there is no GET by id, so it would point at a route that answers 403.
        return result.created()
                ? ResponseEntity.status(HttpStatus.CREATED).body(body)
                : ResponseEntity.ok(body);
    }

    private static String outcomeOf(OpenResult result) {
        if (result.created()) {
            return "CREATED";
        }
        return result.escalated() ? "ESCALATED" : "EXISTING";
    }

    /** The fault categories a repair ticket may use, from the telemetry catalogue. */
    @GetMapping("/categories")
    List<CategorySeverity> categories() {
        return FaultCategories.categories();
    }

    @GetMapping
    List<TicketResponse> list() {
        return tickets.listUnresolved().stream().map(TicketResponse::of).toList();
    }

    @PutMapping("/{id}/assignee")
    TicketResponse assign(
            @PathVariable UUID id,
            @RequestBody AssignRequest request,
            Authentication authentication) {
        if (request.version() == null) {
            throw new TicketValidationException(
                    List.of(new FieldError("version", "must be given")));
        }
        return TicketResponse.of(
                tickets.view(
                        tickets.assign(
                                id,
                                request.technician(),
                                request.version(),
                                Identity.subject(authentication))));
    }

    /** WW-35 AC5 (W35-D9): the history of any ticket, for the operator. */
    @GetMapping("/{id}/history")
    List<TicketEventResponse> history(@PathVariable UUID id) {
        return TicketEventResponse.of(work.history(id), people);
    }
}
