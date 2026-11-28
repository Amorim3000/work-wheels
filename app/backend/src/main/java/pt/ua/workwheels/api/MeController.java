package pt.ua.workwheels.api;

import java.util.Comparator;
import java.util.List;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import pt.ua.workwheels.iam.Identity;
import pt.ua.workwheels.organization.api.Membership;
import pt.ua.workwheels.organization.api.MembershipService;
import pt.ua.workwheels.organization.api.Role;

@RestController
@RequestMapping("/api/v1")
public class MeController {
    private final MembershipService memberships;

    public MeController(MembershipService memberships) {
        this.memberships = memberships;
    }

    @GetMapping("/me")
    public MeResponse me(Authentication authentication) {
        // Authorities exist only for a provisioned subject (ProvisionedJwtConverter); the lookup is
        // for the profile.
        List<Membership> held = memberships.findBySubject(Identity.subject(authentication));
        if (held.isEmpty()) {
            throw new org.springframework.security.access.AccessDeniedException(
                    "No local membership exists for the authenticated subject");
        }
        var roles =
                authentication.getAuthorities().stream()
                        .map(authority -> authority.getAuthority())
                        .sorted(Comparator.naturalOrder())
                        .toList();
        Membership membership = primary(held, roles);
        return new MeResponse(
                Identity.subject(authentication),
                Identity.claim(authentication, "name"),
                Identity.claim(authentication, "email"),
                roles,
                new MeResponse.Organization(
                        membership.organizationId(),
                        membership.organizationName(),
                        membership.departmentId(),
                        membership.departmentName()));
    }

    /**
     * `organization` describes one membership when several are held. Deterministic rule: among the
     * granted roles, the first of FLEET_MANAGER, CLIENT_MANAGER, EMPLOYEE, TECHNICIAN, ADMIN (ADMIN
     * has no organization, so it is last); with none granted, the first stored membership.
     */
    private static Membership primary(List<Membership> held, List<String> granted) {
        return PRECEDENCE.stream()
                .filter(role -> granted.contains(role.authority()))
                .flatMap(role -> held.stream().filter(m -> m.role() == role))
                .findFirst()
                .orElse(held.get(0));
    }

    private static final List<Role> PRECEDENCE =
            List.of(
                    Role.FLEET_MANAGER,
                    Role.CLIENT_MANAGER,
                    Role.EMPLOYEE,
                    Role.TECHNICIAN,
                    Role.ADMIN);
}
