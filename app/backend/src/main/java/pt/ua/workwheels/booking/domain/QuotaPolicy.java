package pt.ua.workwheels.booking.domain;

import java.time.Instant;
import java.util.List;

/**
 * BR2 department quota enforcement by peak simultaneity over unbuffered {@code [start_at,
 * quota_end)} intervals.
 */
public final class QuotaPolicy {
    private QuotaPolicy() {}

    public static int peakSimultaneous(List<BookingInterval> existing, BookingInterval request) {
        int peak = countActiveAt(existing, request.start());
        for (BookingInterval interval : existing) {
            Instant candidate = interval.start();
            if (candidate.isAfter(request.start()) && candidate.isBefore(request.end())) {
                peak = Math.max(peak, countActiveAt(existing, candidate));
            }
        }
        return peak;
    }

    public static boolean admits(
            List<BookingInterval> existing, BookingInterval request, int effectiveQuota) {
        return peakSimultaneous(existing, request) + 1 <= effectiveQuota;
    }

    private static int countActiveAt(List<BookingInterval> existing, Instant instant) {
        int count = 0;
        for (BookingInterval interval : existing) {
            if (!instant.isBefore(interval.start()) && instant.isBefore(interval.end())) {
                count++;
            }
        }
        return count;
    }
}
