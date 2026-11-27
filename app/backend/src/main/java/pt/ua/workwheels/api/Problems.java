package pt.ua.workwheels.api;

import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;

/**
 * One RFC 9457 error shape for the whole API: Problem Details plus the stable refusal code as the
 * extension member `code`.
 */
public final class Problems {
    private Problems() {}

    public static ProblemDetail of(HttpStatusCode status, String code, String detail) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setProperty("code", code);
        return problem;
    }

    public static ResponseEntity<ProblemDetail> response(
            HttpStatus status, String code, String detail) {
        return ResponseEntity.status(status).body(of(status, code, detail));
    }

    /**
     * For the security filters, which run before MVC and so cannot return a ProblemDetail. The code
     * is a constant, never user input.
     */
    public static void write(HttpServletResponse response, HttpStatus status, String code)
            throws IOException {
        response.setStatus(status.value());
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        response.getWriter()
                .write(
                        "{\"type\":\"about:blank\",\"title\":\""
                                + status.getReasonPhrase()
                                + "\",\"status\":"
                                + status.value()
                                + ",\"code\":\""
                                + code
                                + "\"}");
    }
}
