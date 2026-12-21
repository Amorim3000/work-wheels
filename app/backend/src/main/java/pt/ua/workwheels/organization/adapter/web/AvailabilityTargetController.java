package pt.ua.workwheels.organization.adapter.web;

import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import java.math.BigDecimal;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import pt.ua.workwheels.organization.application.AvailabilityTargetService;
import pt.ua.workwheels.organization.application.AvailabilityTargetStore;
import pt.ua.workwheels.organization.domain.UseRulesValidationException;
import tools.jackson.databind.JsonNode;

/**
 * WW-90 Q-06: the operator's fleet manager reads and sets the contract availability target of a
 * client organization. The role gate is in SecurityConfiguration.
 */
@RestController
@RequestMapping("/api/v1/organizations/{organizationId}/availability-target")
class AvailabilityTargetController {
    record TargetResponse(UUID organizationId, BigDecimal targetPercent) {
        static TargetResponse of(AvailabilityTargetStore.Target target) {
            return new TargetResponse(target.organizationId(), target.targetPercent());
        }
    }

    private final AvailabilityTargetService targets;

    AvailabilityTargetController(AvailabilityTargetService targets) {
        this.targets = targets;
    }

    @ApiResponses({
        @ApiResponse(
                responseCode = "200",
                description = "The target; targetPercent is null when none is configured"),
        @ApiResponse(responseCode = "403", description = "ACCESS_DENIED: only a fleet manager"),
        @ApiResponse(responseCode = "404", description = "ORGANIZATION_NOT_FOUND")
    })
    @GetMapping
    TargetResponse target(@PathVariable UUID organizationId) {
        return TargetResponse.of(targets.target(organizationId));
    }

    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "The target as stored"),
        @ApiResponse(responseCode = "403", description = "ACCESS_DENIED: only a fleet manager"),
        @ApiResponse(responseCode = "404", description = "ORGANIZATION_NOT_FOUND"),
        @ApiResponse(
                responseCode = "422",
                description =
                        "VALIDATION_FAILED: targetPercent missing, not a number, outside 0-100 or with more than two decimals")
    })
    @PutMapping
    TargetResponse change(
            @PathVariable UUID organizationId, @RequestBody(required = false) JsonNode body) {
        if (body == null || !body.has("targetPercent")) {
            throw UseRulesValidationException.of(
                    "targetPercent", "is required: a number, or null for no target");
        }
        JsonNode value = body.get("targetPercent");
        if (!value.isNull() && !value.isNumber()) {
            throw UseRulesValidationException.of("targetPercent", "must be a number or null");
        }
        return TargetResponse.of(
                targets.change(organizationId, value.isNull() ? null : value.decimalValue()));
    }
}
