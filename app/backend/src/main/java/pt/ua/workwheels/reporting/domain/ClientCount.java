package pt.ua.workwheels.reporting.domain;

import java.util.UUID;

/** One client's row: its vehicles, how many count as available, and whether it is short. */
public record ClientCount(
        UUID clientId, String name, long total, long available, boolean shortage) {}
