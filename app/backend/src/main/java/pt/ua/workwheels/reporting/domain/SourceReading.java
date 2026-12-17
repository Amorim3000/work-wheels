package pt.ua.workwheels.reporting.domain;

import java.util.OptionalDouble;

/** What the metrics source said about one metric. It never decides "available". */
public sealed interface SourceReading {
    /** {@code value} in the reported unit, raw: the policy judges it. {@code coverage} in 0..1. */
    record Answered(OptionalDouble value, double sampleCount, double coverage)
            implements SourceReading {}

    /** Down, slow, an error or an answer that cannot be read. */
    record Unreachable() implements SourceReading {}

    /** No series exists for this scope, so nothing is asked (XD-18 pending). */
    record NotCollected() implements SourceReading {}
}
