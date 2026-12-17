package pt.ua.workwheels.booking.adapter.web;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.Map;

/** Process-local rolling-window limiter shared by both trip start routes (Q-21). */
final class TripStartRateLimiter {
    private final int limit;
    private final Duration window;
    private final Clock clock;
    private final Map<String, ArrayDeque<Instant>> requests = new HashMap<>();

    TripStartRateLimiter(int limit, Duration window, Clock clock) {
        if (limit < 1 || window.isZero() || window.isNegative())
            throw new IllegalArgumentException("start rate limit must be positive");
        this.limit = limit;
        this.window = window;
        this.clock = clock;
    }

    synchronized boolean allow(String subject) {
        Instant now = clock.instant();
        ArrayDeque<Instant> events =
                requests.computeIfAbsent(subject, ignored -> new ArrayDeque<>());
        Instant cutoff = now.minus(window);
        while (!events.isEmpty() && !events.peekFirst().isAfter(cutoff)) events.removeFirst();
        if (events.size() >= limit) return false;
        events.addLast(now);
        if (requests.size() > 10_000)
            requests.entrySet()
                    .removeIf(entry -> {
                        ArrayDeque<Instant> queue = entry.getValue();
                        while (!queue.isEmpty() && !queue.peekFirst().isAfter(cutoff))
                            queue.removeFirst();
                        return queue.isEmpty();
                    });
        return true;
    }

    synchronized long retryAfterSeconds(String subject) {
        ArrayDeque<Instant> events = requests.get(subject);
        if (events == null || events.isEmpty()) return 1;
        Duration remaining = Duration.between(clock.instant(), events.peekFirst().plus(window));
        return Math.max(1, (remaining.toMillis() + 999) / 1000);
    }
}
