package pt.ua.workwheels.booking.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.Test;

class BookingRequestPolicyTest {
    private static final Instant NOW = Instant.parse("2026-12-15T10:00:00Z");

    @Test
    void acceptsTheOrganizationMaximumAndRejectsOneMinuteMore() {
        var exact = BookingRequestPolicy.parse("now", 120);
        BookingRequestPolicy.validate(exact, Duration.ofMinutes(120), NOW);

        var tooLong = BookingRequestPolicy.parse("now", 121);
        assertThatThrownBy(
                        () -> BookingRequestPolicy.validate(tooLong, Duration.ofMinutes(120), NOW))
                .isInstanceOf(BookingRequestPolicy.ValidationException.class)
                .satisfies(error ->
                        assertThat(((BookingRequestPolicy.ValidationException) error).code())
                                .isEqualTo("MAX_DURATION"));
    }

    @Test
    void appliesTheOrganizationSpecificMaximum() {
        var request = BookingRequestPolicy.parse("now", 91);

        assertThatThrownBy(
                        () -> BookingRequestPolicy.validate(request, Duration.ofMinutes(90), NOW))
                .isInstanceOf(BookingRequestPolicy.ValidationException.class)
                .satisfies(error ->
                        assertThat(((BookingRequestPolicy.ValidationException) error).code())
                                .isEqualTo("MAX_DURATION"));
    }

    @Test
    void acceptsTheMinimumDurationAndComputesTheEffectiveStart() {
        var immediate = BookingRequestPolicy.parse("now", 1);
        var explicit = BookingRequestPolicy.parse("2026-12-15T13:00:00+03:00", 1);

        BookingRequestPolicy.validate(immediate, Duration.ofMinutes(120), NOW);
        BookingRequestPolicy.validate(explicit, Duration.ofMinutes(120), NOW);
        assertThat(immediate.duration()).isEqualTo(Duration.ofMinutes(1));
        assertThat(immediate.effectiveStart(NOW)).isEqualTo(NOW);
        assertThat(explicit.effectiveStart(NOW)).isEqualTo(Instant.parse("2026-12-15T10:00:00Z"));
    }

    @Test
    void acceptsExactlyThirtyDaysAndRejectsOneSecondBeyond() {
        var exact = BookingRequestPolicy.parse("2027-01-14T10:00:00Z", 30);
        BookingRequestPolicy.validateHorizon(exact, NOW);

        var beyond = BookingRequestPolicy.parse("2027-01-14T10:00:01Z", 30);
        assertThatThrownBy(() -> BookingRequestPolicy.validateHorizon(beyond, NOW))
                .isInstanceOf(BookingRequestPolicy.ValidationException.class)
                .satisfies(error ->
                        assertThat(((BookingRequestPolicy.ValidationException) error).code())
                                .isEqualTo("VALIDATION_FAILED"));
    }

    @Test
    void requiresAnOffsetAndRejectsPastStarts() {
        assertThatThrownBy(() -> BookingRequestPolicy.parse("2026-12-15T10:00:00", 30))
                .isInstanceOf(BookingRequestPolicy.ValidationException.class)
                .satisfies(error ->
                        assertThat(((BookingRequestPolicy.ValidationException) error).fields())
                                .extracting(BookingRequestPolicy.FieldError::field)
                                .contains("start"));

        var past = BookingRequestPolicy.parse("2026-12-15T09:59:59Z", 30);
        assertThatThrownBy(() -> BookingRequestPolicy.validateStartNotPast(past, NOW))
                .isInstanceOf(BookingRequestPolicy.ValidationException.class);
        assertThatThrownBy(() -> BookingRequestPolicy.validate(past, Duration.ofMinutes(120), NOW))
                .isInstanceOf(BookingRequestPolicy.ValidationException.class)
                .satisfies(error ->
                        assertThat(((BookingRequestPolicy.ValidationException) error).code())
                                .isEqualTo("VALIDATION_FAILED"));
    }

    @Test
    void preservesTheInstantExpressedByTheRequestOffset() {
        var request = BookingRequestPolicy.parse("2026-12-15T13:00:00+03:00", 30);

        assertThat(request.explicitStart()).isEqualTo(Instant.parse("2026-12-15T10:00:00Z"));
    }

    @Test
    void requiresFiveMinutesForFutureStartsAndTreatsTheReferenceInstantAsImmediate() {
        var immediate = BookingRequestPolicy.parse("now", 30);
        var exactReference = BookingRequestPolicy.parse(NOW.toString(), 30);
        var fourMinutes = BookingRequestPolicy.parse(NOW.plusSeconds(239).toString(), 30);
        var exactFiveMinutes = BookingRequestPolicy.parse(NOW.plusSeconds(300).toString(), 30);
        var later = BookingRequestPolicy.parse(NOW.plusSeconds(301).toString(), 30);

        assertThat(immediate.startsImmediatelyAt(NOW)).isTrue();
        assertThat(exactReference.startsImmediatelyAt(NOW)).isTrue();
        assertThat(fourMinutes.startsImmediatelyAt(NOW)).isFalse();
        assertThatThrownBy(
                        () -> BookingRequestPolicy.validate(fourMinutes, Duration.ofHours(2), NOW))
                .isInstanceOf(BookingRequestPolicy.ValidationException.class)
                .satisfies(error -> {
                    var validation = (BookingRequestPolicy.ValidationException) error;
                    assertThat(validation.code()).isEqualTo("VALIDATION_FAILED");
                    assertThat(validation.fields())
                            .extracting(BookingRequestPolicy.FieldError::field)
                            .containsExactly("start");
                });
        BookingRequestPolicy.validate(exactFiveMinutes, Duration.ofHours(2), NOW);
        BookingRequestPolicy.validate(later, Duration.ofHours(2), NOW);
    }
}
