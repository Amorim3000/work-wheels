package pt.ua.workwheels.booking.application;

import java.util.UUID;
import pt.ua.workwheels.booking.domain.Trip;
import pt.ua.workwheels.booking.domain.TripStatus;

/** 409: the booking is not in a state that allows the change or the cancel. */
public class BookingStateException extends RuntimeException {
    private final String code;
    private final UUID tripId;

    public BookingStateException(String code, String detail) {
        this(code, detail, null);
    }

    private BookingStateException(String code, String detail, UUID tripId) {
        super(detail);
        this.code = code;
        this.tripId = tripId;
    }

    public String code() {
        return code;
    }

    /** The trip to end instead; null unless the code is BOOKING_IN_PROGRESS. */
    public UUID tripId() {
        return tripId;
    }

    static BookingStateException released() {
        return new BookingStateException(
                "BOOKING_RELEASED", "The booking was released because the trip was not started.");
    }

    /** A STARTED booking stays STARTED after its trip, so the trip says which case this is. */
    static BookingStateException started(UUID bookingId, TripStore trips) {
        Trip trip = trips.findByBooking(bookingId).orElse(null);
        if (trip == null
                || trip.status() == TripStatus.IN_PROGRESS
                || trip.status() == TripStatus.OVERDUE) {
            return new BookingStateException(
                    "BOOKING_IN_PROGRESS",
                    "The trip has started. End the trip instead.",
                    trip == null ? null : trip.id());
        }
        return new BookingStateException(
                "BOOKING_ALREADY_USED", "The trip of this booking has already ended.");
    }
}
