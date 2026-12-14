package pt.ua.workwheels.booking.adapter;

import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/** Enables Spring scheduling for the booking withdrawal reassignment sweep. */
@Configuration
@EnableScheduling
class BookingSchedulingConfiguration {}
