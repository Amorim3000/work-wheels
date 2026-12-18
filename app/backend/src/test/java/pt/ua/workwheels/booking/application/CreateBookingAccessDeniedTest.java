package pt.ua.workwheels.booking.application;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;

class CreateBookingAccessDeniedTest {
    @Test
    void missingDepartmentUsesTheCallerAccessDeniedException() {
        AccessDeniedException exception = CreateBooking.departmentAccessDenied();

        assertThat(exception)
                .isExactlyInstanceOf(AccessDeniedException.class)
                .hasMessage("Department not found for caller");
    }
}
