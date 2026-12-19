package pt.ua.workwheels.booking.adapter.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

class TripStartRateLimiterTest {
    @Test
    void sharesTenRequestWindowBySubjectAndExpiresAtTheSixtySecondBoundary() {
        AtomicReference<Instant> now = new AtomicReference<>(Instant.parse("2026-12-17T12:00:00Z"));
        Clock clock =
                new Clock() {
                    @Override
                    public ZoneId getZone() {
                        return ZoneId.of("UTC");
                    }

                    @Override
                    public Clock withZone(ZoneId zone) {
                        return this;
                    }

                    @Override
                    public Instant instant() {
                        return now.get();
                    }
                };
        TripStartRateLimiter limiter = new TripStartRateLimiter(10, Duration.ofSeconds(60), clock);

        for (int i = 0; i < 10; i++) assertThat(limiter.allow("employee-1")).isTrue();
        assertThat(limiter.allow("employee-1")).isFalse();
        assertThat(limiter.allow("employee-2")).isTrue();

        now.set(now.get().plusSeconds(30));
        assertThat(limiter.retryAfterSeconds("employee-1")).isEqualTo(30);
        now.set(now.get().plusSeconds(30));
        assertThat(limiter.allow("employee-1")).isTrue();
    }

    @Test
    void aHundredConcurrentRequestsAdmitOnlyTenForOneSubject() throws Exception {
        Clock clock = Clock.fixed(Instant.parse("2026-12-17T12:00:00Z"), ZoneId.of("UTC"));
        TripStartRateLimiter limiter = new TripStartRateLimiter(10, Duration.ofSeconds(60), clock);
        var executor = Executors.newFixedThreadPool(100);
        var barrier = new CyclicBarrier(100);
        var results = new ArrayList<java.util.concurrent.Future<Boolean>>();
        try {
            for (int i = 0; i < 100; i++)
                results.add(
                        executor.submit(() -> {
                            barrier.await();
                            return limiter.allow("employee-1");
                        }));
            long admitted = 0;
            for (var result : results) if (result.get()) admitted++;
            assertThat(admitted).isEqualTo(10);
        } finally {
            executor.shutdownNow();
        }
    }
}
