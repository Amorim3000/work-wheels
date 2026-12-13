package pt.ua.workwheels.booking.adapter;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Component;
import pt.ua.workwheels.booking.api.QuotaUsageQuery;
import pt.ua.workwheels.booking.application.BookingStore;

@Component
public class QuotaUsageAdapter implements QuotaUsageQuery {
    private final BookingStore repository;

    public QuotaUsageAdapter(BookingStore repository) {
        this.repository = repository;
    }

    @Override
    public Map<UUID, Integer> usageAt(UUID organizationId, Instant asOf) {
        return repository.usageAt(organizationId, asOf);
    }
}
