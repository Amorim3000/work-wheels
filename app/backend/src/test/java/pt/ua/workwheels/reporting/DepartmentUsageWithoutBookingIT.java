package pt.ua.workwheels.reporting;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import com.jayway.jsonpath.JsonPath;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import pt.ua.workwheels.organization.api.Membership;
import pt.ua.workwheels.organization.api.Role;
import pt.ua.workwheels.support.FleetTestConfiguration;
import pt.ua.workwheels.support.PostgresTestConfiguration;
import pt.ua.workwheels.support.TestJwtConfiguration;
import pt.ua.workwheels.support.TestTokens;

/** The application as it is wired today: no booking source, so no section may show a number. */
@SpringBootTest(properties = "work-wheels.reporting.booking-completed-trip-source.enabled=false")
@AutoConfigureMockMvc
@Import({PostgresTestConfiguration.class, TestJwtConfiguration.class, FleetTestConfiguration.class})
class DepartmentUsageWithoutBookingIT {
    @Autowired private MockMvc mvc;

    @Test
    void bothSectionsAreUnavailableAndNeverZero() throws Exception {
        String subject = "usage-nobooking";
        FleetTestConfiguration.SCENARIO_MEMBERSHIPS.put(
                subject,
                List.of(
                        new Membership(
                                subject,
                                Role.CLIENT_MANAGER,
                                UUID.randomUUID(),
                                UUID.randomUUID(),
                                "Usage",
                                "Synthetic")));
        try {
            MockHttpServletResponse response =
                    mvc.perform(
                                    get("/api/v1/department-usage")
                                            .header(
                                                    "Authorization",
                                                    "Bearer "
                                                            + TestTokens.token(
                                                                    subject,
                                                                    "work-wheels-client-manager")))
                            .andReturn()
                            .getResponse();

            assertThat(response.getStatus()).isEqualTo(200);
            for (String section : new String[] {"$.current", "$.historical"}) {
                Map<String, Object> body = JsonPath.read(response.getContentAsString(), section);
                assertThat(body).containsExactly(Map.entry("available", false));
            }
        } finally {
            FleetTestConfiguration.SCENARIO_MEMBERSHIPS.remove(subject);
        }
    }
}
