package pt.ua.workwheels.reporting;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.OptionalDouble;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import pt.ua.workwheels.reporting.application.TechnicalMetricsService;
import pt.ua.workwheels.reporting.domain.AvailabilityPolicy;
import pt.ua.workwheels.reporting.domain.DashboardValidationException;
import pt.ua.workwheels.reporting.domain.MetricKind;
import pt.ua.workwheels.reporting.domain.MetricsScope;
import pt.ua.workwheels.reporting.domain.PlatformHealth;
import pt.ua.workwheels.reporting.domain.SourceReading;
import pt.ua.workwheels.reporting.domain.TechnicalMetric.Status;
import pt.ua.workwheels.reporting.domain.TechnicalMetricsReport;
import pt.ua.workwheels.reporting.domain.UnknownOrganizationException;

class TechnicalMetricsServiceTest {
    private static final Instant NOW = Instant.parse("2026-12-07T10:00:00.750Z");
    private static final UUID OWN = UUID.randomUUID();
    private final List<MetricsScope> asked = new ArrayList<>();

    private TechnicalMetricsService service(boolean organizationMetrics) {
        return new TechnicalMetricsService(
                (period, scope) -> {
                    asked.add(scope);
                    Map<MetricKind, SourceReading> readings = new EnumMap<>(MetricKind.class);
                    for (MetricKind kind : MetricKind.values()) {
                        readings.put(
                                kind, new SourceReading.Answered(OptionalDouble.of(0.5), 200, 1));
                    }
                    return readings;
                },
                () -> PlatformHealth.DOWN,
                new AvailabilityPolicy(100, 0.9),
                Clock.fixed(NOW, ZoneOffset.UTC),
                organizationMetrics);
    }

    @Test
    void thePlatformViewAsksForThePlatformAndCarriesTheHealth() {
        TechnicalMetricsReport report =
                service(false).report(new MetricsScope.Platform(), null, null);

        assertThat(report.period().from()).isEqualTo("2026-12-07T09:00:00Z");
        assertThat(report.period().to()).isEqualTo("2026-12-07T10:00:00Z");
        assertThat(report.apiLatencyP95().status()).isEqualTo(Status.AVAILABLE);
        assertThat(report.platformHealth()).isEqualTo(PlatformHealth.DOWN);
        assertThat(asked).containsExactly(new MetricsScope.Platform());
    }

    @Test
    void untilTheAmendmentAClientManagerGetsNoNumbersAndNothingIsQueried() {
        TechnicalMetricsReport report =
                service(false).report(new MetricsScope.Organization(OWN), "PT15M", null);

        assertThat(report.scope()).isEqualTo(new MetricsScope.Organization(OWN));
        assertThat(List.of(report.apiLatencyP95(), report.errorRate(), report.telemetryLagP95()))
                .allSatisfy(metric -> {
                    assertThat(metric.status()).isEqualTo(Status.SCOPE_NOT_COLLECTED);
                    assertThat(metric.value()).isNull();
                    assertThat(metric.sampleCount()).isNull();
                });
        assertThat(report.platformHealth()).isNull();
        assertThat(asked).isEmpty();
    }

    @Test
    void onceEnabledAClientManagerAsksOnlyForTheirOwnOrganization() {
        TechnicalMetricsReport report =
                service(true).report(new MetricsScope.Organization(OWN), "PT1H", OWN.toString());

        assertThat(report.apiLatencyP95().status()).isEqualTo(Status.AVAILABLE);
        assertThat(asked).containsExactly(new MetricsScope.Organization(OWN));
    }

    @Test
    void anotherOrganizationIsNotFoundAndNothingIsQueried() {
        assertThatThrownBy(() ->
                        service(true)
                                .report(
                                        new MetricsScope.Organization(OWN),
                                        null,
                                        UUID.randomUUID().toString()))
                .isInstanceOf(UnknownOrganizationException.class);
        assertThat(asked).isEmpty();
    }

    @Test
    void invalidInputIsRefusedBeforeAnyQuery() {
        TechnicalMetricsService service = service(false);
        MetricsScope platform = new MetricsScope.Platform();

        assertThatThrownBy(() -> service.report(platform, "PT2H", null))
                .isInstanceOfSatisfying(
                        DashboardValidationException.class,
                        e -> assertThat(e.field()).isEqualTo("period"));
        assertThatThrownBy(() -> service.report(platform, null, "\"} or vector(1) #"))
                .isInstanceOfSatisfying(
                        DashboardValidationException.class,
                        e -> assertThat(e.field()).isEqualTo("clientId"));
        // FLEET_MANAGER and ADMIN may not pick an organization while XD-18 is open.
        assertThatThrownBy(() -> service.report(platform, null, OWN.toString()))
                .isInstanceOf(DashboardValidationException.class);
        assertThat(asked).isEmpty();
    }
}
