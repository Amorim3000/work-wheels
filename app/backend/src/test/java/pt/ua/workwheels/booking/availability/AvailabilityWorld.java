package pt.ua.workwheels.booking.availability;

import java.util.List;
import pt.ua.workwheels.booking.availability.AvailabilityOracle.Hub;
import pt.ua.workwheels.booking.availability.AvailabilityOracle.Listed;
import pt.ua.workwheels.booking.availability.AvailabilityScenario.Request;

/**
 * A scenario installed behind the real search and the real booking operation. Two implementations:
 * {@link InMemoryAvailabilityWorld} (thousands of cases, no I/O) and {@link
 * PostgresAvailabilityWorld} (HTTP, security, SQL and row-level security).
 */
public interface AvailabilityWorld {
    /** {@code start} and {@code end} in minutes after the scenario's now. */
    record NextStart(int start, int end, int bikes) {}

    record SearchAnswer(
            String reason, List<Listed> bikes, NextStart nextFreeStart, List<Hub> otherHubs) {}

    /** {@code bike} is null and {@code code} set when the booking is refused. */
    record BookingAnswer(
            boolean accepted,
            String bike,
            String code,
            NextStart nextFreeStart,
            List<Hub> otherHubs) {}

    SearchAnswer search(Request request);

    /** Books for the same caller; a refusal changes nothing, an acceptance stays in the world. */
    BookingAnswer book(Request request);
}
