package pt.ua.workwheels.reporting.config;

import java.time.Clock;
import java.util.Optional;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import pt.ua.workwheels.fleet.api.FleetInventoryQuery;
import pt.ua.workwheels.fleet.api.VehicleLifecycleHistory;
import pt.ua.workwheels.maintenance.api.RepairTimes;
import pt.ua.workwheels.maintenance.api.TicketSummaryQuery;
import pt.ua.workwheels.organization.api.AvailabilityTargets;
import pt.ua.workwheels.organization.api.ClientDirectory;
import pt.ua.workwheels.organization.api.DepartmentQuery;
import pt.ua.workwheels.organization.api.DepartmentQuotaQuery;
import pt.ua.workwheels.reporting.application.BusinessKpiQuery;
import pt.ua.workwheels.reporting.application.DepartmentUsageQuery;
import pt.ua.workwheels.reporting.application.FleetDashboardService;
import pt.ua.workwheels.reporting.domain.CompletedTripSource;
import pt.ua.workwheels.reporting.domain.QuotaUsageSource;
import pt.ua.workwheels.reporting.domain.ShortagePolicy;

@Configuration
@EnableConfigurationProperties({ReportingProperties.class, BusinessKpiProperties.class})
class ReportingConfiguration {
    /** A negative threshold stops the application at startup. */
    @Bean
    ShortagePolicy shortagePolicy(ReportingProperties properties) {
        return new ShortagePolicy(properties.shortageThreshold());
    }

    @Bean
    FleetDashboardService fleetDashboardService(
            FleetInventoryQuery inventory,
            ClientDirectory clients,
            TicketSummaryQuery tickets,
            ShortagePolicy policy,
            Clock clock,
            PlatformTransactionManager transactions) {
        return new FleetDashboardService(
                inventory, clients, tickets, policy, clock, snapshot(transactions));
    }

    /**
     * WW-24. The booking sources are optional on purpose: none exists yet, and without one the
     * section is unavailable rather than zero.
     */
    @Bean
    DepartmentUsageQuery departmentUsageQuery(
            DepartmentQuery departments,
            DepartmentQuotaQuery quotas,
            Optional<QuotaUsageSource> usage,
            Optional<CompletedTripSource> trips,
            Clock clock,
            PlatformTransactionManager transactions) {
        return new DepartmentUsageQuery(
                departments, quotas, usage, trips, clock, snapshot(transactions));
    }

    /** WW-90: decisions still open with the Product Owner come from configuration. */
    @Bean
    BusinessKpiQuery businessKpiQuery(
            VehicleLifecycleHistory history,
            RepairTimes repairs,
            AvailabilityTargets targets,
            Clock clock,
            PlatformTransactionManager transactions,
            BusinessKpiProperties properties) {
        return new BusinessKpiQuery(
                history,
                repairs,
                targets,
                clock,
                snapshot(transactions),
                properties.availabilityRule(),
                properties.tripsRecordedSince());
    }

    /**
     * One snapshot per answer: REPEATABLE READ takes it at the first statement, and the transaction
     * manager binds the caller's tenant scope when the transaction begins.
     */
    private static TransactionTemplate snapshot(PlatformTransactionManager transactions) {
        TransactionTemplate snapshot = new TransactionTemplate(transactions);
        snapshot.setReadOnly(true);
        snapshot.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
        return snapshot;
    }
}
