package pt.ua.workwheels.organization.web;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import pt.ua.workwheels.iam.Identity;
import pt.ua.workwheels.organization.InvitationService;
import pt.ua.workwheels.organization.Organizations;
import pt.ua.workwheels.organization.api.MembershipService;
import pt.ua.workwheels.organization.api.Role;
import pt.ua.workwheels.organization.api.TenantContext;

/**
 * Minimal provisioning surface for WW-25; role gates are in SecurityConfiguration,
 * who-may-invite-whom in the service.
 */
@RestController
@RequestMapping("/api/v1")
class ProvisioningController {
    record InvitationRequest(
            @NotBlank @Email @Size(max = 254) String email,
            @NotBlank @Size(max = 120) String name,
            @NotNull Role role,
            UUID organizationId,
            UUID departmentId) {
        /**
         * An invitation states who gets access, so a field outside this contract refuses the whole
         * request (400) instead of being dropped (WW-85, PO decision). Only here: the rest of the
         * API keeps ignoring unknown fields.
         */
        @JsonAnySetter
        void refuseUnknownField(String name, Object value) {
            throw new IllegalArgumentException("Unknown field in an invitation");
        }
    }

    record OrganizationRequest(@NotBlank @Size(max = 120) String name) {}

    private final InvitationService invitations;
    private final Organizations organizations;
    private final MembershipService memberships;

    ProvisioningController(
            InvitationService invitations,
            Organizations organizations,
            MembershipService memberships) {
        this.invitations = invitations;
        this.organizations = organizations;
        this.memberships = memberships;
    }

    @PostMapping("/invitations")
    @ResponseStatus(HttpStatus.CREATED)
    InvitationService.Created invite(
            @Valid @RequestBody InvitationRequest request, Authentication authentication) {
        Set<Role> roles = roles(authentication);
        java.util.function.Supplier<InvitationService.Created> invite =
                () ->
                        invitations.invite(
                                Identity.subject(authentication),
                                roles,
                                new InvitationService.Command(
                                        request.email(),
                                        request.name(),
                                        request.role(),
                                        request.organizationId(),
                                        request.departmentId()));
        // ADMIN has no tenant scope, and the targets the policy allows it (the operator's
        // organization for FLEET_MANAGER, any client organization for CLIENT_MANAGER) are across
        // organizations by definition: its invitation runs in the system scope (research R6). Every
        // other inviter keeps its own scope.
        if (TenantContext.current() == null && roles.contains(Role.ADMIN)) {
            return TenantContext.system(invite);
        }
        return invite.get();
    }

    @PostMapping("/organizations")
    @ResponseStatus(HttpStatus.CREATED)
    Organizations.OrganizationView createOrganization(
            @Valid @RequestBody OrganizationRequest request) {
        return organizations.createClient(request.name());
    }

    @GetMapping("/organizations")
    List<Organizations.OrganizationView> list(Authentication authentication) {
        if (roles(authentication).contains(Role.FLEET_MANAGER)) {
            return organizations.list(null);
        }
        if (roles(authentication).contains(Role.ADMIN)) {
            return organizations.listClients();
        }
        // A client manager only ever sees their own organization; a membership without one sees
        // nothing.
        UUID own =
                memberships
                        .findBySubjectAndRole(Identity.subject(authentication), Role.CLIENT_MANAGER)
                        .map(m -> m.organizationId())
                        .orElse(null);
        return own == null ? List.of() : organizations.list(own);
    }

    private static Set<Role> roles(Authentication authentication) {
        Set<Role> roles = EnumSet.noneOf(Role.class);
        authentication
                .getAuthorities()
                .forEach(a -> {
                    for (Role role : Role.values()) {
                        if (role.authority().equals(a.getAuthority())) {
                            roles.add(role);
                        }
                    }
                });
        return roles;
    }
}
