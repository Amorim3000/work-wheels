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
import pt.ua.workwheels.reporting.domain.UnknownOrganizationException;

/** RFC 9457 Problem Details with a stable {@code code} (ADR 0016, XD-14). */
@RestControllerAdvice(assignableTypes = TechnicalMetricsController.class)
class TechnicalMetricsExceptionHandler {
    @ExceptionHandler(DashboardValidationException.class)
    ResponseEntity<ProblemDetail> validation(DashboardValidationException e) {
        ProblemDetail problem =
                Problems.of(
                        HttpStatus.UNPROCESSABLE_CONTENT,
                        "VALIDATION_FAILED",
                        "The metrics request is invalid");
        problem.setProperty(
                "fields", List.of(Map.of("field", e.field(), "message", e.getMessage())));
        return ResponseEntity.unprocessableContent().body(problem);
    }

    @ExceptionHandler(UnknownOrganizationException.class)
    ResponseEntity<ProblemDetail> unknownOrganization(UnknownOrganizationException e) {
        return Problems.response(HttpStatus.NOT_FOUND, "ORGANIZATION_NOT_FOUND", e.getMessage());
    }
}
