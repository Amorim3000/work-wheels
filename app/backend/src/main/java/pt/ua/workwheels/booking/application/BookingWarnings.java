package pt.ua.workwheels.booking.application;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pt.ua.workwheels.booking.domain.Booking;
import pt.ua.workwheels.booking.domain.BookingStatus;

/**
 * Warnings are derived when a booking is read, never stored (XD-11/RQ-05): a CONFIRMED booking
 * whose vehicle is inactive, in maintenance/retired, no longer allocated to the organization, away
 * from the booking's hub or relocating. One query for the whole page prevents an N+1 on reads.
 */
@Service
public class BookingWarnings {
    public static final String VEHICLE_WITHDRAWN = "VEHICLE_WITHDRAWN";

    private final BookingStore repository;

    public BookingWarnings(BookingStore repository) {
        this.repository = repository;
    }

    @Transactional(readOnly = true)
    public Map<UUID, List<String>> forBookings(
            UUID organizationId, String subject, List<Booking> bookings) {
        List<UUID> confirmed =
                bookings.stream()
                        .filter(b -> b.status() == BookingStatus.CONFIRMED)
                        .map(Booking::id)
                        .toList();
        if (confirmed.isEmpty()) {
            return Map.of();
        }
        Set<UUID> withdrawn =
                repository.withdrawnBookingIds(organizationId, subject, confirmed);
        if (withdrawn.isEmpty()) {
            return Map.of();
        }
        return withdrawn.stream()
                .collect(
                        java.util.stream.Collectors.toMap(
                                id -> id, id -> List.of(VEHICLE_WITHDRAWN)));
    }
}
