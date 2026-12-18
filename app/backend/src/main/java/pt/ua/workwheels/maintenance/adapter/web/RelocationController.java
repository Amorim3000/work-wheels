package pt.ua.workwheels.maintenance.adapter.web;

import java.time.Instant;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import pt.ua.workwheels.iam.Identity;
import pt.ua.workwheels.maintenance.application.CreateRelocationCommand;
import pt.ua.workwheels.maintenance.application.RelocationResult;
import pt.ua.workwheels.maintenance.application.RelocationService;
import pt.ua.workwheels.maintenance.application.RelocationView;

/**
 * WW-33. The role gates live in SecurityConfiguration: only a fleet manager creates; a technician
 * reads only the relocations assigned to them. Assignment, start and completion are the ticket's
 * own endpoints.
 */
@RestController
@RequestMapping("/api/v1/relocations")
class RelocationController {
    private final RelocationService relocations;

    RelocationController(RelocationService relocations) {
        this.relocations = relocations;
    }

    record RelocationRequest(
            UUID vehicleId,
            UUID originHubId,
            UUID destinationHubId,
            String priority,
            String description) {}

    record RelocationResponse(
            UUID ticketId,
            UUID vehicleId,
            String vehicleIdentifier,
            UUID originHubId,
            String originHubName,
            UUID destinationHubId,
            String destinationHubName,
            UUID currentHubId,
            String currentHubName,
            String ticketStatus,
            String assignee,
            String priority,
            Instant deadline,
            Instant createdAt) {
        static RelocationResponse of(RelocationView view) {
            return new RelocationResponse(
                    view.ticket().id(),
                    view.ticket().vehicleId(),
                    view.vehicleIdentifier(),
                    view.route().originHubId(),
                    view.originHubName(),
                    view.route().destinationHubId(),
                    view.destinationHubName(),
                    view.currentHubId(),
                    view.currentHubName(),
                    view.ticket().status().name(),
                    view.ticket().assigneeSubject(),
                    view.ticket().priority().name(),
                    view.ticket().deadline(),
                    view.ticket().createdAt());
        }
    }

    /** 201 for a new relocation; 200 with the existing one for the same vehicle and route (Q6). */
    @PostMapping
    ResponseEntity<RelocationResponse> create(
            @RequestBody RelocationRequest request, Authentication authentication) {
        RelocationResult result =
                relocations.create(
                        new CreateRelocationCommand(
                                request.vehicleId(),
                                request.originHubId(),
                                request.destinationHubId(),
                                request.priority(),
                                request.description(),
                                Identity.subject(authentication)));
        return ResponseEntity.status(result.created() ? HttpStatus.CREATED : HttpStatus.OK)
                .body(RelocationResponse.of(result.relocation()));
    }

    @GetMapping("/{ticketId}")
    RelocationResponse find(@PathVariable UUID ticketId, Authentication authentication) {
        boolean fleetManager =
                authentication.getAuthorities().stream()
                        .map(GrantedAuthority::getAuthority)
                        .anyMatch("ROLE_FLEET_MANAGER"::equals);
        return RelocationResponse.of(
                relocations.find(ticketId, fleetManager ? null : Identity.subject(authentication)));
    }
}
