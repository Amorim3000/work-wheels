package pt.ua.workwheels.reporting.adapter;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Component;
import pt.ua.workwheels.booking.api.CompletedTrips;
import pt.ua.workwheels.reporting.domain.CompletedTrip;
import pt.ua.workwheels.reporting.domain.CompletedTripSource;

/** Bridges reporting's local contract to booking's published completed-trip facts. */
@Component
public class BookingCompletedTripAdapter implements CompletedTripSource {
    private final CompletedTrips trips;
    public BookingCompletedTripAdapter(CompletedTrips trips) { this.trips = trips; }
    @Override public List<CompletedTrip> completedBetween(UUID organizationId, Instant from, Instant to) {
        return trips.between(organizationId, from, to).stream()
                .map(t -> new CompletedTrip(t.departmentId(), t.actualStart(), t.actualEnd())).toList();
    }
}
