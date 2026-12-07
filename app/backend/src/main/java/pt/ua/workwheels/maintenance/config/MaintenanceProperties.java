package pt.ua.workwheels.maintenance.config;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import pt.ua.workwheels.maintenance.domain.TicketPolicy;

/**
 * BR16 SLA hours (a client contract term; approved defaults 4/24/72 h) and decision D1: a ticket is
 * "near its deadline" when its time left is at most {@code nearDeadlineFraction} of its SLA window.
 */
@ConfigurationProperties("work-wheels.maintenance")
public record MaintenanceProperties(
        @DefaultValue("PT4H") Duration slaP1,
        @DefaultValue("PT24H") Duration slaP2,
        @DefaultValue("PT72H") Duration slaP3,
        @DefaultValue("0.25") double nearDeadlineFraction,
        @DefaultValue("KEEP_TRIP") TicketPolicy.InUseVehicle inUseVehicle,
        @DefaultValue("ESCALATE") TicketPolicy.StricterRepeat stricterRepeat,
        @DefaultValue("false") boolean enforceCategorySeverity) {
    /** The open product decisions as one value (see {@link TicketPolicy}). */
    TicketPolicy ticketPolicy() {
        return new TicketPolicy(inUseVehicle, stricterRepeat, enforceCategorySeverity);
    }
}
