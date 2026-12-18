package pt.ua.workwheels.fleet.adapter.web;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import pt.ua.workwheels.api.Problems;
import pt.ua.workwheels.fleet.domain.AllocationRefusedException;
import pt.ua.workwheels.fleet.domain.VehicleHasUnresolvedTicketsException;
import pt.ua.workwheels.fleet.domain.VehicleIdentifierTakenException;
import pt.ua.workwheels.fleet.domain.VehicleLifecycleConflictException;
import pt.ua.workwheels.fleet.domain.VehicleNotEditableException;
import pt.ua.workwheels.fleet.domain.VehicleNotFoundException;
import pt.ua.workwheels.fleet.domain.VehicleState;
import pt.ua.workwheels.fleet.domain.VehicleTypeLockedException;
import pt.ua.workwheels.fleet.domain.VehicleValidationException;
import pt.ua.workwheels.fleet.domain.VehicleVersionConflictException;

/**
 * RFC 9457 Problem Details (see {@link Problems}); validation adds the `fields` extension member.
 */
@RestControllerAdvice(
        assignableTypes = {VehicleController.class, VehicleAllocationController.class})
class VehicleExceptionHandler {
    @ExceptionHandler(VehicleValidationException.class)
    ResponseEntity<ProblemDetail> validation(VehicleValidationException e) {
        ProblemDetail problem =
                Problems.of(
                        HttpStatus.UNPROCESSABLE_CONTENT,
                        "VALIDATION_FAILED",
                        "Vehicle data is invalid");
        problem.setProperty("fields", e.fields());
        return ResponseEntity.unprocessableContent().body(problem);
    }

    @ExceptionHandler(VehicleIdentifierTakenException.class)
    ResponseEntity<ProblemDetail> taken(VehicleIdentifierTakenException e) {
        return error(HttpStatus.CONFLICT, "VEHICLE_IDENTIFIER_TAKEN", e.getMessage());
    }

    @ExceptionHandler(VehicleNotEditableException.class)
    ResponseEntity<ProblemDetail> notEditable(VehicleNotEditableException e) {
        // Only a retired vehicle refuses an edit (AC4: the error states the current state).
        ProblemDetail problem =
                Problems.of(HttpStatus.CONFLICT, "VEHICLE_NOT_EDITABLE", e.getMessage());
        problem.setProperty("currentState", VehicleState.RETIRED.name());
        return ResponseEntity.status(HttpStatus.CONFLICT).body(problem);
    }

    @ExceptionHandler(VehicleLifecycleConflictException.class)
    ResponseEntity<ProblemDetail> lifecycle(VehicleLifecycleConflictException e) {
        ProblemDetail problem =
                Problems.of(HttpStatus.CONFLICT, "VEHICLE_LIFECYCLE_CONFLICT", e.getMessage());
        problem.setProperty("currentState", e.currentState().name());
        problem.setProperty("active", e.active());
        return ResponseEntity.status(HttpStatus.CONFLICT).body(problem);
    }

    @ExceptionHandler(VehicleHasUnresolvedTicketsException.class)
    ResponseEntity<ProblemDetail> unresolvedTickets(VehicleHasUnresolvedTicketsException e) {
        return error(HttpStatus.CONFLICT, "VEHICLE_HAS_UNRESOLVED_TICKETS", e.getMessage());
    }

    @ExceptionHandler(VehicleTypeLockedException.class)
    ResponseEntity<ProblemDetail> typeLocked(VehicleTypeLockedException e) {
        return error(HttpStatus.CONFLICT, "VEHICLE_TYPE_LOCKED", e.getMessage());
    }

    @ExceptionHandler({
        VehicleVersionConflictException.class,
        OptimisticLockingFailureException.class
    })
    ResponseEntity<ProblemDetail> versionConflict(RuntimeException e) {
        return error(
                HttpStatus.CONFLICT,
                "VEHICLE_VERSION_CONFLICT",
                "The vehicle was changed by someone else; reload and retry");
    }

    @ExceptionHandler(AllocationRefusedException.class)
    ResponseEntity<ProblemDetail> allocationRefused(AllocationRefusedException e) {
        ProblemDetail problem =
                switch (e) {
                    case AllocationRefusedException.UnknownOrganization unknown ->
                            Problems.of(
                                    HttpStatus.NOT_FOUND, "ORGANIZATION_NOT_FOUND", e.getMessage());
                    case AllocationRefusedException.BeyondCapacity full -> {
                        ProblemDetail p =
                                Problems.of(
                                        HttpStatus.CONFLICT,
                                        "HUB_CAPACITY_BELOW_FLEET",
                                        e.getMessage());
                        p.setProperty("sumEffectiveCapacity", full.sumEffectiveCapacity());
                        p.setProperty("allocatedVehicles", full.allocatedVehicles());
                        p.setProperty("requested", full.requested());
                        yield p;
                    }
                    case AllocationRefusedException.CountChanged changed -> {
                        ProblemDetail p =
                                Problems.of(
                                        HttpStatus.CONFLICT, "ALLOCATION_CHANGED", e.getMessage());
                        p.setProperty("allocatedVehicles", changed.allocatedVehicles());
                        yield p;
                    }
                    case AllocationRefusedException.NotEnoughVehicles shortage -> {
                        ProblemDetail p =
                                Problems.of(
                                        HttpStatus.CONFLICT,
                                        "INSUFFICIENT_VEHICLES",
                                        e.getMessage());
                        p.setProperty("available", shortage.available());
                        yield p;
                    }
                };
        return ResponseEntity.status(problem.getStatus()).body(problem);
    }

    /** A malformed id cannot name an existing vehicle. */
    @ExceptionHandler({VehicleNotFoundException.class, MethodArgumentTypeMismatchException.class})
    ResponseEntity<ProblemDetail> notFound(RuntimeException e, HttpServletRequest request) {
        // The only id in the allocation path is the organization's.
        if (request.getRequestURI().endsWith("/vehicle-allocations")) {
            return error(HttpStatus.NOT_FOUND, "ORGANIZATION_NOT_FOUND", "Organization not found");
        }
        return error(HttpStatus.NOT_FOUND, "VEHICLE_NOT_FOUND", "Vehicle not found");
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    ResponseEntity<ProblemDetail> unreadable(HttpMessageNotReadableException e) {
        return error(
                HttpStatus.BAD_REQUEST,
                "MALFORMED_REQUEST",
                "The request body is not valid JSON of the expected shape");
    }

    private static ResponseEntity<ProblemDetail> error(
            HttpStatus status, String code, String message) {
        return Problems.response(status, code, message);
    }
}
