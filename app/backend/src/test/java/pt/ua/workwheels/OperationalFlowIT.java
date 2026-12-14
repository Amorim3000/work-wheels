package pt.ua.workwheels;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import com.jayway.jsonpath.JsonPath;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.support.TransactionTemplate;
import pt.ua.workwheels.organization.api.Role;
import pt.ua.workwheels.support.FleetTestConfiguration;
import pt.ua.workwheels.support.OrganizationFixtures;
import pt.ua.workwheels.support.PostgresTestConfiguration;
import pt.ua.workwheels.support.TestJwtConfiguration;
import pt.ua.workwheels.support.TestTokens;

/**
 * One operational day across the I4 stories, only through the public API (the client manager's
 * membership aside, which comes from Authentik): the story tests set up most of their state with
 * SQL, this one proves that each story's writes are what the next one reads. Booking does not exist
 * in this composition.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({PostgresTestConfiguration.class, TestJwtConfiguration.class, FleetTestConfiguration.class})
class OperationalFlowIT {
    private static final String TECHNICIAN_TICKETS = "/api/v1/technician/tickets/";

    @Autowired private MockMvc mvc;
    @Autowired private JdbcClient jdbc;
    @Autowired private TransactionTemplate tx;

    private final String operator = TestTokens.fleetManager();
    private final String technician = TestTokens.technician();

    @Test
    void anOrganizationIsSetUpAndAVehicleIsRelocatedBetweenItsHubs() {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        String org =
                created(
                        post("/api/v1/organizations"),
                        operator,
                        "{\"name\":\"Flow " + suffix + "\"}");
        String north = hub(org, "North", 5);
        String south = hub(org, "South", 1);

        // The pool may hold other tests' vehicles: allocate, then work with whichever were given.
        for (int i = 0; i < 2; i++) {
            String id =
                    created(
                            post("/api/v1/vehicles"),
                            operator,
                            "{\"identifier\":\"FLOW-"
                                    + suffix
                                    + "-"
                                    + i
                                    + "\",\"type\":\"ELECTRIC_BIKE\",\"attributes\":{\"model\":\"Flow\"}}");
            ok(post("/api/v1/vehicles/" + id + "/activate"), operator, "{\"version\":0}");
        }
        String allocation =
                ok(
                        post("/api/v1/organizations/" + org + "/vehicle-allocations"),
                        operator,
                        "{\"vehicleCount\":2,\"expectedAllocatedCount\":0}");
        List<String> vehicles = JsonPath.read(allocation, "$.allocatedVehicleIds");
        String moved = vehicles.get(0);
        String parkedAtSouth = vehicles.get(1);
        ok(
                put("/api/v1/vehicles/" + moved + "/current-hub"),
                operator,
                "{\"hubId\":\"" + north + "\"}");
        ok(
                put("/api/v1/vehicles/" + parkedAtSouth + "/current-hub"),
                operator,
                "{\"hubId\":\"" + south + "\"}");

        // WW-22 and WW-23: the client's quota is bounded by the fleet the operator just gave it.
        String clientManager = clientManagerOf(UUID.fromString(org), suffix);
        String department =
                created(post("/api/v1/departments"), clientManager, "{\"name\":\"Radiology\"}");
        String quotaPath = "/api/v1/departments/" + department + "/quota";
        assertThat(send(put(quotaPath), clientManager, "{\"quota\":3}").status()).isEqualTo(409);
        ok(put(quotaPath), clientManager, "{\"quota\":2}");
        String quota = ok(get(quotaPath), clientManager, null);
        assertThat(JsonPath.<Integer>read(quota, "$.effectiveQuota")).isEqualTo(2);

        // WW-33: the destination is full, so the move starts but cannot be completed yet.
        String relocation =
                created(
                        post("/api/v1/relocations"),
                        operator,
                        "{\"vehicleId\":\""
                                + moved
                                + "\",\"originHubId\":\""
                                + north
                                + "\",\"destinationHubId\":\""
                                + south
                                + "\",\"priority\":\"P2\",\"description\":\"Balance the hubs\"}",
                        "$.ticketId");
        ok(
                put("/api/v1/tickets/" + relocation + "/assignee"),
                operator,
                "{\"technician\":\"carlos.mendes\",\"version\":0}");
        ok(
                put(TECHNICIAN_TICKETS + relocation + "/status"),
                technician,
                "{\"status\":\"IN_PROGRESS\",\"version\":1}");
        assertThat(vehicle(moved)).isEqualTo("AVAILABLE/-/" + south);

        Answer refused =
                send(
                        put(TECHNICIAN_TICKETS + relocation + "/status"),
                        technician,
                        "{\"status\":\"RESOLVED\",\"version\":2}");
        assertThat(refused.status()).isEqualTo(409);
        assertThat(JsonPath.<String>read(refused.body(), "$.code")).isEqualTo("HUB_FULL");
        assertThat(vehicle(moved)).isEqualTo("AVAILABLE/-/" + south);

        String southNow = ok(get("/api/v1/hubs/" + south), operator, null);
        ok(
                put("/api/v1/hubs/" + south + "/capacity"),
                operator,
                "{\"physicalCapacity\":2,\"version\":"
                        + JsonPath.<Integer>read(southNow, "$.version")
                        + "}");
        ok(
                put(TECHNICIAN_TICKETS + relocation + "/status"),
                technician,
                "{\"status\":\"RESOLVED\",\"version\":2}");

        assertThat(vehicle(moved)).isEqualTo("AVAILABLE/" + south + "/-");
        assertThat(
                        JsonPath.<Integer>read(
                                ok(get("/api/v1/hubs/" + south), operator, null), "$.currentCount"))
                .isEqualTo(2);
        List<String> history =
                JsonPath.read(
                        ok(get("/api/v1/tickets/" + relocation + "/history"), operator, null),
                        "$[*].type");
        assertThat(history).containsExactly("OPENED", "ASSIGNED", "IN_PROGRESS", "RESOLVED");
    }

    private String hub(String organization, String name, int capacity) {
        return created(
                post("/api/v1/hubs"),
                operator,
                "{\"organizationId\":\""
                        + organization
                        + "\",\"name\":\""
                        + name
                        + "\",\"location\":\"Aveiro\",\"latitude\":40.6,\"longitude\":-8.6,"
                        + "\"physicalCapacity\":"
                        + capacity
                        + "}");
    }

    private String clientManagerOf(UUID organization, String suffix) {
        OrganizationFixtures fixtures = new OrganizationFixtures(jdbc, tx);
        UUID general =
                fixtures.system(() ->
                        jdbc.sql(
                                        "SELECT id FROM department WHERE organization_id = ? AND is_default")
                                .param(organization)
                                .query(UUID.class)
                                .single());
        String subject = FleetTestConfiguration.DATABASE_SUBJECT_PREFIX + "flow-" + suffix;
        fixtures.member(subject, organization, general, Role.CLIENT_MANAGER);
        return TestTokens.token(subject, "work-wheels-client-manager");
    }

    /** "state/current hub/destination in transit" as stored. */
    private String vehicle(String id) {
        return new OrganizationFixtures(jdbc, tx)
                .system(() ->
                        jdbc.sql(
                                        "SELECT state || '/' || coalesce(current_hub_id::text, '-') || '/' ||"
                                                + " coalesce(relocating_to_hub_id::text, '-') FROM vehicle WHERE id = ?")
                                .param(UUID.fromString(id))
                                .query(String.class)
                                .single());
    }

    private record Answer(int status, String body) {}

    private Answer send(MockHttpServletRequestBuilder request, String token, String body) {
        try {
            request.header("Authorization", "Bearer " + token);
            if (body != null) {
                request.contentType(MediaType.APPLICATION_JSON).content(body);
            }
            MockHttpServletResponse response = mvc.perform(request).andReturn().getResponse();
            return new Answer(response.getStatus(), response.getContentAsString());
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private String ok(MockHttpServletRequestBuilder request, String token, String body) {
        Answer answer = send(request, token, body);
        assertThat(answer.status()).as(answer.body()).isEqualTo(200);
        return answer.body();
    }

    private String created(MockHttpServletRequestBuilder request, String token, String body) {
        return created(request, token, body, "$.id");
    }

    private String created(
            MockHttpServletRequestBuilder request, String token, String body, String idPath) {
        Answer answer = send(request, token, body);
        assertThat(answer.status()).as(answer.body()).isEqualTo(201);
        return JsonPath.read(answer.body(), idPath);
    }
}
