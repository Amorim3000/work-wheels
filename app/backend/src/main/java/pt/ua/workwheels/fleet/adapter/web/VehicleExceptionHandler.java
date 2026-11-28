package pt.ua.workwheels.fleet.adapter.web;

import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import pt.ua.workwheels.api.Problems;
import pt.ua.workwheels.fleet.domain.VehicleIdentifierTakenException;
import pt.ua.workwheels.fleet.domain.VehicleNotEditableException;
import pt.ua.workwheels.fleet.domain.VehicleNotFoundException;
import pt.ua.workwheels.fleet.domain.VehicleTypeLockedException;
import pt.ua.workwheels.fleet.domain.VehicleValidationException;
import pt.ua.workwheels.fleet.domain.VehicleVersionConflictException;

/**
 * RFC 9457 Problem Details (see {@link Problems}); validation adds the `fields` extension member.
 */
@RestControllerAdvice(assignableTypes = VehicleController.class)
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
        return error(HttpStatus.CONFLICT, "VEHICLE_NOT_EDITABLE", e.getMessage());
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

    /** A malformed id cannot name an existing vehicle. */
    @ExceptionHandler({VehicleNotFoundException.class, MethodArgumentTypeMismatchException.class})
    ResponseEntity<ProblemDetail> notFound(RuntimeException e) {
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
