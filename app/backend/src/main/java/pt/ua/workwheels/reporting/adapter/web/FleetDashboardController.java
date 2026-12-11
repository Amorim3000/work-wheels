package pt.ua.workwheels.reporting.adapter.web;

import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import pt.ua.workwheels.reporting.application.FleetDashboardService;
import pt.ua.workwheels.reporting.domain.DashboardValidationException;

/**
 * WW-26 operator dashboard. Read-only; the role gate (fleet manager, W26-D7) lives in
 * SecurityConfiguration. Two resources, so that one failing source does not hide the other
 * (W26-D10).
 */
@RestController
@RequestMapping("/api/v1/dashboard")
class FleetDashboardController {
    private final FleetDashboardService dashboard;

    FleetDashboardController(FleetDashboardService dashboard) {
        this.dashboard = dashboard;
    }

    @GetMapping("/fleet")
    FleetDashboardResponse fleet(
            @RequestParam(required = false) String clientId,
            @RequestParam(required = false) String type) {
        return FleetDashboardResponse.of(dashboard.overview(parse(clientId), type));
    }

    @GetMapping("/tickets")
    TicketPanelResponse tickets() {
        return TicketPanelResponse.of(dashboard.tickets());
    }

    private static UUID parse(String clientId) {
        if (clientId == null || clientId.isBlank()) {
            return null;
        }
        try {
            return UUID.fromString(clientId.strip());
        } catch (IllegalArgumentException e) {
            throw new DashboardValidationException("clientId", "must be an organization id");
        }
    }
}
