package pt.ua.workwheels.maintenance.config;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import pt.ua.workwheels.maintenance.domain.StaleReading;
import pt.ua.workwheels.maintenance.domain.TicketPolicy;
import pt.ua.workwheels.maintenance.domain.TicketWorkPolicy;

/**
 * BR16 SLA hours (a client contract term; approved defaults 4/24/72 h) and decision D1: a ticket is
 * "near its deadline" when its time left is at most {@code nearDeadlineFraction} of its SLA window.
 * {@code telemetryStaleAfter} (WW-34, BR5) is the age after which a battery reading is shown as
 * stale: five publish intervals of the simulator (10 s), the default of the specification. {@code
 * resolveFromAssigned} and {@code releaseFaultReading} are the open WW-35 decisions W35-D3 and
 * W35-D6 (see {@link TicketWorkPolicy}).
 */
@ConfigurationProperties("work-wheels.maintenance")
public record MaintenanceProperties(
        @DefaultValue("PT4H") Duration slaP1,
        @DefaultValue("PT24H") Duration slaP2,
        @DefaultValue("PT72H") Duration slaP3,
        @DefaultValue("0.25") double nearDeadlineFraction,
        @DefaultValue("PT50S") Duration telemetryStaleAfter,
        @DefaultValue("SHOW_FLAGGED") StaleReading staleReading,
        @DefaultValue("KEEP_TRIP") TicketPolicy.InUseVehicle inUseVehicle,
        @DefaultValue("ESCALATE") TicketPolicy.StricterRepeat stricterRepeat,
        @DefaultValue("false") boolean enforceCategorySeverity,
        @DefaultValue("false") boolean resolveFromAssigned,
        @DefaultValue("ANY_AGE") TicketWorkPolicy.FaultReading releaseFaultReading) {
    /** The open product decisions as one value (see {@link TicketPolicy}). */
    TicketPolicy ticketPolicy() {
        return new TicketPolicy(inUseVehicle, stricterRepeat, enforceCategorySeverity);
    }

    /** The open WW-35 decisions as one value (see {@link TicketWorkPolicy}). */
    TicketWorkPolicy ticketWorkPolicy() {
        return new TicketWorkPolicy(resolveFromAssigned, releaseFaultReading);
    }
}
