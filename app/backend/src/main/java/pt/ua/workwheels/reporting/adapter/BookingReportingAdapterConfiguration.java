package pt.ua.workwheels.reporting.adapter;

import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import pt.ua.workwheels.booking.api.CompletedTrips;
import pt.ua.workwheels.reporting.domain.CompletedTripSource;

@Configuration(proxyBeanMethods = false)
public class BookingReportingAdapterConfiguration {
    @Bean
    @ConditionalOnMissingBean(CompletedTripSource.class)
    @ConditionalOnProperty(
            name = "work-wheels.reporting.booking-completed-trip-source.enabled",
            havingValue = "true",
            matchIfMissing = true)
    CompletedTripSource bookingCompletedTripSource(CompletedTrips trips) {
        return new BookingCompletedTripAdapter(trips);
    }
}
