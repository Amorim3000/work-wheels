package pt.ua.workwheels.booking.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;

class QuotaPolicyTest {
    @Test
    void adjacentBookingsNeverCountAsSimultaneousInPeak() {
        Instant t9 = Instant.parse("2026-12-15T09:00:00Z");
        Instant t930 = Instant.parse("2026-12-15T09:30:00Z");
        Instant t10 = Instant.parse("2026-12-15T10:00:00Z");
        Instant t1030 = Instant.parse("2026-12-15T10:30:00Z");
        Instant t11 = Instant.parse("2026-12-15T11:00:00Z");

        List<BookingInterval> existing =
                List.of(BookingInterval.of(t9, t10), BookingInterval.of(t10, t11));
        BookingInterval request = BookingInterval.of(t930, t1030);

        assertThat(QuotaPolicy.peakSimultaneous(existing, request)).isEqualTo(1);
        assertThat(QuotaPolicy.admits(existing, request, 2)).isTrue();
        assertThat(QuotaPolicy.admits(existing, request, 1)).isFalse();
        assertThat(QuotaPolicy.admits(existing, request, 0)).isFalse();
    }

    @Test
    void peakNeverExceedsOverlapCountAndMatchesDiscreteSweepAcross500SeededTrials() {
        Random rng = new Random(42L);
        Instant base = Instant.parse("2026-12-15T00:00:00Z");
        for (int trial = 0; trial < 500; trial++) {
            int n = rng.nextInt(13);
            List<BookingInterval> existing = new ArrayList<>(n);
            for (int i = 0; i < n; i++) {
                int s = rng.nextInt(21);
                existing.add(
                        BookingInterval.of(
                                base.plusSeconds(s * 60L), base.plusSeconds((s + 5) * 60L)));
            }
            int reqStart = rng.nextInt(16);
            int reqDur = 1 + rng.nextInt(10);
            BookingInterval req =
                    BookingInterval.of(
                            base.plusSeconds(reqStart * 60L),
                            base.plusSeconds((reqStart + reqDur) * 60L));

            int peak = QuotaPolicy.peakSimultaneous(existing, req);

            int brute = 0;
            for (int m = reqStart; m < reqStart + reqDur; m++) {
                Instant probe = base.plusSeconds(m * 60L + 30L);
                int c = 0;
                for (BookingInterval b : existing) {
                    if (!probe.isBefore(b.start()) && probe.isBefore(b.end())) {
                        c++;
                    }
                }
                brute = Math.max(brute, c);
            }
            assertThat(peak).isEqualTo(brute);
        }
    }
}
