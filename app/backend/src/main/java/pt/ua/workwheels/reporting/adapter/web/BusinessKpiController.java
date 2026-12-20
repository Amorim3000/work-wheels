package pt.ua.workwheels.reporting.adapter.web;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import pt.ua.workwheels.api.Problems;
import pt.ua.workwheels.iam.ReportingAccess;
import pt.ua.workwheels.reporting.application.BusinessKpiQuery;
import pt.ua.workwheels.reporting.domain.DashboardValidationException;

/**
 * WW-90 business KPIs, for a client manager only. The role gate lives in SecurityConfiguration;
 * {@code iam} resolves the organization from the membership. No parameter selects it.
 */
@RestController
@RequestMapping("/api/v1/business-kpis")
class BusinessKpiController {
    private final BusinessKpiQuery kpis;

    BusinessKpiController(BusinessKpiQuery kpis) {
        this.kpis = kpis;
    }

    @Operation(
            summary = "Utilization, availability, uses per vehicle-day and mean time to repair",
            description =
                    "from and to are Europe/Lisbon dates (to exclusive, both or neither; default"
                            + " last month; at most one year). A KPI without data or whose source"
                            + " cannot be read is available=false with a reason, never 0.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "The four KPIs"),
        @ApiResponse(responseCode = "401", description = "UNAUTHENTICATED"),
        @ApiResponse(responseCode = "403", description = "ACCESS_DENIED"),
        @ApiResponse(responseCode = "422", description = "VALIDATION_FAILED")
    })
    @GetMapping
    BusinessKpiResponse businessKpis(
            HttpServletRequest request,
            @RequestParam(required = false) String from,
            @RequestParam(required = false) String to) {
        if (!(request.getAttribute(ReportingAccess.MANAGED_ORGANIZATION)
                instanceof UUID organizationId)) {
            throw new AccessDeniedException("No business KPIs for this account");
        }
        return BusinessKpiResponse.of(kpis.report(organizationId, from, to));
    }

    @ExceptionHandler(DashboardValidationException.class)
    ResponseEntity<ProblemDetail> validation(DashboardValidationException e) {
        ProblemDetail problem =
                Problems.of(
                        HttpStatus.UNPROCESSABLE_CONTENT,
                        "VALIDATION_FAILED",
                        "The period is invalid");
        problem.setProperty(
                "fields", List.of(Map.of("field", e.field(), "message", e.getMessage())));
        return ResponseEntity.unprocessableContent().body(problem);
    }
}
