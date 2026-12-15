package pt.ua.workwheels.maintenance.config;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * BR16 SLA hours (a client contract term; approved defaults 4/24/72 h) and decision D1: a ticket is
 * "near its deadline" when its time left is at most {@code nearDeadlineFraction} of its SLA window.
 * {@code telemetryStaleAfter} (WW-34, BR5) is the age after which a battery reading is shown as
 * stale: five publish intervals of the simulator (10 s), the default of the specification. {@code
 * telemetryTickets} (WW-28, decision E2) turns on the background job that opens the tickets of the
 * faults telemetry recorded, every {@code telemetryTicketInterval}, up to {@code
 * telemetryTicketBatch} faults per run.
 */
@ConfigurationProperties("work-wheels.maintenance")
public record MaintenanceProperties(
        @DefaultValue("PT4H") Duration slaP1,
        @DefaultValue("PT24H") Duration slaP2,
        @DefaultValue("PT72H") Duration slaP3,
        @DefaultValue("0.25") double nearDeadlineFraction,
        @DefaultValue("PT50S") Duration telemetryStaleAfter,
        @DefaultValue("true") boolean telemetryTickets,
        @DefaultValue("PT5S") Duration telemetryTicketInterval,
        @DefaultValue("50") int telemetryTicketBatch) {}
