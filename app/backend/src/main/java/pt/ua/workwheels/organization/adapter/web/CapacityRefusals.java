package pt.ua.workwheels.organization.adapter.web;

import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import pt.ua.workwheels.api.Problems;
import pt.ua.workwheels.organization.api.CapacityDecision;
import pt.ua.workwheels.organization.api.CapacityDecision.Outcome;
import pt.ua.workwheels.organization.domain.HubCapacityRefusedException;

/** One code per capacity refusal, shared by the hub and the rules APIs. */
final class CapacityRefusals {
    private CapacityRefusals() {}

    static ResponseEntity<ProblemDetail> response(HubCapacityRefusedException e, String subject) {
        CapacityDecision d = e.decision();
        String code =
                switch (d.outcome()) {
                    case HUB_FULL -> "HUB_FULL";
                    case BELOW_HUB_OCCUPANCY -> "HUB_CAPACITY_BELOW_OCCUPANCY";
                    case BELOW_RULE_CAPACITY -> "HUB_CAPACITY_BELOW_RULE";
                    case RULE_ABOVE_PHYSICAL -> "RULE_CAPACITY_ABOVE_PHYSICAL";
                    case BELOW_ALLOCATED_FLEET -> "HUB_CAPACITY_BELOW_FLEET";
                    default -> throw new IllegalStateException("Not a refusal: " + d.outcome());
                };
        ProblemDetail problem =
                Problems.of(
                        HttpStatus.CONFLICT,
                        code,
                        "The " + subject + " change was refused (" + code + ")");
        if (d.outcome() == Outcome.BELOW_ALLOCATED_FLEET) {
            problem.setProperty("sumEffectiveCapacity", d.sumEffectiveCapacity());
            problem.setProperty("allocatedVehicles", d.allocatedVehicles());
        }
        return ResponseEntity.status(HttpStatus.CONFLICT).body(problem);
    }
}
