package pt.ua.workwheels.booking.adapter;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import pt.ua.workwheels.booking.application.BookingCancellation;
import pt.ua.workwheels.organization.api.PersonBookingsPort;

@Component
public class PersonBookingsAdapter implements PersonBookingsPort {
    private final BookingCancellation cancellation;

    public PersonBookingsAdapter(BookingCancellation cancellation) {
        this.cancellation = cancellation;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY, readOnly = true)
    public boolean hasActiveTrip(String subject) {
        return cancellation.hasActiveTrip(subject);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public int cancelBookingsWithoutTrip(String subject) {
        return cancellation.cancelAllOf(subject);
    }
}
