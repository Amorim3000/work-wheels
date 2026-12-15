package pt.ua.workwheels.reporting;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import pt.ua.workwheels.reporting.adapter.prometheus.PromQueries;
import pt.ua.workwheels.reporting.domain.MeasurementPeriod;
import pt.ua.workwheels.reporting.domain.MetricsScope;

/**
 * The adapter's queries are exactly the ones promtool proves
 * (app/monitoring/technical-metrics.test.yml), so the two cannot drift apart.
 */
class PromQueriesTest {
    private static final Path PROVED = Path.of("../monitoring/technical-metrics.test.yml");
    private static final MeasurementPeriod HOUR =
            MeasurementPeriod.of("PT1H", Instant.parse("2026-12-07T10:00:00Z"));

    private static void assertProved(MetricsScope scope, int queries) throws IOException {
        String proved = Files.readString(PROVED);
        assertThat(PromQueries.render(HOUR, scope, Duration.ofSeconds(15)))
                .hasSize(queries)
                .allSatisfy((reading, query) ->
                        assertThat(proved).as(reading.name()).contains("expr: '" + query + "'"));
    }

    @Test
    void thePlatformQueriesAreTheProvedOnes() throws IOException {
        assertProved(new MetricsScope.Platform(), 7);
    }

    @Test
    void theOrganizationQueriesAreTheProvedOnesAndAskForNoLag() throws IOException {
        assertProved(
                new MetricsScope.Organization(
                        UUID.fromString("11111111-1111-1111-1111-111111111111")),
                4);
    }
}
