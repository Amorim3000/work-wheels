package pt.ua.workwheels.billing.api;

public interface Settlement {
    ReleaseOutcome onTripEnded(TripEndFacts facts);
}
