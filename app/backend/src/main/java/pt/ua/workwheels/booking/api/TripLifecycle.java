package pt.ua.workwheels.booking.api;

import java.util.UUID;

public interface TripLifecycle {
    TransitionOutcome markOverdue(UUID tripId);

    TransitionOutcome closeAfterRecovery(UUID tripId);
}
