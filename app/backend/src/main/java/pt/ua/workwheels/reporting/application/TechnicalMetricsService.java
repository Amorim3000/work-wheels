package pt.ua.workwheels.reporting.application;

import java.time.Clock;
import java.util.EnumMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import pt.ua.workwheels.reporting.domain.AvailabilityPolicy;
import pt.ua.workwheels.reporting.domain.DashboardValidationException;
import pt.ua.workwheels.reporting.domain.MeasurementPeriod;
import pt.ua.workwheels.reporting.domain.MetricKind;
import pt.ua.workwheels.reporting.domain.MetricsScope;
import pt.ua.workwheels.reporting.domain.PlatformHealth;
import pt.ua.workwheels.reporting.domain.PlatformHealthSource;
import pt.ua.workwheels.reporting.domain.SourceReading;
import pt.ua.workwheels.reporting.domain.TechnicalMetricsReport;
import pt.ua.workwheels.reporting.domain.TechnicalMetricsSource;
import pt.ua.workwheels.reporting.domain.UnknownOrganizationException;

/**
 * WW-117: one read-only answer about one period. The caller's scope arrives already authorized (by
 * {@code iam}); this service only refuses to widen it. It shares nothing with the fleet dashboard
 * (WW-26) but the module, stores nothing and caches nothing.
 */
public class TechnicalMetricsService {
    private final TechnicalMetricsSource source;
    private final PlatformHealthSource health;
    private final AvailabilityPolicy policy;
    private final Clock clock;
    private final boolean organizationMetrics;

    public TechnicalMetricsService(
            TechnicalMetricsSource source,
            PlatformHealthSource health,
            AvailabilityPolicy policy,
            Clock clock,
            boolean organizationMetrics) {
        this.source = source;
        this.health = health;
        this.policy = policy;
        this.clock = clock;
        this.organizationMetrics = organizationMetrics;
    }

    /**
     * @param scope what the authenticated caller may see; the platform scope is for fleet managers
     *     and admins, who also receive the platform health
     * @param clientId optional request text; it can only confirm a client manager's own
     *     organization
     */
    public TechnicalMetricsReport report(MetricsScope scope, String period, String clientId) {
        MeasurementPeriod window = MeasurementPeriod.of(period, clock.instant());
        confirm(scope, clientId);
        boolean platform = scope instanceof MetricsScope.Platform;
        // The health check runs beside the queries, so a slow one does not add to their budget.
        CompletableFuture<PlatformHealth> platformHealth =
                platform
                        ? CompletableFuture.supplyAsync(
                                health::current, task -> Thread.ofVirtual().start(task))
                        : CompletableFuture.completedFuture(null);
        Map<MetricKind, SourceReading> readings =
                platform || organizationMetrics ? source.read(window, scope) : notCollected();
        return new TechnicalMetricsReport(
                window,
                scope,
                policy.evaluate(
                        MetricKind.API_LATENCY_P95, readings.get(MetricKind.API_LATENCY_P95)),
                policy.evaluate(MetricKind.ERROR_RATE, readings.get(MetricKind.ERROR_RATE)),
                policy.evaluate(
                        MetricKind.TELEMETRY_LAG_P95, readings.get(MetricKind.TELEMETRY_LAG_P95)),
                platformHealth.join());
    }

    private static void confirm(MetricsScope scope, String clientId) {
        if (clientId == null || clientId.isBlank()) {
            return;
        }
        UUID requested;
        try {
            requested = UUID.fromString(clientId.strip());
        } catch (IllegalArgumentException e) {
            throw new DashboardValidationException("clientId", "must be an organization id");
        }
        if (!(scope instanceof MetricsScope.Organization own)) {
            throw new DashboardValidationException(
                    "clientId", "choosing one organization is not available");
        }
        if (!own.organizationId().equals(requested)) {
            throw new UnknownOrganizationException();
        }
    }

    private static Map<MetricKind, SourceReading> notCollected() {
        Map<MetricKind, SourceReading> readings = new EnumMap<>(MetricKind.class);
        for (MetricKind kind : MetricKind.values()) {
            readings.put(kind, new SourceReading.NotCollected());
        }
        return readings;
    }
}
