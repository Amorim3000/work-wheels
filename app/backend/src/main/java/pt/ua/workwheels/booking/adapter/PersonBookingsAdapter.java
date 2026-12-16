package pt.ua.workwheels.booking.adapter;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import pt.ua.workwheels.booking.application.BookingCancellation;
import pt.ua.workwheels.booking.api.TripReads;
import pt.ua.workwheels.organization.api.PersonBookingsPort;

@Component
public class PersonBookingsAdapter implements PersonBookingsPort {
    private final BookingCancellation cancellation;
    private final TripReads trips;

    public PersonBookingsAdapter(BookingCancellation cancellation, TripReads trips) {
        this.cancellation = cancellation;
        this.trips = trips;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY, readOnly = true)
    public boolean hasActiveTrip(String subject) {
        return trips.activeTripOf(subject).isPresent();
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public int cancelBookingsWithoutTrip(String subject) {
        return cancellation.cancelAllOf(subject);
    }
}
