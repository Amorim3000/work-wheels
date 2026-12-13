package pt.ua.workwheels.booking.adapter;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Component;
import pt.ua.workwheels.booking.application.BookingStore;
import pt.ua.workwheels.reporting.domain.QuotaUsageSource;

@Component
public class QuotaUsageAdapter implements QuotaUsageSource {
    private final BookingStore repository;

    public QuotaUsageAdapter(BookingStore repository) {
        this.repository = repository;
    }

    @Override
    public Map<UUID, Integer> usageAt(UUID organizationId, Instant asOf) {
        return repository.usageAt(organizationId, asOf);
    }
}
