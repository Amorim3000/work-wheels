package pt.ua.workwheels.fleet.adapter.web;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import pt.ua.workwheels.fleet.application.VehicleAllocationService;
import pt.ua.workwheels.fleet.domain.FieldError;
import pt.ua.workwheels.fleet.domain.VehicleValidationException;
import pt.ua.workwheels.iam.Identity;
import tools.jackson.databind.JsonNode;

/**
 * WW-13. The path sits under organizations for the caller; fleet owns the operation. The gate
 * (fleet manager only) lives in SecurityConfiguration.
 */
@RestController
class VehicleAllocationController {
    /**
     * The most one atomic operation takes: each vehicle holds a lock until commit. Measured locally
     * (2026-12-13): 1 000 take about 2 s; 10 000 took 75 s and outgrew PostgreSQL's default shared
     * lock table of about 6 400 entries. A larger fleet is allocated in several operations.
     */
    static final int MAX_VEHICLES = 1_000;

    private final VehicleAllocationService allocation;

    VehicleAllocationController(VehicleAllocationService allocation) {
        this.allocation = allocation;
    }

    record AllocationWarning(
            String code, String detail, long sumEffectiveCapacity, int allocatedVehicles) {}

    record AllocationResponse(
            UUID organizationId,
            List<UUID> allocatedVehicleIds,
            int allocatedCount,
            int allocatedVehiclesTotal,
            List<AllocationWarning> warnings) {}

    record VehiclePoolResponse(int availableVehicles) {}

    /** What the pool could give now; the allocation is what decides. */
    @GetMapping("/api/v1/vehicle-pool")
    VehiclePoolResponse pool() {
        return new VehiclePoolResponse(allocation.availableInPool());
    }

    @PostMapping("/api/v1/organizations/{id}/vehicle-allocations")
    AllocationResponse allocate(
            @PathVariable UUID id, @RequestBody JsonNode body, Authentication authentication) {
        // Read as JSON so that 1.5, "1" or true are refused instead of converted.
        List<FieldError> errors = new ArrayList<>();
        Integer count = wholeNumber(body, "vehicleCount", 1, MAX_VEHICLES, errors);
        if (count == null && errors.isEmpty()) {
            errors.add(new FieldError("vehicleCount", "is required"));
        }
        Integer expected =
                wholeNumber(body, "expectedAllocatedCount", 0, Integer.MAX_VALUE, errors);
        if (!errors.isEmpty()) {
            throw new VehicleValidationException(errors);
        }
        var result = allocation.allocate(id, count, expected, Identity.subject(authentication));
        return new AllocationResponse(
                id,
                result.vehicleIds(),
                result.vehicleIds().size(),
                result.allocatedVehiclesTotal(),
                warnings(result));
    }

    /** Null when absent; a field error when present and not a whole number in range. */
    private static Integer wholeNumber(
            JsonNode body, String field, int min, int max, List<FieldError> errors) {
        JsonNode value = body.get(field);
        if (value == null || value.isNull()) {
            return null;
        }
        if (value.isIntegralNumber()
                && value.canConvertToInt()
                && value.intValue() >= min
                && value.intValue() <= max) {
            return value.intValue();
        }
        errors.add(new FieldError(field, "must be a whole number from " + min + " to " + max));
        return null;
    }

    private static List<AllocationWarning> warnings(VehicleAllocationService.Allocation result) {
        if (!result.decision().marginWarning()) {
            return List.of();
        }
        long places = result.decision().sumEffectiveCapacity();
        int total = result.allocatedVehiclesTotal();
        return List.of(
                new AllocationWarning(
                        "HUB_MARGIN_LOW",
                        "Fewer than the margin of places would stay free: "
                                + places
                                + " effective places for "
                                + total
                                + " allocated vehicles",
                        places,
                        total));
    }
}
