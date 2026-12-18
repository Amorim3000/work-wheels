package pt.ua.workwheels.organization.api;

import java.time.Duration;
import java.util.UUID;

/**
 * Rule values of one client organization at one version
 * (contracts/organization-api-rules-and-quota.md). Immutable: a booking that read it keeps what it
 * read (XD-09). The version increases on every change; WW-30 may store it as information only.
 */
public record UseRules(
        UUID organizationId,
        long version,
        Duration maxDuration,
        int minBatteryPercent,
        Duration turnaround,
        Duration noShow,
        long depositAmountCents,
        String depositCurrency) {}
