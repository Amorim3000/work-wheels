package pt.ua.workwheels.booking;

import static org.mockito.Mockito.doAnswer;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.util.AopTestUtils;
import pt.ua.workwheels.booking.application.BookingStore;
import pt.ua.workwheels.booking.support.ChangeCancelSupport;

class ChangeBookingStartIT extends ChangeCancelSupport {
    @MockitoSpyBean private BookingStore bookings;

    @ParameterizedTest
    @ValueSource(ints = {0, 1})
    void changedStartMustStillBeFutureWhenBookingLockIsAcquired(int microsPastStart) {
        UUID booking = reserve(employee, vehicle, at(60), 30);
        Instant newStart = at(0);
        Map<String, Object> before = row(booking);
        doAnswer(
                        invocation -> {
                            Object locked = invocation.callRealMethod();
                            CLOCK.set(newStart.plus(microsPastStart, ChronoUnit.MICROS));
                            return locked;
                        })
                .when(AopTestUtils.<BookingStore>getUltimateTargetObject(bookings))
                .lockByIdForOwner(booking, employee);

        Answer answer = change(booking, employee, newStart, null);

        refusedUnchanged(booking, before, answer, 422, "VALIDATION_FAILED");
    }
}
