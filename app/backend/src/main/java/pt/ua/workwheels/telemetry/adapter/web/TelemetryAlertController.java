package pt.ua.workwheels.telemetry.adapter.web;

import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import pt.ua.workwheels.api.Problems;
import pt.ua.workwheels.iam.Identity;
import pt.ua.workwheels.telemetry.api.TelemetryAlerts;

/**
 * WW-28 AC6: the operator's vehicle alerts, shown on the fleet dashboard. Fleet manager only (the
 * gate is in SecurityConfiguration), in-app only (Spec §2.1).
 */
@RestController
@RequestMapping("/api/v1/telemetry-alerts")
class TelemetryAlertController {
    private final TelemetryAlerts alerts;

    TelemetryAlertController(TelemetryAlerts alerts) {
        this.alerts = alerts;
    }

    @GetMapping
    TelemetryAlerts.Current current() {
        return alerts.current();
    }

    @PostMapping("/{id}/dismiss")
    ResponseEntity<?> dismiss(@PathVariable UUID id, Authentication authentication) {
        if (alerts.dismiss(id, Identity.subject(authentication))) {
            return ResponseEntity.noContent().build();
        }
        return Problems.response(
                HttpStatus.NOT_FOUND, "ALERT_NOT_FOUND", "There is no open alert with this id.");
    }
}
