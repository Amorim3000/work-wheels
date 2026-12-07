package pt.ua.workwheels.reporting;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.jayway.jsonpath.JsonPath;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import pt.ua.workwheels.support.FleetTestConfiguration;
import pt.ua.workwheels.support.FleetTestConfiguration.VehicleFixtures;
import pt.ua.workwheels.support.PostgresTestConfiguration;
import pt.ua.workwheels.support.TestJwtConfiguration;
import pt.ua.workwheels.support.TestTokens;

/**
 * W26-D4 flipped by configuration only (what WW-91 is expected to do): with {@code
 * available-requires-active=true}, an inactive available vehicle no longer serves its client.
 */
@SpringBootTest(
        properties = {
            "work-wheels.reporting.available-requires-active=true",
            "work-wheels.reporting.shortage-threshold=0"
        })
@AutoConfigureMockMvc
@Import({PostgresTestConfiguration.class, TestJwtConfiguration.class, FleetTestConfiguration.class})
class DashboardActiveRuleIT {
    @Autowired private MockMvc mvc;
    @Autowired private VehicleFixtures vehicles;

    private final String fleet = TestTokens.fleetManager();

    private String created(String path, String body) throws Exception {
        MockHttpServletResponse response =
                mvc.perform(
                                post(path)
                                        .header("Authorization", "Bearer " + fleet)
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(body))
                        .andReturn()
                        .getResponse();
        assertThat(response.getStatus()).as(response.getContentAsString()).isEqualTo(201);
        return response.getContentAsString();
    }

    private String vehicle(String client, boolean active) throws Exception {
        String identifier = DashboardApiIT.unique("IT-ACT");
        created(
                "/api/v1/vehicles",
                "{\"identifier\":\""
                        + identifier
                        + "\",\"type\":\"ELECTRIC_BIKE\",\"attributes\":{\"model\":\"M\"}}");
        vehicles.allocate(identifier, UUID.fromString(client));
        vehicles.setActive(identifier, active);
        return identifier;
    }

    @Test
    void w26D4AnInactiveAvailableVehicleDoesNotServeItsClientWhenActivationIsRequired()
            throws Exception {
        String inactiveOnly =
                JsonPath.read(
                        created(
                                "/api/v1/organizations",
                                "{\"name\":\"" + DashboardApiIT.unique("IT Active") + "\"}"),
                        "$.id");
        String withActive =
                JsonPath.read(
                        created(
                                "/api/v1/organizations",
                                "{\"name\":\"" + DashboardApiIT.unique("IT Active") + "\"}"),
                        "$.id");
        vehicle(inactiveOnly, false);
        vehicle(withActive, true);

        String json =
                mvc.perform(get(DashboardApiIT.FLEET).header("Authorization", "Bearer " + fleet))
                        .andReturn()
                        .getResponse()
                        .getContentAsString();

        assertThat(DashboardApiIT.clientRow(json, inactiveOnly))
                .containsEntry("available", 0)
                .containsEntry("shortage", true);
        assertThat(DashboardApiIT.clientRow(json, withActive))
                .containsEntry("available", 1)
                .containsEntry("shortage", false);
        // The lifecycle counts do not depend on the policy: the inactive vehicle is still
        // AVAILABLE.
        assertThat(DashboardApiIT.byState(json).get("AVAILABLE")).isGreaterThanOrEqualTo(2);
    }
}
