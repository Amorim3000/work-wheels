package pt.ua.workwheels.reporting.adapter.web;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.springframework.web.filter.OncePerRequestFilter;
import pt.ua.workwheels.iam.ReportingAccess;

/**
 * {@code workwheels.api.requests}: the population of the panel's latency and error rate. It wraps
 * the security chain, so refusals (401/403) are counted too. Its only tags are {@code server_error}
 * and, once XD-18 is approved, {@code organization}: an internal id or {@code none}.
 */
public class ApiRequestMetricsFilter extends OncePerRequestFilter {
    private final MeterRegistry registry;
    private final boolean organizationTag;

    public ApiRequestMetricsFilter(MeterRegistry registry, boolean organizationTag) {
        this.registry = registry;
        this.organizationTag = organizationTag;
        register("none");
    }

    /**
     * Both {@code server_error} series, at zero until used: {@code increase()} ignores what a
     * series already holds at its first scrape, so one born with the first 500 would hide it.
     */
    private void register(String organization) {
        timer(false, organization);
        timer(true, organization);
    }

    private Timer timer(boolean serverError, String organization) {
        Timer.Builder timer =
                Timer.builder("workwheels.api.requests")
                        .tag("server_error", Boolean.toString(serverError))
                        .serviceLevelObjectives(SLO_BUCKETS);
        if (organizationTag) {
            timer.tag("organization", organization);
        }
        return timer.register(registry);
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getRequestURI().substring(request.getContextPath().length());
        return !path.startsWith("/api/v1/") || path.equals("/api/v1/status");
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        long start = System.nanoTime();
        boolean completed = false;
        try {
            chain.doFilter(request, response);
            completed = true;
        } finally {
            // An exception that escapes is turned into a 500 by the container, after this filter.
            record(request, !completed || response.getStatus() >= 500, System.nanoTime() - start);
        }
    }

    private void record(HttpServletRequest request, boolean serverError, long nanos) {
        String organization =
                request.getAttribute(ReportingAccess.CALLER_ORGANIZATION) instanceof UUID id
                        ? id.toString()
                        : "none";
        // Organizations are only known once they call, so their first scrape interval stays a gap.
        register(organization);
        timer(serverError, organization).record(nanos, TimeUnit.NANOSECONDS);
    }

    /** The SLO1/2/5 thresholds (500, 300, 800 ms) are bucket edges. */
    private static final Duration[] SLO_BUCKETS = {
        Duration.ofMillis(50),
        Duration.ofMillis(100),
        Duration.ofMillis(200),
        Duration.ofMillis(300),
        Duration.ofMillis(500),
        Duration.ofMillis(800),
        Duration.ofSeconds(1),
        Duration.ofSeconds(2),
        Duration.ofSeconds(5),
        Duration.ofSeconds(10)
    };
}
