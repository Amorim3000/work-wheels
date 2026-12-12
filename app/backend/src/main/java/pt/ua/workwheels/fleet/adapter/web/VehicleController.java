package pt.ua.workwheels.fleet.adapter.web;

import java.net.URI;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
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
import pt.ua.workwheels.api.Problems;
import pt.ua.workwheels.fleet.api.PlacementResult;
import pt.ua.workwheels.fleet.application.VehicleService;
import pt.ua.workwheels.fleet.domain.FieldError;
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
    ResponseEntity<VehicleResponse> register(
            @RequestBody VehicleRequest request, Authentication authentication) {
        VehicleResponse created =
                VehicleResponse.of(
                        vehicles.register(
                                request.identifier(),
                                request.type(),
                                request.attributes(),
                                Identity.subject(authentication)));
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

    /** Lifecycle operations (WW-91, contract C1): the optimistic version is mandatory. */
    record VersionRequest(Long version) {}

    @PostMapping("/{id}/activate")
    VehicleResponse activate(
            @PathVariable UUID id,
            @RequestBody VersionRequest request,
            Authentication authentication) {
        return VehicleResponse.of(
                vehicles.activate(id, request.version(), Identity.subject(authentication)));
    }

    @PostMapping("/{id}/deactivate")
    VehicleResponse deactivate(
            @PathVariable UUID id,
            @RequestBody VersionRequest request,
            Authentication authentication) {
        return VehicleResponse.of(
                vehicles.deactivate(id, request.version(), Identity.subject(authentication)));
    }

    @PostMapping("/{id}/retire")
    VehicleResponse retire(
            @PathVariable UUID id,
            @RequestBody VersionRequest request,
            Authentication authentication) {
        return VehicleResponse.of(
                vehicles.retire(id, request.version(), Identity.subject(authentication)));
    }

    @PostMapping("/{id}/confirm-removal")
    VehicleResponse confirmRemoval(
            @PathVariable UUID id,
            @RequestBody VersionRequest request,
            Authentication authentication) {
        return VehicleResponse.of(
                vehicles.confirmRemoval(id, request.version(), Identity.subject(authentication)));
    }

    record PlacementRequest(String hubId) {}

    record PlacementResponse(UUID vehicleId, UUID currentHubId) {}

    /**
     * Initial placement (WW-105, FR-010): from the operator's location to a hub of the vehicle's
     * organization, under BR11. A malformed hub id cannot name a hub: 404, like an unknown one.
     */
    @PutMapping("/{id}/current-hub")
    ResponseEntity<?> placeAtHub(@PathVariable UUID id, @RequestBody PlacementRequest request) {
        String raw = request == null || request.hubId() == null ? "" : request.hubId().strip();
        if (raw.isEmpty()) {
            ProblemDetail problem =
                    Problems.of(
                            HttpStatus.UNPROCESSABLE_CONTENT,
                            "VALIDATION_FAILED",
                            "Placement data is invalid");
            problem.setProperty("fields", List.of(new FieldError("hubId", "is required")));
            return ResponseEntity.unprocessableContent().body(problem);
        }
        UUID hubId;
        try {
            hubId = UUID.fromString(raw);
        } catch (IllegalArgumentException e) {
            hubId = null; // malformed id: the same not found as an unknown hub
        }
        if (hubId == null) {
            return Problems.response(HttpStatus.NOT_FOUND, "HUB_NOT_FOUND", "Hub not found");
        }
        PlacementResult result = vehicles.placeFromOperatorLocation(id, hubId);
        return switch (result.outcome()) {
            case PLACED -> ResponseEntity.ok(new PlacementResponse(id, hubId));
            case VEHICLE_NOT_FOUND ->
                    Problems.response(
                            HttpStatus.NOT_FOUND, "VEHICLE_NOT_FOUND", "Vehicle not found");
            case HUB_NOT_FOUND ->
                    Problems.response(HttpStatus.NOT_FOUND, "HUB_NOT_FOUND", "Hub not found");
            case HUB_FULL ->
                    Problems.response(
                            HttpStatus.CONFLICT,
                            "HUB_FULL",
                            "The hub has no free place (its vehicles reach its effective capacity)");
            case VEHICLE_NOT_PLACEABLE ->
                    Problems.response(
                            HttpStatus.CONFLICT,
                            "VEHICLE_NOT_PLACEABLE",
                            "Only an allocated vehicle at the operator's location and not in a trip can be placed at a hub of its organization");
        };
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
