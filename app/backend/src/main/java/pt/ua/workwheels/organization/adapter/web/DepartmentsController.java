package pt.ua.workwheels.organization.adapter.web;

import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import pt.ua.workwheels.iam.Identity;
import pt.ua.workwheels.organization.Departments;
import pt.ua.workwheels.organization.MembershipAdministration;
import pt.ua.workwheels.organization.api.MembershipService;
import pt.ua.workwheels.organization.api.Role;
import pt.ua.workwheels.organization.domain.MembershipRefusal;
import pt.ua.workwheels.organization.domain.MembershipRefusal.Code;

/**
 * WW-22 departments and members of the caller's organization (contracts/departments-api.md). Route
 * gate: CLIENT_MANAGER only (SecurityConfiguration). The organization always comes from the
 * caller's client-manager membership, never from the request (FR-001, DEC-06).
 */
@RestController
@RequestMapping("/api/v1")
class DepartmentsController {
    record DepartmentRequest(String name) {}

    record DepartmentResponse(UUID id, String name, boolean isDefault) {}

    record PlacementRequest(UUID departmentId, List<Role> roles) {}

    private final Departments departments;
    private final MembershipAdministration administration;
    private final MembershipService memberships;

    DepartmentsController(
            Departments departments,
            MembershipAdministration administration,
            MembershipService memberships) {
        this.departments = departments;
        this.administration = administration;
        this.memberships = memberships;
    }

    @PostMapping("/departments")
    @ResponseStatus(HttpStatus.CREATED)
    DepartmentResponse create(@RequestBody DepartmentRequest request, Authentication auth) {
        var created =
                departments.create(organizationOf(auth), request == null ? null : request.name());
        return new DepartmentResponse(created.id(), created.name(), created.isDefault());
    }

    @GetMapping("/departments")
    List<DepartmentResponse> list(Authentication auth) {
        return departments.departmentsOf(organizationOf(auth)).stream()
                .map(d -> new DepartmentResponse(d.id(), d.name(), d.isDefault()))
                .toList();
    }

    @GetMapping("/memberships")
    List<MembershipAdministration.Member> members(Authentication auth) {
        return administration.list(organizationOf(auth));
    }

    @GetMapping("/memberships/{subject}")
    MembershipAdministration.Member member(@PathVariable String subject, Authentication auth) {
        return administration
                .find(organizationOf(auth), subject)
                .orElseThrow(
                        () -> new MembershipRefusal(Code.MEMBER_NOT_FOUND, "Member not found"));
    }

    /**
     * Declarative placement: the department and the EMPLOYEE role (D-WW22-01). The actor acts only
     * with the client-manager row of the policy on this route (FR-017).
     */
    @PutMapping("/memberships/{subject}")
    MembershipAdministration.Member place(
            @PathVariable String subject,
            @RequestBody PlacementRequest request,
            Authentication auth) {
        UUID organization = organizationOf(auth);
        if (request == null
                || request.departmentId() == null
                || request.roles() == null
                || request.roles().contains(null)
                || Set.copyOf(request.roles()).size() != request.roles().size()) {
            throw new MembershipRefusal(
                    Code.VALIDATION_FAILED,
                    "departmentId and roles without duplicates are required");
        }
        Set<Role> roles =
                request.roles().isEmpty()
                        ? EnumSet.noneOf(Role.class)
                        : EnumSet.copyOf(request.roles());
        return administration.apply(
                Identity.subject(auth),
                EnumSet.of(Role.CLIENT_MANAGER),
                organization,
                subject,
                request.departmentId(),
                roles);
    }

    private UUID organizationOf(Authentication auth) {
        return memberships
                .findBySubjectAndRole(Identity.subject(auth), Role.CLIENT_MANAGER)
                .map(m -> m.organizationId())
                .orElseThrow(() -> new AccessDeniedException("No client organization"));
    }
}
