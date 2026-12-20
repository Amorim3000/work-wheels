package pt.ua.workwheels.reporting;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import com.jayway.jsonpath.JsonPath;
import java.time.Duration;
import java.time.LocalDate;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.TestPropertySource;
import pt.ua.workwheels.booking.support.TripITSupport;
import pt.ua.workwheels.organization.api.Role;
import pt.ua.workwheels.support.TestTokens;

/**
 * WW-90, PO Q-02 (19 Dec 2026): the KPIs read the vehicle lifecycle history, and this test checks
 * that it agrees with the trip records. Real trips are started and ended through the API (WW-87,
 * WW-88), which write {@code IN_USE} through fleet; the KPI trip starts and time in use must equal
 * what the trip table says.
 */
@TestPropertySource(
        properties =
                "work-wheels.reporting.business-kpis.trips-recorded-since=2025-01-01T00:00:00Z")
class BusinessKpiTripConsistencyIT extends TripITSupport {

    @Test
    void tripStartsAndTimeInUseMatchTheTripRecords() throws Exception {
        LocalDate today =
                LocalDate.ofInstant(CLOCK.instant(), java.time.ZoneId.of("Europe/Lisbon"));
        int[] minutes = {20, 35, 50};
        for (int length : minutes) {
            UUID bike = vehicleAtHub(80);
            Answer started = start(booking(employee, bike), employee);
            assertThat(started.status()).as(started.body()).isEqualTo(201);
            CLOCK.advance(Duration.ofMinutes(length));
            Answer ended = end(started.read("$.id"), otherHub, employee);
            assertThat(ended.status()).as(ended.body()).isEqualTo(200);
            CLOCK.advance(Duration.ofMinutes(1));
        }

        String manager =
                organizations.member(org.id(), org.defaultDepartment(), Role.CLIENT_MANAGER);
        MockHttpServletResponse kpis =
                mvc.perform(
                                get("/api/v1/business-kpis")
                                        .param("from", today.minusDays(1).toString())
                                        .param("to", today.plusDays(2).toString())
                                        .header(
                                                HttpHeaders.AUTHORIZATION,
                                                "Bearer "
                                                        + TestTokens.token(
                                                                manager,
                                                                "work-wheels-client-manager")))
                        .andReturn()
                        .getResponse();
        assertThat(kpis.getStatus()).as(kpis.getContentAsString()).isEqualTo(200);
        String body = kpis.getContentAsString();

        long tripCount =
                Long.parseLong(
                        one(
                                "SELECT count(*) FROM trip WHERE organization_id = ? AND status = 'COMPLETED'",
                                org.id()));
        double tripHours =
                Double.parseDouble(
                        one(
                                "SELECT COALESCE(SUM(EXTRACT(EPOCH FROM actual_end - actual_start)), 0) / 3600 FROM trip"
                                        + " WHERE organization_id = ? AND status = 'COMPLETED'",
                                org.id()));

        assertThat(tripCount).isEqualTo(3);
        assertThat(((Number) JsonPath.read(body, "$.usesPerVehicleDay.numerator")).longValue())
                .isEqualTo(tripCount);
        assertThat(((Number) JsonPath.read(body, "$.utilization.numerator")).doubleValue())
                .isCloseTo(tripHours, within(0.01))
                .isCloseTo((20 + 35 + 50) / 60.0, within(0.01));
    }
}
