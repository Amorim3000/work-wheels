package pt.ua.workwheels.booking.adapter;

import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import pt.ua.workwheels.booking.api.TripReads;
import pt.ua.workwheels.booking.application.BookingCancellation;
import pt.ua.workwheels.organization.api.PersonBookingsPort;

@Configuration(proxyBeanMethods = false)
public class BookingPortConfiguration {
    @Bean
    @ConditionalOnMissingBean(PersonBookingsPort.class)
    PersonBookingsPort personBookingsPort(BookingCancellation cancellation, TripReads trips) {
        return new PersonBookingsAdapter(cancellation, trips);
    }
}
