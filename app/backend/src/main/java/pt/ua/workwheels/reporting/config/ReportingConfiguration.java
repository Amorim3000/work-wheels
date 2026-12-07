package pt.ua.workwheels.reporting.config;

import java.time.Clock;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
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
            Clock clock,
            PlatformTransactionManager transactions) {
        // One snapshot per answer (Jira AC5): REPEATABLE READ takes it at the first statement, and
        // the transaction manager binds the caller's tenant scope when the transaction begins.
        TransactionTemplate snapshot = new TransactionTemplate(transactions);
        snapshot.setReadOnly(true);
        snapshot.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
        return new FleetDashboardService(inventory, clients, tickets, policy, clock, snapshot);
    }
}
