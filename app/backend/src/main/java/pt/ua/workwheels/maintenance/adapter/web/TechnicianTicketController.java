package pt.ua.workwheels.maintenance.adapter.web;

import java.util.List;
import java.util.UUID;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import pt.ua.workwheels.iam.Identity;
import pt.ua.workwheels.maintenance.application.TechnicianTicketService;

/**
 * WW-34. The role gate (technician only) lives in SecurityConfiguration. The technician is always
 * the caller's token subject; there is no parameter that names another one (BR17).
 */
@RestController
@RequestMapping("/api/v1/technician/tickets")
class TechnicianTicketController {
    private final TechnicianTicketService tickets;

    TechnicianTicketController(TechnicianTicketService tickets) {
        this.tickets = tickets;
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
}
