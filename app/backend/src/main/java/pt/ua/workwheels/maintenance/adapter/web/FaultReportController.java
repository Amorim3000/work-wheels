package pt.ua.workwheels.maintenance.adapter.web;

import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import pt.ua.workwheels.iam.Identity;
import pt.ua.workwheels.maintenance.application.FaultReportCommand;
import pt.ua.workwheels.maintenance.application.FaultReportResult;
import pt.ua.workwheels.maintenance.application.FaultReportService;
import pt.ua.workwheels.telemetry.api.CategorySeverity;
import pt.ua.workwheels.telemetry.api.FaultCategories;

/** WW-32 fault reports. The role gate (employee only, W32-D1) lives in SecurityConfiguration. */
@RestController
@RequestMapping("/api/v1/fault-reports")
class FaultReportController {
    private final FaultReportService reports;

    FaultReportController(FaultReportService reports) {
        this.reports = reports;
    }

    /** 201 with a new ticket; 200 when the same fault is already reported and unresolved (AC5). */
    @PostMapping
    ResponseEntity<FaultReportResponse> report(
            @RequestBody FaultReportRequest request, Authentication authentication) {
        FaultReportResult result =
                reports.report(
                        new FaultReportCommand(
                                request.vehicleIdentifier(),
                                request.faultCategory(),
                                request.note(),
                                Identity.subject(authentication)));
        FaultReportResponse body = FaultReportResponse.of(result);
        return result.created()
                ? ResponseEntity.status(HttpStatus.CREATED).body(body)
                : ResponseEntity.ok(body);
    }

    /** The categories a report accepts, with their severity, in catalogue order (W32-D2). */
    @GetMapping("/categories")
    List<CategorySeverity> categories() {
        return FaultCategories.categories();
    }
}
