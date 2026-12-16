package pt.ua.workwheels.reporting;

import static org.assertj.core.api.Assertions.assertThat;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import pt.ua.workwheels.reporting.adapter.web.ApiRequestMetricsFilter;

/**
 * Prometheus' {@code increase()} ignores the value a series already has at its first scrape. A
 * series born with the first 500 would hide every error of that scrape interval, and the panel
 * would read 0 % as available.
 */
class ApiRequestMetricsFilterTest {

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void bothErrorSeriesExistAtZeroBeforeAnyRequest(boolean organizationTag) {
        var registry = new SimpleMeterRegistry();

        new ApiRequestMetricsFilter(registry, organizationTag);

        for (String serverError : new String[] {"true", "false"}) {
            var search = registry.find("workwheels.api.requests").tag("server_error", serverError);
            if (organizationTag) {
                search.tag("organization", "none");
            }
            assertThat(search.timer()).as(serverError).isNotNull();
            assertThat(search.timer().count()).isZero();
        }
    }

    @Test
    void anOrganizationGetsBothSeriesWithItsFirstRequest() throws Exception {
        var registry = new SimpleMeterRegistry();
        var filter = new ApiRequestMetricsFilter(registry, true);
        var organization = java.util.UUID.randomUUID();
        var request = new org.springframework.mock.web.MockHttpServletRequest("GET", "/api/v1/me");
        request.setAttribute(
                pt.ua.workwheels.iam.ReportingAccess.CALLER_ORGANIZATION, organization);

        filter.doFilter(
                request,
                new org.springframework.mock.web.MockHttpServletResponse(),
                new org.springframework.mock.web.MockFilterChain());

        assertThat(
                        registry.find("workwheels.api.requests")
                                .tag("server_error", "true")
                                .tag("organization", organization.toString())
                                .timer())
                .isNotNull();
    }

    @Test
    void aReturned500AndAnEscapingExceptionAreServerErrors() throws Exception {
        var registry = new SimpleMeterRegistry();
        var filter = new ApiRequestMetricsFilter(registry, false);
        var request = new org.springframework.mock.web.MockHttpServletRequest("GET", "/api/v1/me");
        jakarta.servlet.FilterChain returns500 =
                (req, res) -> ((jakarta.servlet.http.HttpServletResponse) res).setStatus(500);
        jakarta.servlet.FilterChain fails =
                (req, res) -> {
                    throw new jakarta.servlet.ServletException("boom");
                };

        filter.doFilter(
                request, new org.springframework.mock.web.MockHttpServletResponse(), returns500);
        org.assertj.core.api.Assertions.assertThatThrownBy(() ->
                        filter.doFilter(
                                new org.springframework.mock.web.MockHttpServletRequest(
                                        "GET", "/api/v1/me"),
                                new org.springframework.mock.web.MockHttpServletResponse(),
                                fails))
                .isInstanceOf(jakarta.servlet.ServletException.class);

        var requests = registry.find("workwheels.api.requests");
        assertThat(requests.tag("server_error", "true").timer().count()).isEqualTo(2);
        assertThat(
                        registry.find("workwheels.api.requests")
                                .tag("server_error", "false")
                                .timer()
                                .count())
                .isZero();
    }
}
