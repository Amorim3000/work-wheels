package pt.ua.workwheels.reporting.adapter.web;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import pt.ua.workwheels.iam.ReportingAccess;
import pt.ua.workwheels.reporting.application.TechnicalMetricsService;
import pt.ua.workwheels.reporting.domain.MetricsScope;

/**
 * WW-117 technical metrics. Read-only; the role gate lives in SecurityConfiguration and {@code iam}
 * resolves what the caller may see (never {@code TenantContext}, which is a database scope).
 */
@RestController
@RequestMapping("/api/v1/reporting")
class TechnicalMetricsController {
    private final TechnicalMetricsService metrics;

    TechnicalMetricsController(TechnicalMetricsService metrics) {
        this.metrics = metrics;
    }

    @GetMapping("/technical-metrics")
    TechnicalMetricsResponse technicalMetrics(
            HttpServletRequest request,
            @RequestParam(required = false) String period,
            @RequestParam(required = false) String clientId) {
        // Fail closed: no resolved access is a refusal, never the platform view.
        if (!(request.getAttribute(ReportingAccess.ATTRIBUTE) instanceof ReportingAccess access)) {
            throw new AccessDeniedException("No technical metrics for this account");
        }
        MetricsScope scope =
                access.platform()
                        ? new MetricsScope.Platform()
                        : new MetricsScope.Organization(access.organizationId());
        return TechnicalMetricsResponse.of(metrics.report(scope, period, clientId));
    }
}
