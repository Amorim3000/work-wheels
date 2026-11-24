package pt.ua.workwheels.api;

import java.util.Comparator;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import pt.ua.workwheels.organization.api.Membership;
import pt.ua.workwheels.organization.api.MembershipService;

@RestController
@RequestMapping("/api/v1")
public class MeController {
    private final MembershipService memberships;

    public MeController(MembershipService memberships) {
        this.memberships = memberships;
    }

    @GetMapping("/me")
    public MeResponse me(Authentication authentication) {
        Jwt jwt = (Jwt) authentication.getPrincipal();
        // Authorities exist only for a provisioned subject (ProvisionedJwtConverter); the lookup is for the profile.
        Membership membership = memberships.findBySubject(jwt.getSubject())
                .orElseThrow(() -> new org.springframework.security.access.AccessDeniedException("No local membership exists for the authenticated subject"));
        var roles = authentication.getAuthorities().stream()
                .map(authority -> authority.getAuthority())
                .sorted(Comparator.naturalOrder())
                .toList();
        return new MeResponse(jwt.getSubject(), jwt.getClaimAsString("name"), jwt.getClaimAsString("email"), roles,
                new MeResponse.Organization(membership.organizationId(), membership.organizationName(), membership.departmentId(), membership.departmentName()));
    }
}
