package pt.ua.workwheels.reporting.application;

import java.time.Instant;
import java.util.List;
import pt.ua.workwheels.reporting.domain.Client;
import pt.ua.workwheels.reporting.domain.FleetOverview;

/** The counts plus what the screen needs to offer the filters, and when they were read. */
public record FleetDashboard(
        Instant generatedAt,
        FleetOverview overview,
        List<Client> clientOptions,
        List<String> typeOptions) {}
