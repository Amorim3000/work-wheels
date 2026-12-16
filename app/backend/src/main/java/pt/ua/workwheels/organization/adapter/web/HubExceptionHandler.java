package pt.ua.workwheels.organization.adapter.web;

import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import pt.ua.workwheels.api.Problems;
import pt.ua.workwheels.organization.domain.HubCapacityRefusedException;
import pt.ua.workwheels.organization.domain.HubNameTakenException;
import pt.ua.workwheels.organization.domain.HubNotFoundException;
import pt.ua.workwheels.organization.domain.HubValidationException;
import pt.ua.workwheels.organization.domain.HubVersionConflictException;

/** RFC 9457 Problem Details with the XD-14 codes (contracts/capacity-check.md §8). */
@RestControllerAdvice(assignableTypes = HubController.class)
class HubExceptionHandler {
    @ExceptionHandler(HubValidationException.class)
    ResponseEntity<ProblemDetail> validation(HubValidationException e) {
        ProblemDetail problem =
                Problems.of(
                        HttpStatus.UNPROCESSABLE_CONTENT,
                        "VALIDATION_FAILED",
                        "Hub data is invalid");
        problem.setProperty("fields", e.fields());
        return ResponseEntity.unprocessableContent().body(problem);
    }

    /** Unknown, malformed and other-organization ids get the same body (XD-14). */
    @ExceptionHandler({HubNotFoundException.class, MethodArgumentTypeMismatchException.class})
    ResponseEntity<ProblemDetail> notFound(RuntimeException e) {
        return Problems.response(HttpStatus.NOT_FOUND, "HUB_NOT_FOUND", "Hub not found");
    }

    @ExceptionHandler(HubNameTakenException.class)
    ResponseEntity<ProblemDetail> nameTaken(HubNameTakenException e) {
        return Problems.response(HttpStatus.CONFLICT, "HUB_NAME_TAKEN", e.getMessage());
    }

    @ExceptionHandler(HubVersionConflictException.class)
    ResponseEntity<ProblemDetail> versionConflict(HubVersionConflictException e) {
        return Problems.response(HttpStatus.CONFLICT, "HUB_VERSION_CONFLICT", e.getMessage());
    }

    @ExceptionHandler(HubCapacityRefusedException.class)
    ResponseEntity<ProblemDetail> refused(HubCapacityRefusedException e) {
        return CapacityRefusals.response(e, "capacity");
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    ResponseEntity<ProblemDetail> unreadable(HttpMessageNotReadableException e) {
        return Problems.response(
                HttpStatus.BAD_REQUEST,
                "MALFORMED_REQUEST",
                "The request body is not valid JSON of the expected shape");
    }
}
