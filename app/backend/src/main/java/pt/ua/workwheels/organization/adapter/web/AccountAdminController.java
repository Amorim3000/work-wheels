package pt.ua.workwheels.organization.adapter.web;

import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import pt.ua.workwheels.iam.Identity;
import pt.ua.workwheels.organization.AccountAdministration;
import pt.ua.workwheels.organization.api.Role;
import pt.ua.workwheels.organization.domain.MembershipRefusal;
import pt.ua.workwheels.organization.domain.MembershipRefusal.Code;

/**
 * WW-86 platform administration of accounts (contracts/admin-accounts.md). Route gate
 * (SecurityConfiguration): {@code PUT /api/v1/admin/accounts/{subject}/roles} for ADMIN and
 * FLEET_MANAGER, every other {@code /api/v1/admin/**} route for ADMIN only. Subjects are the
 * immutable Authentik {@code sub}, never an e-mail. Responses carry no booking, trip or other
 * business data.
 */
@RestController
@RequestMapping("/api/v1/admin/accounts")
class AccountAdminController {
    private static final Set<String> STATUSES =
            Set.of("ACTIVE", "PENDING", "EXPIRED", "DEACTIVATED", "DEACTIVATED_SYNC_PENDING");

    record RolesRequest(List<Role> roles) {}

    private final AccountAdministration accounts;

    AccountAdminController(AccountAdministration accounts) {
        this.accounts = accounts;
    }

    @GetMapping
    AccountAdministration.Page list(
            @RequestParam(required = false) String query,
            @RequestParam(required = false) String status,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        if (status != null && !status.isBlank() && !STATUSES.contains(status)) {
            throw new MembershipRefusal(
                    Code.VALIDATION_FAILED, "status must be one of " + STATUSES, "status");
        }
        if (page < 0 || size < 1 || size > 100) {
            throw new MembershipRefusal(
                    Code.VALIDATION_FAILED, "page must be at least 0 and size 1 to 100", "page");
        }
        if (query != null && query.length() > 200) {
            throw new MembershipRefusal(
                    Code.VALIDATION_FAILED, "query is at most 200 characters", "query");
        }
        return accounts.list(query, status == null || status.isBlank() ? null : status, page, size);
    }

    @PostMapping("/{subject}/deactivation")
    AccountAdministration.Deactivation deactivate(
            @PathVariable String subject, Authentication auth) {
        return accounts.deactivate(Identity.subject(auth), subject);
    }

    @PutMapping("/{subject}/roles")
    AccountAdministration.RoleChange changeRoles(
            @PathVariable String subject, @RequestBody RolesRequest request, Authentication auth) {
        if (request == null
                || request.roles() == null
                || request.roles().contains(null)
                || Set.copyOf(request.roles()).size() != request.roles().size()) {
            throw new MembershipRefusal(
                    Code.VALIDATION_FAILED, "roles without duplicates is required", "roles");
        }
        Set<Role> roles =
                request.roles().isEmpty()
                        ? EnumSet.noneOf(Role.class)
                        : EnumSet.copyOf(request.roles());
        return accounts.changeRoles(Identity.subject(auth), actorRoles(auth), subject, roles);
    }

    /** The roles granted to this request by the role gate, never the token's claims. */
    private static Set<Role> actorRoles(Authentication auth) {
        Set<String> granted =
                auth.getAuthorities().stream()
                        .map(GrantedAuthority::getAuthority)
                        .collect(Collectors.toSet());
        Set<Role> roles = EnumSet.noneOf(Role.class);
        for (Role role : Role.values()) {
            if (granted.contains(role.authority())) {
                roles.add(role);
            }
        }
        return roles;
    }
}
