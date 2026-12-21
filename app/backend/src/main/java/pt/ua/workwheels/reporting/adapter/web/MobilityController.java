package pt.ua.workwheels.reporting.adapter.web;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import jakarta.servlet.http.HttpServletRequest;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import pt.ua.workwheels.api.Problems;
import pt.ua.workwheels.iam.Identity;
import pt.ua.workwheels.iam.ReportingAccess;
import pt.ua.workwheels.reporting.application.MobilityQuery;
import pt.ua.workwheels.reporting.domain.InvalidCursorException;

/**
 * WW-89 "My mobility" for an employee. The role gate lives in SecurityConfiguration; the subject
 * comes from the session and the organization from iam, so no parameter selects whose data is read.
 */
@RestController
@RequestMapping("/api/v1/me")
class MobilityController {
    private final MobilityQuery query;

    MobilityController(MobilityQuery query) {
        this.query = query;
    }

    @Operation(
            summary =
                    "The caller's active trip, upcoming bookings and first page of finished trips",
            description =
                    "Upcoming bookings: at most 10, soonest first. History: 20 finished trips,"
                            + " newest first, each with its charges to the department (overtime, a"
                            + " kept deposit); an empty list reads \"No charge\". Deposit holds and"
                            + " releases are never listed.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "The dashboard"),
        @ApiResponse(responseCode = "401", description = "UNAUTHENTICATED"),
        @ApiResponse(responseCode = "403", description = "ACCESS_DENIED")
    })
    @GetMapping("/mobility")
    MobilityQuery.Mobility mobility(Authentication authentication, HttpServletRequest request) {
        return query.mobility(Identity.subject(authentication), organization(request));
    }

    @Operation(
            summary = "The next page of the caller's finished trips",
            description =
                    "cursor is the opaque nextCursor of the previous page. A cursor that was"
                            + " altered or issued for another account answers 400 INVALID_CURSOR.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "The page"),
        @ApiResponse(responseCode = "400", description = "INVALID_CURSOR"),
        @ApiResponse(responseCode = "401", description = "UNAUTHENTICATED"),
        @ApiResponse(responseCode = "403", description = "ACCESS_DENIED")
    })
    @GetMapping("/trips")
    MobilityQuery.History trips(
            Authentication authentication,
            HttpServletRequest request,
            @RequestParam(required = false) String cursor) {
        if (cursor == null || cursor.isBlank())
            throw new InvalidCursorException("A history cursor is required");
        return query.history(Identity.subject(authentication), organization(request), cursor);
    }

    @ExceptionHandler(InvalidCursorException.class)
    ResponseEntity<ProblemDetail> invalidCursor(InvalidCursorException e) {
        return ResponseEntity.badRequest()
                .body(Problems.of(HttpStatus.BAD_REQUEST, "INVALID_CURSOR", e.getMessage()));
    }

    /** Fail closed: without the caller's resolved organization there is nothing to show. */
    private static UUID organization(HttpServletRequest request) {
        if (request.getAttribute(ReportingAccess.CALLER_ORGANIZATION) instanceof UUID id) return id;
        throw new AccessDeniedException("No organization for this account");
    }
}
