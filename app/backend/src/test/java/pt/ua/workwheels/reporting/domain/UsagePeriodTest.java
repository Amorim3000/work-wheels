package pt.ua.workwheels.reporting.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** Spec FR-010 and example E8: Lisbon calendar dates, half-open, at most one year. */
class UsagePeriodTest {
    private static final Instant NOW = Instant.parse("2026-12-07T10:00:00Z");

    private static UsagePeriod of(String from, String to) {
        return UsagePeriod.of(from, to, NOW);
    }

    @Test
    void theDefaultIsTheLastFullMonthInLisbon() {
        UsagePeriod period = of(null, null);

        assertThat(period.from()).isEqualTo(LocalDate.parse("2026-11-01"));
        assertThat(period.to()).isEqualTo(LocalDate.parse("2026-12-01"));
        assertThat(period.fromInstant()).isEqualTo(Instant.parse("2026-11-01T00:00:00Z"));
        assertThat(period.toInstant()).isEqualTo(Instant.parse("2026-12-01T00:00:00Z"));
    }

    @Test
    void theMonthIsTheLisbonOneEvenWhenUtcIsStillInThePreviousDay() {
        // 30 June 23:30 UTC is already 1 July in Lisbon, so last month is June.
        UsagePeriod period = UsagePeriod.of(null, null, Instant.parse("2026-06-30T23:30:00Z"));

        assertThat(period.from()).isEqualTo(LocalDate.parse("2026-06-01"));
    }

    @ParameterizedTest
    @CsvSource({
        "2026-10-25, 2026-10-26, 2026-10-24T23:00:00Z, 25",
        "2026-03-29, 2026-03-30, 2026-03-29T00:00:00Z, 23",
    })
    void daylightSavingDaysAre25And23Hours(String from, String to, Instant start, long hours) {
        UsagePeriod period = of(from, to);

        assertThat(period.fromInstant()).isEqualTo(start);
        assertThat(Duration.between(period.fromInstant(), period.toInstant()).toHours())
                .isEqualTo(hours);
    }

    @Test
    void aRangeOfExactlyOneYearAndOneStartingTodayAreAccepted() {
        assertThat(of("2025-12-01", "2026-12-01").to()).isEqualTo(LocalDate.parse("2026-12-01"));
        assertThat(of("2026-12-07", "2026-12-08").from()).isEqualTo(LocalDate.parse("2026-12-07"));
    }

    @ParameterizedTest
    @CsvSource({
        "2026-11-01, , to",
        ", 2026-11-01, from",
        "2026-13-01, 2026-12-01, from",
        "2026-11-01, tomorrow, to",
        "2026-11-01, 2026-11-01, to",
        "2026-11-02, 2026-11-01, to",
        "2025-11-30, 2026-12-01, to",
        "2026-12-08, 2026-12-09, from",
    })
    void invalidRangesNameTheWrongField(String from, String to, String field) {
        assertThatThrownBy(() -> of(from, to))
                .isInstanceOfSatisfying(
                        DashboardValidationException.class,
                        e -> assertThat(e.field()).isEqualTo(field));
    }
}
