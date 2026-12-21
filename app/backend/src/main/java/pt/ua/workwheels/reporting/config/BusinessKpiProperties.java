package pt.ua.workwheels.reporting.config;

import java.time.Instant;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import pt.ua.workwheels.reporting.domain.AvailabilityRule;

/**
 * WW-90 parameters of product decisions (PO, 19 Dec 2026, #175).
 *
 * @param availabilityRule Q-01, decided by the PO on 19 Dec 2026: SERVICEABLE (active and not in
 *     maintenance, so RESERVED and IN_USE count). LITERAL is kept for comparison only
 * @param tripsRecordedSince Q-02 / FR-006: when trip recording started in this deployment (the #162
 *     release). Unset: the instant the migration that created the trip table (V24) ran in this
 *     deployment's database, never earlier than the first recorded trip (review of 20 Dec, #179).
 *     Set it only to a later instant.
 */
@ConfigurationProperties("work-wheels.reporting.business-kpis")
public record BusinessKpiProperties(
        @DefaultValue("SERVICEABLE") AvailabilityRule availabilityRule,
        Instant tripsRecordedSince) {}
