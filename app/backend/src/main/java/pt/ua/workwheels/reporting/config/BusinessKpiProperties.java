package pt.ua.workwheels.reporting.config;

import java.time.Instant;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import pt.ua.workwheels.reporting.domain.AvailabilityRule;

/**
 * WW-90 parameters that wait for product decisions, so a decision changes configuration, not code.
 *
 * @param availabilityRule Q-01; LITERAL is the spec's current text (ADR 0013)
 * @param tripsRecordedSince Q-02 / FR-006: when trip recording started in this deployment (the #162
 *     release). Unset means unknown: utilization and uses per day stay unavailable.
 */
@ConfigurationProperties("work-wheels.reporting.business-kpis")
public record BusinessKpiProperties(
        @DefaultValue("LITERAL") AvailabilityRule availabilityRule, Instant tripsRecordedSince) {}
