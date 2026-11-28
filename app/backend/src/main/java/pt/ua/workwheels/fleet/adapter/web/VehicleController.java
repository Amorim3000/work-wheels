package pt.ua.workwheels.fleet.adapter.web;

import java.net.URI;
import java.util.List;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import pt.ua.workwheels.fleet.application.VehicleService;
import pt.ua.workwheels.iam.Identity;
import pt.ua.workwheels.organization.api.MembershipService;
import pt.ua.workwheels.organization.api.Role;

/**
 * Role gates (create/edit: fleet manager; read: fleet or client manager) live in
 * SecurityConfiguration.
 */
@RestController
@RequestMapping("/api/v1/vehicles")
class VehicleController {
    private static final String FLEET_MANAGER = "ROLE_FLEET_MANAGER";
    private final VehicleService vehicles;
    private final MembershipService memberships;

    VehicleController(VehicleService vehicles, MembershipService memberships) {
        this.vehicles = vehicles;
        this.memberships = memberships;
    }

    @PostMapping
    ResponseEntity<VehicleResponse> register(@RequestBody VehicleRequest request) {
        VehicleResponse created =
                VehicleResponse.of(
                        vehicles.register(
                                request.identifier(), request.type(), request.attributes()));
        return ResponseEntity.created(URI.create("/api/v1/vehicles/" + created.id())).body(created);
    }

    @PutMapping("/{id}")
    VehicleResponse edit(@PathVariable UUID id, @RequestBody VehicleRequest request) {
        return VehicleResponse.of(
                vehicles.edit(
                        id,
                        request.identifier(),
                        request.type(),
                        request.attributes(),
                        request.version()));
    }

    @GetMapping
    List<VehicleResponse> list(Authentication authentication) {
        return vehicles.list(organizationScope(authentication)).stream()
                .map(VehicleResponse::of)
                .toList();
    }

    @GetMapping("/{id}")
    VehicleResponse get(@PathVariable UUID id, Authentication authentication) {
        return VehicleResponse.of(vehicles.get(id, organizationScope(authentication)));
    }

    /**
     * Scope rule for an identity holding several roles: FLEET_MANAGER wins (every vehicle, null
     * scope); otherwise the organization of the CLIENT_MANAGER membership. Other memberships
     * (employee, technician) never widen or choose the scope.
     */
    private UUID organizationScope(Authentication authentication) {
        if (authentication.getAuthorities().stream()
                .anyMatch(a -> FLEET_MANAGER.equals(a.getAuthority()))) {
            return null;
        }
        String subject = Identity.subject(authentication);
        // A null scope means "every organization", so a membership without one must never reach the
        // service.
        return memberships
                .findBySubjectAndRole(subject, Role.CLIENT_MANAGER)
                .map(m -> m.organizationId())
                .orElseThrow(() ->
                        new AccessDeniedException(
                                "No organization membership exists for the authenticated subject"));
    }
}
