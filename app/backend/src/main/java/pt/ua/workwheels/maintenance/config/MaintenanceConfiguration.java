package pt.ua.workwheels.maintenance.config;

import java.time.Clock;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import pt.ua.workwheels.fleet.api.FleetApi;
import pt.ua.workwheels.maintenance.application.TechnicianTicketService;
import pt.ua.workwheels.maintenance.application.TicketService;
import pt.ua.workwheels.maintenance.application.TicketWorkService;
import pt.ua.workwheels.maintenance.domain.SlaPolicy;
import pt.ua.workwheels.maintenance.domain.TicketRepository;
import pt.ua.workwheels.organization.api.MembershipService;
import pt.ua.workwheels.telemetry.api.LatestTelemetryQuery;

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
            MaintenanceProperties properties) {
        return new TicketService(
                tickets,
                fleet,
                memberships,
                clock,
                sla,
                properties.nearDeadlineFraction(),
                properties.ticketPolicy());
    }

    @Bean
    TechnicianTicketService technicianTicketService(
            TicketRepository tickets,
            FleetApi fleet,
            LatestTelemetryQuery telemetry,
            Clock clock,
            MaintenanceProperties properties) {
        return new TechnicianTicketService(
                tickets,
                fleet,
                telemetry,
                clock,
                properties.telemetryStaleAfter(),
                properties.staleReading());
    }

    @Bean
    TicketWorkService ticketWorkService(
            TicketRepository tickets,
            FleetApi fleet,
            LatestTelemetryQuery telemetry,
            Clock clock,
            MaintenanceProperties properties) {
        return new TicketWorkService(
                tickets,
                fleet,
                telemetry,
                clock,
                properties.telemetryStaleAfter(),
                properties.ticketWorkPolicy());
    }
}
