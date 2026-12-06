package pt.ua.workwheels.maintenance.adapter.web;

import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import pt.ua.workwheels.organization.api.MembershipService;
import pt.ua.workwheels.organization.api.Role;

/**
 * The people a ticket can be assigned to. The role gate (fleet manager only) lives in
 * SecurityConfiguration.
 */
@RestController
@RequestMapping("/api/v1/technicians")
class TechnicianController {
    private final MembershipService memberships;

    TechnicianController(MembershipService memberships) {
        this.memberships = memberships;
    }

    @GetMapping
    List<TechnicianResponse> list() {
        return memberships.findByRole(Role.TECHNICIAN).stream()
                .map(TechnicianResponse::of)
                .toList();
    }
}
