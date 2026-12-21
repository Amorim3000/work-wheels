package pt.ua.workwheels.booking.application;

import java.time.Clock;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pt.ua.workwheels.booking.api.MyBookings;
import pt.ua.workwheels.organization.api.TenantContext;

@Service
public class MyBookingsService implements MyBookings {
    private final BookingStore bookings;
    private final Clock clock;

    public MyBookingsService(BookingStore bookings, Clock clock) {
        this.bookings = bookings;
        this.clock = clock;
    }

    @Override
    @Transactional(readOnly = true)
    public List<Upcoming> upcoming(String subject, int limit) {
        if (limit < 1 || limit > 100) throw new IllegalArgumentException("limit must be 1..100");
        return bookings
                .upcomingMine(
                        TenantContext.current().organizationId(), subject, clock.instant(), limit)
                .stream()
                .map(b -> new Upcoming(b.id(), b.hubId(), b.vehicleType(), b.startAt(), b.endAt()))
                .toList();
    }
}
