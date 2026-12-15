package pt.ua.workwheels.reporting.adapter.web;

import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import pt.ua.workwheels.api.Problems;
import pt.ua.workwheels.reporting.domain.DashboardValidationException;
import pt.ua.workwheels.reporting.domain.UnknownClientException;

/** RFC 9457 Problem Details with a stable {@code code} (W26-D11). */
@RestControllerAdvice(assignableTypes = FleetDashboardController.class)
class DashboardExceptionHandler {
    @ExceptionHandler(DashboardValidationException.class)
    ResponseEntity<ProblemDetail> validation(DashboardValidationException e) {
        ProblemDetail problem =
                Problems.of(
                        HttpStatus.UNPROCESSABLE_CONTENT,
                        "VALIDATION_FAILED",
                        "The dashboard filter is invalid");
        problem.setProperty(
                "fields", List.of(Map.of("field", e.field(), "message", e.getMessage())));
        return ResponseEntity.unprocessableContent().body(problem);
    }

    @ExceptionHandler(UnknownClientException.class)
    ResponseEntity<ProblemDetail> unknownClient(UnknownClientException e) {
        return Problems.response(HttpStatus.NOT_FOUND, "CLIENT_NOT_FOUND", e.getMessage());
    }
}
