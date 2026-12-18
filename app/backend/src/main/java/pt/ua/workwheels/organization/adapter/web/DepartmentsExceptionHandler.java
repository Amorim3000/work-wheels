package pt.ua.workwheels.organization.adapter.web;

import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import pt.ua.workwheels.api.Problems;
import pt.ua.workwheels.organization.domain.MembershipRefusal;

/**
 * RFC 9457 Problem Details with the codes of contracts/departments-api.md (XD-14), shared by the
 * WW-22 member routes and the WW-86 account administration routes (one code set, XD-15). An unknown
 * and a foreign id get the same body; the detail never names the id.
 */
@RestControllerAdvice(
        assignableTypes = {
            DepartmentsController.class,
            AccountAdminController.class,
            RoleTargetController.class
        })
class DepartmentsExceptionHandler {
    @ExceptionHandler(MembershipRefusal.class)
    ResponseEntity<ProblemDetail> refused(MembershipRefusal e) {
        HttpStatus status =
                switch (e.code()) {
                    case VALIDATION_FAILED -> HttpStatus.UNPROCESSABLE_CONTENT;
                    case MEMBER_NOT_FOUND, DEPARTMENT_NOT_FOUND -> HttpStatus.NOT_FOUND;
                    case TARGET_NOT_ALLOWED -> HttpStatus.FORBIDDEN;
                    case ACCOUNT_DEACTIVATED,
                            LAST_CLIENT_MANAGER,
                            LAST_ROLE,
                            ACTIVE_TRIP,
                            DEPARTMENT_EXISTS ->
                            HttpStatus.CONFLICT;
                };
        ProblemDetail problem = Problems.of(status, e.code().name(), e.getMessage());
        if (e.field() != null) {
            problem.setProperty(
                    "fields",
                    java.util.List.of(
                            java.util.Map.of("field", e.field(), "message", e.getMessage())));
        }
        return ResponseEntity.status(status).body(problem);
    }

    /** Malformed JSON or an unknown role name: 422 VALIDATION_FAILED only (DEC-13). */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    ResponseEntity<ProblemDetail> unreadable(HttpMessageNotReadableException e) {
        return Problems.response(
                HttpStatus.UNPROCESSABLE_CONTENT,
                "VALIDATION_FAILED",
                "The request body is not valid JSON of the expected shape");
    }
}
