package pt.ua.workwheels.maintenance.adapter.web;

import java.util.List;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import pt.ua.workwheels.organization.api.Membership;
import pt.ua.workwheels.organization.api.MembershipService;
import pt.ua.workwheels.organization.api.PersonDirectory;
import pt.ua.workwheels.organization.api.Role;

/**
 * The people a ticket can be assigned to. The role gate (fleet manager only) lives in
 * SecurityConfiguration.
 */
@RestController
@RequestMapping("/api/v1/technicians")
class TechnicianController {
    private final MembershipService memberships;
    private final PersonDirectory people;

    TechnicianController(MembershipService memberships, PersonDirectory people) {
        this.memberships = memberships;
        this.people = people;
    }

    @GetMapping
    List<TechnicianResponse> list() {
        List<Membership> technicians = memberships.findOperatorMembersByRole(Role.TECHNICIAN);
        Map<String, String> names =
                people.displayNames(technicians.stream().map(Membership::subject).toList());
        return technicians.stream()
                .map(m -> TechnicianResponse.of(m, names.get(m.subject())))
                .toList();
    }
}
