package pt.ua.workwheels.reporting.domain;

import java.time.Instant;
import java.util.UUID;

/** Keyset position in a history: the last trip already shown, by {@code (actualStart, id)}. */
public record HistoryPosition(Instant actualStart, UUID tripId) {}
