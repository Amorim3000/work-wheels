package pt.ua.workwheels.maintenance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.head;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import com.jayway.jsonpath.JsonPath;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import pt.ua.workwheels.organization.api.TenantContext;
import pt.ua.workwheels.support.FleetTestConfiguration;
import pt.ua.workwheels.support.PostgresTestConfiguration;
import pt.ua.workwheels.support.TestJwtConfiguration;
import pt.ua.workwheels.support.TestTokens;
import pt.ua.workwheels.telemetry.domain.LatestTelemetryStore;
import pt.ua.workwheels.telemetry.domain.VehicleObservation;

/**
 * WW-34 through the real security filter chain and PostgreSQL: a technician sees and opens only the
 * tickets assigned to them (BR17), in order (BR16), with the freshness of the battery (BR5).
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({PostgresTestConfiguration.class, TestJwtConfiguration.class, FleetTestConfiguration.class})
class TechnicianTicketApiIT {
    private static final String LIST = "/api/v1/technician/tickets";

    @Autowired private MockMvc mvc;
    @Autowired private LatestTelemetryStore telemetry;

    private final String fleet = TestTokens.fleetManager();
    private final String carlos = TestTokens.technician(); // carlos.mendes
    private final String bruno = TestTokens.token("bruno.sousa", "work-wheels-technician");

    private static String unique() {
        return "IT-" + UUID.randomUUID().toString().substring(0, 8);
    }

    private MockHttpServletResponse send(
            MockHttpServletRequestBuilder request, String token, String body) throws Exception {
        if (token != null) {
            request.header("Authorization", "Bearer " + token);
        }
        if (body != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(body);
        }
        return mvc.perform(request).andReturn().getResponse();
    }

    private record Vehicle(String id, String identifier) {}

    private Vehicle vehicle() throws Exception {
        String identifier = unique();
        MockHttpServletResponse response =
                send(
                        post("/api/v1/vehicles"),
                        fleet,
                        "{\"identifier\":\""
                                + identifier
                                + "\",\"type\":\"ELECTRIC_BIKE\",\"attributes\":{\"model\":\"M\"}}");
        assertThat(response.getStatus()).as(response.getContentAsString()).isEqualTo(201);
        return new Vehicle(JsonPath.read(response.getContentAsString(), "$.id"), identifier);
    }

    /** Opens a ticket as the fleet manager and assigns it ({@code technician} may be null). */
    private String ticket(Vehicle vehicle, String priority, String category, String technician)
            throws Exception {
        MockHttpServletResponse opened =
                send(
                        post("/api/v1/tickets"),
                        fleet,
                        "{\"vehicleId\":\""
                                + vehicle.id()
                                + "\",\"kind\":\"REPAIR\",\"priority\":\""
                                + priority
                                + "\",\"blocking\":true,\"faultCategory\":\""
                                + category
                                + "\",\"description\":\"Needs a look\"}");
        assertThat(opened.getStatus()).as(opened.getContentAsString()).isEqualTo(201);
        String id = JsonPath.read(opened.getContentAsString(), "$.id");
        if (technician != null) {
            MockHttpServletResponse assigned =
                    send(
                            put("/api/v1/tickets/" + id + "/assignee"),
                            fleet,
                            "{\"technician\":\"" + technician + "\",\"version\":0}");
            assertThat(assigned.getStatus()).as(assigned.getContentAsString()).isEqualTo(200);
        }
        return id;
    }

    private void reports(
            Vehicle vehicle, Instant observedAt, int battery, String hub, String... faults) {
        TenantContext.system(() ->
                telemetry.upsertIfNewer(
                        UUID.fromString(vehicle.id()),
                        new VehicleObservation(
                                vehicle.identifier(),
                                observedAt,
                                battery,
                                hub,
                                false,
                                List.of(faults)),
                        Instant.now()));
    }

    private List<String> ids(MockHttpServletResponse response) throws Exception {
        return JsonPath.read(response.getContentAsString(), "$[*].id");
    }

    // --- US1.1: only my tickets ---

    @Test
    void ac1ATechnicianListsOnlyTheTicketsAssignedToThem() throws Exception {
        String mine = ticket(vehicle(), "P2", "BRAKES", "carlos.mendes");
        String brunos = ticket(vehicle(), "P1", "MOTOR", "bruno.sousa");
        String unassigned = ticket(vehicle(), "P1", "BATTERY", null);

        MockHttpServletResponse response = send(get(LIST), carlos, null);

        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(ids(response)).contains(mine).doesNotContain(brunos, unassigned);
        assertThat(ids(send(get(LIST), bruno, null))).contains(brunos).doesNotContain(mine);
    }

    // --- US1.2: order ---

    @Test
    void ac2TheListIsOrderedByPriorityThenDeadline() throws Exception {
        String p3 = ticket(vehicle(), "P3", "COSMETIC_BODY", "bruno.sousa");
        String p2 = ticket(vehicle(), "P2", "MOTOR", "bruno.sousa");
        String p1a = ticket(vehicle(), "P1", "BRAKES", "bruno.sousa");
        String p1b = ticket(vehicle(), "P1", "BATTERY", "bruno.sousa");

        List<String> order = ids(send(get(LIST), bruno, null));

        assertThat(order.indexOf(p1a))
                .isLessThan(order.indexOf(p1b)); // same priority: earlier deadline
        assertThat(order.indexOf(p1b)).isLessThan(order.indexOf(p2));
        assertThat(order.indexOf(p2)).isLessThan(order.indexOf(p3));
        assertThat(ids(send(get(LIST), bruno, null))).isEqualTo(order);
    }

    // --- US1.3: hub ---

    @Test
    void ac3EachTicketCarriesTheHubOfItsVehicleOrNullWhenItNeverReported() throws Exception {
        Vehicle atHub = vehicle();
        reports(atHub, Instant.now().minusSeconds(3), 70, "HUB-IT-" + atHub.identifier());
        Vehicle silent = vehicle();
        String withHub = ticket(atHub, "P1", "BRAKES", "bruno.sousa");
        String withoutHub = ticket(silent, "P2", "MOTOR", "bruno.sousa");

        MockHttpServletResponse response = send(get(LIST), bruno, null);

        List<String> hubA =
                JsonPath.read(response.getContentAsString(), "$[?(@.id=='" + withHub + "')].hub");
        List<Object> hubB =
                JsonPath.read(
                        response.getContentAsString(), "$[?(@.id=='" + withoutHub + "')].hub");
        assertThat(hubA).containsExactly("HUB-IT-" + atHub.identifier());
        assertThat(
                        (List<Boolean>)
                                JsonPath.read(
                                        response.getContentAsString(),
                                        "$[?(@.id=='" + withHub + "')].locationStale"))
                .containsExactly(false);
        assertThat(hubB).hasSize(1);
        assertThat(hubB.get(0)).isNull();
    }

    // --- US2: detail ---

    @Test
    void ac4TheDetailShowsVehicleHubFaultsBatteryAndDeadline() throws Exception {
        Vehicle v = vehicle();
        reports(v, Instant.now().minusSeconds(4), 58, "HUB-DETAIL", "E10", "C01");
        String id = ticket(v, "P1", "BRAKES", "bruno.sousa");

        MockHttpServletResponse response = send(get(LIST + "/" + id), bruno, null);

        assertThat(response.getStatus()).isEqualTo(200);
        String body = response.getContentAsString();
        assertThat((String) JsonPath.read(body, "$.vehicleIdentifier")).isEqualTo(v.identifier());
        assertThat((String) JsonPath.read(body, "$.hub")).isEqualTo("HUB-DETAIL");
        assertThat((String) JsonPath.read(body, "$.faultCategory")).isEqualTo("BRAKES");
        assertThat((String) JsonPath.read(body, "$.priority")).isEqualTo("P1");
        assertThat((String) JsonPath.read(body, "$.deadline")).isNotBlank();
        assertThat(((Number) JsonPath.read(body, "$.timeLeftSeconds")).longValue()).isPositive();
        assertThat((List<String>) JsonPath.read(body, "$.faults[*].code"))
                .containsExactly("E10", "C01");
        assertThat((List<String>) JsonPath.read(body, "$.faults[*].category"))
                .containsExactly("BRAKES", "COSMETIC_BODY");
        assertThat(((Number) JsonPath.read(body, "$.battery.percent")).intValue()).isEqualTo(58);
        assertThat((Boolean) JsonPath.read(body, "$.battery.stale")).isFalse();
        assertThat((String) JsonPath.read(body, "$.battery.observedAt")).isNotBlank();
        assertThat(((Number) JsonPath.read(body, "$.battery.ageSeconds")).longValue())
                .isBetween(0L, 60L);
    }

    @Test
    void br5AnOldReadingIsFlaggedStaleWithItsAge() throws Exception {
        Vehicle v = vehicle();
        reports(v, Instant.now().minusSeconds(15 * 60), 33, "HUB-OLD");
        String id = ticket(v, "P2", "MOTOR", "bruno.sousa");

        String body = send(get(LIST + "/" + id), bruno, null).getContentAsString();

        assertThat((Boolean) JsonPath.read(body, "$.battery.stale")).isTrue();
        assertThat(((Number) JsonPath.read(body, "$.battery.ageSeconds")).longValue())
                .isGreaterThanOrEqualTo(15 * 60L);
    }

    @Test
    void br5TheHubOfAnOldReadingIsFlaggedStaleWithItsAgeInTheListAndTheDetail() throws Exception {
        Vehicle v = vehicle();
        reports(v, Instant.now().minusSeconds(3 * 24 * 3600), 33, "HUB-OLD");
        String id = ticket(v, "P2", "MOTOR", "bruno.sousa");

        String list = send(get(LIST), bruno, null).getContentAsString();
        String detail = send(get(LIST + "/" + id), bruno, null).getContentAsString();

        assertThat((List<Boolean>) JsonPath.read(list, "$[?(@.id=='" + id + "')].locationStale"))
                .containsExactly(true);
        assertThat((Boolean) JsonPath.read(detail, "$.locationStale")).isTrue();
        assertThat((String) JsonPath.read(detail, "$.hub")).isEqualTo("HUB-OLD");
        assertThat(((Number) JsonPath.read(detail, "$.locationAgeSeconds")).longValue())
                .isGreaterThanOrEqualTo(3 * 24 * 3600L);
    }

    @Test
    void aVehicleThatNeverReportedHasNullBatteryAndHub() throws Exception {
        String id = ticket(vehicle(), "P2", "MOTOR", "bruno.sousa");

        String body = send(get(LIST + "/" + id), bruno, null).getContentAsString();

        assertThat((Object) JsonPath.read(body, "$.battery")).isNull();
        assertThat((Object) JsonPath.read(body, "$.hub")).isNull();
        assertThat((List<Object>) JsonPath.read(body, "$.faults")).isEmpty();
    }

    // --- US3: access ---

    @Test
    void br17AnotherTechniciansTicketAnUnassignedOneAndAnUnknownIdAnswerTheSame404()
            throws Exception {
        String brunos = ticket(vehicle(), "P1", "BRAKES", "bruno.sousa");
        String unassigned = ticket(vehicle(), "P1", "MOTOR", null);

        MockHttpServletResponse other = send(get(LIST + "/" + brunos), carlos, null);
        MockHttpServletResponse open = send(get(LIST + "/" + unassigned), carlos, null);
        MockHttpServletResponse unknown = send(get(LIST + "/" + UUID.randomUUID()), carlos, null);
        MockHttpServletResponse malformed = send(get(LIST + "/not-a-uuid"), carlos, null);

        for (MockHttpServletResponse response : List.of(other, open, unknown, malformed)) {
            assertThat(response.getStatus()).isEqualTo(404);
            assertThat((String) JsonPath.read(response.getContentAsString(), "$.code"))
                    .isEqualTo("TICKET_NOT_FOUND");
        }
        assertThat((String) JsonPath.read(other.getContentAsString(), "$.detail"))
                .isEqualTo(JsonPath.<String>read(unknown.getContentAsString(), "$.detail"));
        assertThat(other.getContentAsString()).doesNotContain(brunos).doesNotContain("bruno.sousa");
    }

    @ParameterizedTest
    @ValueSource(strings = {"employee", "clientManager", "fleetManager", "admin"})
    void onlyATechnicianMayUseTheTechnicianRoutes(String persona) throws Exception {
        String token =
                switch (persona) {
                    case "employee" -> TestTokens.employee();
                    case "clientManager" -> TestTokens.clientManager();
                    case "fleetManager" -> fleet;
                    default -> TestTokens.admin();
                };
        String id = ticket(vehicle(), "P1", "BRAKES", "carlos.mendes");

        assertThat(send(get(LIST), token, null).getStatus()).isEqualTo(403);
        assertThat(send(get(LIST + "/" + id), token, null).getStatus()).isEqualTo(403);
        assertThat(send(head(LIST), token, null).getStatus()).isEqualTo(403);
    }

    @Test
    void withoutATokenTheTechnicianRoutesAreUnauthorizedAndOtherMethodsAreNotOffered()
            throws Exception {
        assertThat(send(get(LIST), null, null).getStatus()).isEqualTo(401);
        assertThat(send(get(LIST + "/" + UUID.randomUUID()), null, null).getStatus())
                .isEqualTo(401);
        assertThat(send(post(LIST), carlos, "{}").getStatus()).isIn(403, 405);
        assertThat(send(put(LIST + "/" + UUID.randomUUID()), carlos, "{}").getStatus())
                .isIn(403, 405);
    }

    @Test
    void theTechnicianIsTakenFromTheTokenNotFromARequestParameter() throws Exception {
        String brunos = ticket(vehicle(), "P1", "BRAKES", "bruno.sousa");

        MockHttpServletResponse response =
                send(get(LIST + "?technician=bruno.sousa&assignee=bruno.sousa"), carlos, null);

        assertThat(ids(response)).doesNotContain(brunos);
    }
}
