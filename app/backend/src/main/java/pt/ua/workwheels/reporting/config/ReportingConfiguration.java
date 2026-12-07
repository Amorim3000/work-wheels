package pt.ua.workwheels.reporting.config;

import java.time.Clock;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import pt.ua.workwheels.fleet.api.FleetInventoryQuery;
import pt.ua.workwheels.maintenance.api.TicketSummaryQuery;
import pt.ua.workwheels.organization.api.ClientDirectory;
import pt.ua.workwheels.reporting.application.FleetDashboardService;
import pt.ua.workwheels.reporting.domain.ShortagePolicy;

@Configuration
@EnableConfigurationProperties(ReportingProperties.class)
class ReportingConfiguration {
    /** A negative threshold stops the application at startup. */
    @Bean
    ShortagePolicy shortagePolicy(ReportingProperties properties) {
        return new ShortagePolicy(
                properties.shortageThreshold(), properties.availableRequiresActive());
    }

    @Bean
    FleetDashboardService fleetDashboardService(
            FleetInventoryQuery inventory,
            ClientDirectory clients,
            TicketSummaryQuery tickets,
            ShortagePolicy policy,
            Clock clock) {
        return new FleetDashboardService(inventory, clients, tickets, policy, clock);
    }
}
