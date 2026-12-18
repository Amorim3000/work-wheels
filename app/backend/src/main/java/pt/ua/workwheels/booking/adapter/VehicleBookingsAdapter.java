package pt.ua.workwheels.booking.adapter;

import java.time.Clock;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import pt.ua.workwheels.booking.application.BookingStore;
import pt.ua.workwheels.maintenance.api.VehicleBookingsQuery;

@Component
public class VehicleBookingsAdapter implements VehicleBookingsQuery {
    private final BookingStore repository;
    private final Clock clock;

    public VehicleBookingsAdapter(BookingStore repository, Clock clock) {
        this.repository = repository;
        this.clock = clock;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY, readOnly = true)
    public boolean hasUnfinishedBooking(UUID vehicleId) {
        return repository.hasUnfinishedBooking(vehicleId, clock.instant());
    }
}
