package pt.ua.workwheels.reporting.domain;

import java.time.Instant;

/** A fault ticket from opening to resolution (WW-90 AC3). */
public record RepairSpan(Instant openedAt, Instant resolvedAt) {
    public RepairSpan {
        if (resolvedAt.isBefore(openedAt)) {
            throw new IllegalArgumentException("A repair cannot end before it starts");
        }
    }
}
