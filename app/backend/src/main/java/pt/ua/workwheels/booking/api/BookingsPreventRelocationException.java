package pt.ua.workwheels.booking.api;

/** A relocation must be refused because Booking could not move every booking atomically. */
public final class BookingsPreventRelocationException extends RuntimeException {
    public BookingsPreventRelocationException() {
        super("relocation cannot start because one or more bookings cannot be reassigned");
    }
}
