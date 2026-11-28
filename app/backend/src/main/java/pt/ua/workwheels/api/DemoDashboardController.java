package pt.ua.workwheels.api;

import io.swagger.v3.oas.annotations.Hidden;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Hidden // not part of the public API documentation (ADR 0016 amendment 2026-11-27)
@RestController
@RequestMapping("/api/v1/demo")
public class DemoDashboardController {
    @GetMapping("/fleet")
    public Map<String, Object> fleet() {
        return Map.of(
                "dataSource", "synthetic demonstration", "vehicles", 12, "maintenanceAlerts", 2);
    }

    @GetMapping("/client")
    public Map<String, Object> client() {
        return Map.of(
                "dataSource", "synthetic demonstration", "departments", 4, "quotaUsagePercent", 63);
    }

    @GetMapping("/employee")
    public Map<String, Object> employee() {
        return Map.of(
                "dataSource",
                "synthetic demonstration",
                "availableVehicles",
                4,
                "upcomingReservations",
                1);
    }

    @GetMapping("/technician")
    public Map<String, Object> technician() {
        return Map.of(
                "dataSource",
                "synthetic demonstration",
                "assignedTickets",
                3,
                "priorityTickets",
                1);
    }
}
