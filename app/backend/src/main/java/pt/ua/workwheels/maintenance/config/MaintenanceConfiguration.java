package pt.ua.workwheels.maintenance.config;

import java.time.Clock;
import java.util.Optional;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import pt.ua.workwheels.fleet.api.FleetApi;
import pt.ua.workwheels.fleet.api.VehicleHubs;
import pt.ua.workwheels.maintenance.api.VehicleBookingsQuery;
import pt.ua.workwheels.maintenance.application.FaultReportService;
import pt.ua.workwheels.maintenance.application.RecoveryTicketStore;
import pt.ua.workwheels.maintenance.application.RelocationService;
import pt.ua.workwheels.maintenance.application.TechnicianTicketService;
import pt.ua.workwheels.maintenance.application.TelemetryFaultTickets;
import pt.ua.workwheels.maintenance.application.TicketService;
import pt.ua.workwheels.maintenance.application.TicketWorkService;
import pt.ua.workwheels.maintenance.domain.RelocationRouteRepository;
import pt.ua.workwheels.maintenance.domain.SlaPolicy;
import pt.ua.workwheels.maintenance.domain.TicketRepository;
import pt.ua.workwheels.organization.api.Hubs;
import pt.ua.workwheels.organization.api.MembershipService;
import pt.ua.workwheels.telemetry.api.LatestTelemetryQuery;
import pt.ua.workwheels.telemetry.api.PendingFaults;

@Configuration
@EnableConfigurationProperties(MaintenanceProperties.class)
class MaintenanceConfiguration {
    @Bean
    SlaPolicy slaPolicy(MaintenanceProperties properties) {
        return new SlaPolicy(properties.slaP1(), properties.slaP2(), properties.slaP3());
    }

    @Bean
    TicketService ticketService(
            TicketRepository tickets,
            FleetApi fleet,
            MembershipService memberships,
            Clock clock,
            SlaPolicy sla,
            MaintenanceProperties properties,
            RecoveryTicketStore recoveries) {
        return new TicketService(
                tickets,
                fleet,
                memberships,
                clock,
                sla,
                properties.nearDeadlineFraction(),
                recoveries);
    }

    @Bean
    TechnicianTicketService technicianTicketService(
            TicketRepository tickets,
            FleetApi fleet,
            LatestTelemetryQuery telemetry,
            Clock clock,
            MaintenanceProperties properties) {
        return new TechnicianTicketService(
                tickets, fleet, telemetry, clock, properties.telemetryStaleAfter());
    }

    @Bean
    TicketWorkService ticketWorkService(
            TicketRepository tickets,
            FleetApi fleet,
            LatestTelemetryQuery telemetry,
            Clock clock,
            MaintenanceProperties properties,
            RelocationService relocations) {
        return new TicketWorkService(
                tickets, fleet, telemetry, clock, properties.telemetryStaleAfter(), relocations);
    }

    @Bean
    RelocationService relocationService(
            TicketRepository tickets,
            RelocationRouteRepository routes,
            VehicleHubs vehicleHubs,
            Hubs hubs,
            FleetApi fleet,
            ObjectProvider<VehicleBookingsQuery> bookings,
            Clock clock,
            SlaPolicy sla) {
        return new RelocationService(
                tickets,
                routes,
                vehicleHubs,
                hubs,
                fleet,
                Optional.ofNullable(bookings.getIfAvailable()),
                clock,
                sla);
    }

    @Bean
    FaultReportService faultReportService(FleetApi fleet, TicketService tickets) {
        return new FaultReportService(fleet, tickets);
    }

    @Bean
    TelemetryFaultTickets telemetryFaultTickets(
            PendingFaults pending, TicketService tickets, MaintenanceProperties properties) {
        return new TelemetryFaultTickets(pending, tickets, properties.telemetryTicketBatch());
    }

    @Bean
    @ConditionalOnProperty(
            name = "work-wheels.maintenance.telemetry-tickets",
            havingValue = "true",
            matchIfMissing = true)
    TelemetryFaultTicketRunner telemetryFaultTicketRunner(
            TelemetryFaultTickets tickets, MaintenanceProperties properties) {
        return new TelemetryFaultTicketRunner(tickets, properties.telemetryTicketInterval());
    }
}
