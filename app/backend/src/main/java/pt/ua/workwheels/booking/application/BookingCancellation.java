package pt.ua.workwheels.booking.application;

import java.time.Clock;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class BookingCancellation {
    private final BookingStore repository;
    private final Clock clock;

    public BookingCancellation(BookingStore repository, Clock clock) {
        this.repository = repository;
        this.clock = clock;
    }

    @Transactional(propagation = Propagation.MANDATORY, readOnly = true)
    public boolean hasActiveTrip(String subject) {
        return repository.hasActiveTrip(subject);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public int cancelAllOf(String subject) {
        return repository.cancelAllWithoutTrip(subject, clock.instant());
    }
}
