package pt.ua.workwheels.organization.adapter.web;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import pt.ua.workwheels.api.Problems;
import pt.ua.workwheels.organization.api.CapacityDecision.Outcome;
import pt.ua.workwheels.organization.api.DepartmentNotFoundException;
import pt.ua.workwheels.organization.domain.HubCapacityRefusedException;
import pt.ua.workwheels.organization.domain.HubNotFoundException;
import pt.ua.workwheels.organization.domain.QuotaAboveAllocationException;
import pt.ua.workwheels.organization.domain.UseRulesNotFoundException;
import pt.ua.workwheels.organization.domain.UseRulesValidationException;
import pt.ua.workwheels.organization.domain.UseRulesVersionConflictException;

/**
 * RFC 9457 Problem Details with the XD-14 codes of contracts/rules-http-api.md. Unknown, malformed
 * and other-organization ids get the same body.
 */
@RestControllerAdvice(assignableTypes = RulesController.class)
class RulesExceptionHandler {
    @ExceptionHandler(UseRulesValidationException.class)
    ResponseEntity<ProblemDetail> validation(UseRulesValidationException e) {
        ProblemDetail problem =
                Problems.of(
                        HttpStatus.UNPROCESSABLE_CONTENT,
                        "VALIDATION_FAILED",
                        "Rules of use input is invalid");
        problem.setProperty("fields", e.fields());
        return ResponseEntity.unprocessableContent().body(problem);
    }

    @ExceptionHandler(DepartmentNotFoundException.class)
    ResponseEntity<ProblemDetail> department(DepartmentNotFoundException e) {
        return departmentNotFound();
    }

    @ExceptionHandler(UseRulesNotFoundException.class)
    ResponseEntity<ProblemDetail> organization(UseRulesNotFoundException e) {
        return Problems.response(
                HttpStatus.NOT_FOUND, "ORGANIZATION_NOT_FOUND", "Organization not found");
    }

    @ExceptionHandler(HubNotFoundException.class)
    ResponseEntity<ProblemDetail> hub(HubNotFoundException e) {
        return hubNotFound();
    }

    /** A malformed path id is an unknown id: the same 404 as for the resource it names. */
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    ResponseEntity<ProblemDetail> malformedId(
            MethodArgumentTypeMismatchException e, HttpServletRequest request) {
        String path = request.getRequestURI();
        if (path.contains("/departments/")) {
            return departmentNotFound();
        }
        if (path.contains("/hubs/")) {
            return hubNotFound();
        }
        return organization(new UseRulesNotFoundException());
    }

    @ExceptionHandler(QuotaAboveAllocationException.class)
    ResponseEntity<ProblemDetail> aboveAllocation(QuotaAboveAllocationException e) {
        ProblemDetail problem =
                Problems.of(HttpStatus.CONFLICT, "QUOTA_ABOVE_ALLOCATION", e.getMessage());
        problem.setProperty("allocatedVehicles", e.allocatedVehicles());
        return ResponseEntity.status(HttpStatus.CONFLICT).body(problem);
    }

    @ExceptionHandler(UseRulesVersionConflictException.class)
    ResponseEntity<ProblemDetail> versionConflict(UseRulesVersionConflictException e) {
        return Problems.response(HttpStatus.CONFLICT, "USE_RULES_VERSION_CONFLICT", e.getMessage());
    }

    /** WW-105's outcomes of changeRuleCapacity, mapped to the codes of FR-014/FR-015. */
    @ExceptionHandler(HubCapacityRefusedException.class)
    ResponseEntity<ProblemDetail> capacityRefused(HubCapacityRefusedException e) {
        var d = e.decision();
        String code =
                switch (d.outcome()) {
                    case RULE_ABOVE_PHYSICAL -> "RULE_CAPACITY_ABOVE_PHYSICAL";
                    case BELOW_HUB_OCCUPANCY -> "HUB_CAPACITY_BELOW_OCCUPANCY";
                    case BELOW_ALLOCATED_FLEET -> "HUB_CAPACITY_BELOW_FLEET";
                    default ->
                            throw new IllegalStateException("Not a rule refusal: " + d.outcome());
                };
        ProblemDetail problem =
                Problems.of(
                        HttpStatus.CONFLICT,
                        code,
                        "The rule capacity change was refused (" + code + ")");
        if (d.outcome() == Outcome.BELOW_ALLOCATED_FLEET) {
            problem.setProperty("sumEffectiveCapacity", d.sumEffectiveCapacity());
            problem.setProperty("allocatedVehicles", d.allocatedVehicles());
        }
        return ResponseEntity.status(HttpStatus.CONFLICT).body(problem);
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    ResponseEntity<ProblemDetail> unreadable(HttpMessageNotReadableException e) {
        return Problems.response(
                HttpStatus.BAD_REQUEST,
                "MALFORMED_REQUEST",
                "The request body is not valid JSON of the expected shape");
    }

    private static ResponseEntity<ProblemDetail> departmentNotFound() {
        return Problems.response(
                HttpStatus.NOT_FOUND, "DEPARTMENT_NOT_FOUND", "Department not found");
    }

    private static ResponseEntity<ProblemDetail> hubNotFound() {
        return Problems.response(HttpStatus.NOT_FOUND, "HUB_NOT_FOUND", "Hub not found");
    }
}
