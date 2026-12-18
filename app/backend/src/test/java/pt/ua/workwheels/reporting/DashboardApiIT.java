package pt.ua.workwheels.reporting;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.head;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import com.jayway.jsonpath.JsonPath;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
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
import pt.ua.workwheels.maintenance.adapter.persistence.TicketEntity;
import pt.ua.workwheels.maintenance.adapter.persistence.TicketJpaRepository;
import pt.ua.workwheels.organization.api.TenantContext;
import pt.ua.workwheels.support.FleetTestConfiguration;
import pt.ua.workwheels.support.FleetTestConfiguration.VehicleFixtures;
import pt.ua.workwheels.support.PostgresTestConfiguration;
import pt.ua.workwheels.support.TestJwtConfiguration;
import pt.ua.workwheels.support.TestTokens;

/**
 * WW-26 through the real security chain and real PostgreSQL. The database is shared by the whole
 * test JVM, so exact counts are taken inside a client organization created by each test; fleet-wide
 * numbers are compared before and after a change made by the test. Vehicle states and allocation
 * are written through the repository (WW-91 and US01 do not exist yet), never by mocking a service.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({PostgresTestConfiguration.class, TestJwtConfiguration.class, FleetTestConfiguration.class})
class DashboardApiIT {
    static final String FLEET = "/api/v1/dashboard/fleet";
    static final String TICKETS = "/api/v1/dashboard/tickets";
    static final List<String> STATES =
            List.of("AVAILABLE", "RESERVED", "IN_USE", "MAINTENANCE", "RETIRED");
    private static final String OPERATOR_ORGANIZATION = "bf1e5b18-4b4e-42df-874e-899838608531";

    @Autowired private MockMvc mvc;
    @Autowired private VehicleFixtures vehicles;
    @Autowired private TicketJpaRepository storedTickets;

    private final String fleet = TestTokens.fleetManager();

    static String unique(String prefix) {
        return prefix + "-" + UUID.randomUUID().toString().substring(0, 8);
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

    /** A new client organization through the real API. */
    private String client() throws Exception {
        MockHttpServletResponse response =
                send(
                        post("/api/v1/organizations"),
                        fleet,
                        "{\"name\":\"" + unique("IT Client") + "\"}");
        assertThat(response.getStatus()).as(response.getContentAsString()).isEqualTo(201);
        return JsonPath.read(response.getContentAsString(), "$.id");
    }

    /**
     * Registers a vehicle through the API, then puts it in a state, active flag and organization.
     */
    private String vehicle(String type, String state, boolean active, String organizationId)
            throws Exception {
        String identifier = unique("IT-DSH");
        MockHttpServletResponse response =
                send(
                        post("/api/v1/vehicles"),
                        fleet,
                        "{\"identifier\":\""
                                + identifier
                                + "\",\"type\":\""
                                + type
                                + "\",\"attributes\":{\"model\":\"M\"}}");
        assertThat(response.getStatus()).as(response.getContentAsString()).isEqualTo(201);
        if (!"AVAILABLE".equals(state)) {
            vehicles.setState(identifier, state);
        }
        if (active) {
            vehicles.setActive(identifier, true);
        }
        if (organizationId != null) {
            vehicles.allocate(identifier, UUID.fromString(organizationId));
        }
        return identifier;
    }

    private String dashboard(String query) throws Exception {
        MockHttpServletResponse response = send(get(FLEET + query), fleet, null);
        assertThat(response.getStatus()).as(response.getContentAsString()).isEqualTo(200);
        return response.getContentAsString();
    }

    static Map<String, Integer> byState(String json) {
        Map<String, Integer> counts = new java.util.LinkedHashMap<>();
        List<Map<String, Object>> rows = JsonPath.read(json, "$.byState");
        rows.forEach(r -> counts.put((String) r.get("state"), (Integer) r.get("count")));
        return counts;
    }

    static Map<String, Object> clientRow(String json, String clientId) {
        List<Map<String, Object>> rows =
                JsonPath.read(json, "$.clients[?(@.id == '" + clientId + "')]");
        assertThat(rows).as("row of client %s", clientId).hasSize(1);
        return rows.get(0);
    }

    private static int number(String json, String path) {
        return ((Number) JsonPath.read(json, path)).intValue();
    }

    /** One vehicle in every lifecycle state; two of them active. */
    private String clientWithEveryState() throws Exception {
        String client = client();
        vehicle("ELECTRIC_BIKE", "AVAILABLE", true, client);
        vehicle("ELECTRIC_BIKE", "RESERVED", false, client);
        vehicle("CARGO_BIKE", "IN_USE", true, client);
        vehicle("ELECTRIC_BIKE", "MAINTENANCE", false, client);
        vehicle("CARGO_BIKE", "RETIRED", false, client);
        return client;
    }

    // --- AC1: each vehicle once, in one lifecycle state; active flag apart ---

    @Test
    void ac1EveryLifecycleStateIsCountedOnceAndTheActiveFlagApart() throws Exception {
        String client = clientWithEveryState();

        String json = dashboard("?clientId=" + client);

        assertThat(byState(json))
                .containsExactly(
                        Map.entry("AVAILABLE", 1),
                        Map.entry("RESERVED", 1),
                        Map.entry("IN_USE", 1),
                        Map.entry("MAINTENANCE", 1),
                        Map.entry("RETIRED", 1));
        assertThat(number(json, "$.total")).isEqualTo(5);
        assertThat(number(json, "$.shortageThreshold")).as("W26-D3 default").isZero();
        assertThat(number(json, "$.active")).isEqualTo(2);
        assertThat(number(json, "$.inactive")).isEqualTo(3);
        List<Map<String, Object>> types = JsonPath.read(json, "$.byType");
        assertThat(types)
                .containsExactly(
                        Map.of("type", "ELECTRIC_BIKE", "count", 3),
                        Map.of("type", "CARGO_BIKE", "count", 2));
    }

    @Test
    void ac1FleetWideTheStatesAlwaysAddUpToTheTotalAndActivePlusInactiveToo() throws Exception {
        clientWithEveryState();
        vehicle("CARGO_BIKE", "MAINTENANCE", true, null);

        String json = dashboard("");

        int total = number(json, "$.total");
        assertThat(byState(json).keySet()).containsExactlyElementsOf(STATES);
        assertThat(byState(json).values().stream().mapToInt(Integer::intValue).sum())
                .isEqualTo(total);
        assertThat(number(json, "$.active") + number(json, "$.inactive")).isEqualTo(total);
    }

    @Test
    void ac1AStateChangeMovesTheVehicleBetweenStatesWithoutChangingTheTotal() throws Exception {
        String client = client();
        String identifier = vehicle("ELECTRIC_BIKE", "AVAILABLE", false, client);
        vehicle("ELECTRIC_BIKE", "AVAILABLE", false, client);

        vehicles.setState(identifier, "MAINTENANCE");
        String json = dashboard("?clientId=" + client);

        assertThat(number(json, "$.total")).isEqualTo(2);
        assertThat(byState(json)).containsEntry("AVAILABLE", 1).containsEntry("MAINTENANCE", 1);
    }

    // --- AC2: filters and unallocated vehicles ---

    @Test
    void ac2AClientFilterCountsOnlyThatClientAndExcludesUnallocatedAndOtherClients()
            throws Exception {
        String hospital = client();
        String university = client();
        vehicle("ELECTRIC_BIKE", "AVAILABLE", false, hospital);
        vehicle("CARGO_BIKE", "MAINTENANCE", false, hospital);
        vehicle("ELECTRIC_BIKE", "AVAILABLE", false, university);
        vehicle("ELECTRIC_BIKE", "AVAILABLE", false, null);

        String json = dashboard("?clientId=" + hospital);

        assertThat(number(json, "$.total")).isEqualTo(2);
        assertThat((Object) JsonPath.read(json, "$.unallocated")).as("excluded, not 0").isNull();
        assertThat((Object) JsonPath.read(json, "$.otherOrganizations")).isNull();
        assertThat((List<String>) JsonPath.read(json, "$.clients[*].id")).containsExactly(hospital);
        assertThat((String) JsonPath.read(json, "$.filter.clientId")).isEqualTo(hospital);
        // The filter options still list every client.
        assertThat((List<String>) JsonPath.read(json, "$.clientOptions[*].id"))
                .contains(hospital, university);
    }

    @Test
    void ac2ATypeFilterCountsOnlyMatchingVehicles() throws Exception {
        String client = client();
        vehicle("ELECTRIC_BIKE", "AVAILABLE", false, client);
        vehicle("ELECTRIC_BIKE", "IN_USE", false, client);
        vehicle("CARGO_BIKE", "AVAILABLE", false, client);

        String cargo = dashboard("?clientId=" + client + "&type=CARGO_BIKE");
        String ebikes = dashboard("?clientId=" + client + "&type=ELECTRIC_BIKE");

        assertThat(number(cargo, "$.total")).isEqualTo(1);
        assertThat(byState(cargo)).containsEntry("AVAILABLE", 1).containsEntry("IN_USE", 0);
        assertThat(number(ebikes, "$.total")).isEqualTo(2);
        assertThat(byState(ebikes)).containsEntry("AVAILABLE", 1).containsEntry("IN_USE", 1);
        assertThat((String) JsonPath.read(cargo, "$.filter.type")).isEqualTo("CARGO_BIKE");
    }

    @Test
    void ac2WithoutAClientFilterUnallocatedVehiclesAreCountedInTheirOwnRow() throws Exception {
        String before = dashboard("");
        vehicle("ELECTRIC_BIKE", "AVAILABLE", false, null);
        vehicle("CARGO_BIKE", "RETIRED", false, null);
        vehicle("CARGO_BIKE", "AVAILABLE", false, client());

        String after = dashboard("");

        assertThat(number(after, "$.unallocated") - number(before, "$.unallocated")).isEqualTo(2);
        assertThat(number(after, "$.total") - number(before, "$.total")).isEqualTo(3);
        List<Integer> clientTotals = JsonPath.read(after, "$.clients[*].total");
        assertThat(
                        clientTotals.stream().mapToInt(Integer::intValue).sum()
                                + number(after, "$.unallocated")
                                + number(after, "$.otherOrganizations"))
                .isEqualTo(number(after, "$.total"));
    }

    // --- AC3: shortage ---

    @Test
    void ac3AClientWithoutAnAvailableVehicleIsAShortageAndOneWithOneIsNot() throws Exception {
        String short_ = client();
        vehicle("ELECTRIC_BIKE", "MAINTENANCE", false, short_);
        vehicle("ELECTRIC_BIKE", "RETIRED", false, short_);
        vehicle("ELECTRIC_BIKE", "IN_USE", false, short_);
        String served = client();
        vehicle("ELECTRIC_BIKE", "AVAILABLE", false, served);
        String empty = client();
        // An unallocated available vehicle does not serve any client.
        vehicle("ELECTRIC_BIKE", "AVAILABLE", true, null);

        String json = dashboard("");

        assertThat(clientRow(json, short_))
                .containsEntry("available", 0)
                .containsEntry("total", 3)
                .containsEntry("shortage", true);
        assertThat(clientRow(json, served))
                .containsEntry("available", 1)
                .containsEntry("shortage", false);
        assertThat(clientRow(json, empty))
                .containsEntry("total", 0)
                .containsEntry("shortage", true);
        List<Boolean> flags = JsonPath.read(json, "$.clients[*].shortage");
        assertThat(number(json, "$.shortages"))
                .isEqualTo((int) flags.stream().filter(Boolean::booleanValue).count());
    }

    @Test
    void ac3TheShortageIsAlsoShownWhenTheClientIsSelected() throws Exception {
        String client = client();
        vehicle("CARGO_BIKE", "MAINTENANCE", false, client);

        String json = dashboard("?clientId=" + client);

        assertThat(clientRow(json, client)).containsEntry("shortage", true);
        assertThat(number(json, "$.shortages")).isEqualTo(1);
    }

    @Test
    void w26D4ByDefaultAnInactiveAvailableVehicleStillServesItsClient() throws Exception {
        String client = client();
        vehicle("ELECTRIC_BIKE", "AVAILABLE", false, client);

        assertThat(clientRow(dashboard("?clientId=" + client), client))
                .containsEntry("shortage", false);
    }

    // --- AC4: ticket panel ---

    private String openTicket(String identifier, String priority, String category)
            throws Exception {
        String vehicleId = vehicles.stored(identifier).getId().toString();
        MockHttpServletResponse response =
                send(
                        post("/api/v1/tickets"),
                        fleet,
                        "{\"vehicleId\":\""
                                + vehicleId
                                + "\",\"kind\":\"REPAIR\",\"priority\":\""
                                + priority
                                + "\",\"blocking\":false,\"faultCategory\":\""
                                + category
                                + "\",\"description\":\"Dashboard IT\"}");
        assertThat(response.getStatus()).as(response.getContentAsString()).isEqualTo(201);
        return JsonPath.read(response.getContentAsString(), "$.id");
    }

    private String tickets() throws Exception {
        MockHttpServletResponse response = send(get(TICKETS), fleet, null);
        assertThat(response.getStatus()).as(response.getContentAsString()).isEqualTo(200);
        return response.getContentAsString();
    }

    /** Moves the ticket's window so that only {@code left} remains of its 4 h P1 SLA. */
    private void ageP1(String ticketId, Duration left) {
        TenantContext.system(() -> {
            TicketEntity entity = storedTickets.findById(UUID.fromString(ticketId)).orElseThrow();
            Instant deadline = Instant.now().plus(left);
            entity.setDeadline(deadline);
            entity.setCreatedAt(deadline.minus(Duration.ofHours(4)));
            return storedTickets.saveAndFlush(entity);
        });
    }

    @Test
    void ac4TheTicketPanelCountsOpenUnassignedAndNearDeadlineTickets() throws Exception {
        String before = tickets();
        String a = vehicle("ELECTRIC_BIKE", "AVAILABLE", false, null);
        String b = vehicle("ELECTRIC_BIKE", "AVAILABLE", false, null);
        String c = vehicle("ELECTRIC_BIKE", "AVAILABLE", false, null);
        String fresh = openTicket(a, "P1", "COSMETIC_BODY");
        String near = openTicket(b, "P1", "COSMETIC_BODY");
        String assigned = openTicket(c, "P1", "COSMETIC_BODY");
        ageP1(near, Duration.ofMinutes(30)); // 12.5% of the window left: near (W26-D1)
        ageP1(assigned, Duration.ofMinutes(30));
        MockHttpServletResponse assignment =
                send(
                        put("/api/v1/tickets/" + assigned + "/assignee"),
                        fleet,
                        "{\"technician\":\"carlos.mendes\",\"version\":1}");
        assertThat(assignment.getStatus()).as(assignment.getContentAsString()).isEqualTo(200);

        String after = tickets();

        assertThat(number(after, "$.open") - number(before, "$.open")).isEqualTo(3);
        assertThat(number(after, "$.unassigned") - number(before, "$.unassigned")).isEqualTo(2);
        // Both tickets close to their deadline, the assigned one included (W26-D1, PO 2026-12-10).
        assertThat(number(after, "$.nearDeadline") - number(before, "$.nearDeadline")).isEqualTo(2);
        assertThat(fresh).isNotBlank();
    }

    @Test
    void w26D1ThePanelCountsAtLeastTheHighlightedRowsOfTheTicketList() throws Exception {
        String a = vehicle("ELECTRIC_BIKE", "AVAILABLE", false, null);
        ageP1(openTicket(a, "P1", "COSMETIC_BODY"), Duration.ofMinutes(-5)); // overdue

        String panel = tickets();
        MockHttpServletResponse list = send(get("/api/v1/tickets"), fleet, null);
        List<Boolean> flags = JsonPath.read(list.getContentAsString(), "$[*].nearDeadline");

        assertThat(number(panel, "$.open")).isEqualTo(flags.size());
        // Every highlighted (unassigned) row is counted; assigned tickets at risk add to it.
        assertThat(number(panel, "$.nearDeadline"))
                .isGreaterThanOrEqualTo((int) flags.stream().filter(Boolean.TRUE::equals).count());
    }

    // --- access (W26-D7) ---

    @ParameterizedTest
    @ValueSource(strings = {FLEET, TICKETS})
    void onlyTheFleetManagerReadsTheDashboard(String path) throws Exception {
        for (String token :
                List.of(
                        TestTokens.employee(),
                        TestTokens.technician(),
                        TestTokens.clientManager(),
                        TestTokens.admin())) {
            MockHttpServletResponse get = send(get(path), token, null);
            assertThat(get.getStatus()).isEqualTo(403);
            assertThat(JsonPath.<String>read(get.getContentAsString(), "$.code"))
                    .isEqualTo("ACCESS_DENIED");
            assertThat(send(head(path), token, null).getStatus()).isEqualTo(403);
        }
        assertThat(send(get(path), null, null).getStatus()).isEqualTo(401);
        assertThat(send(get(path), fleet, null).getStatus()).isEqualTo(200);
        assertThat(send(head(path), fleet, null).getStatus()).isEqualTo(200);
    }

    @ParameterizedTest
    @ValueSource(strings = {FLEET, TICKETS})
    void theDashboardHasNoWritePath(String path) throws Exception {
        assertThat(send(post(path), fleet, "{}").getStatus()).isEqualTo(403);
        assertThat(send(put(path), fleet, "{}").getStatus()).isEqualTo(403);
    }

    // --- filter errors (W26-D11) ---

    @Test
    void w26D11AnUnknownTypeIsRefusedWithTheField() throws Exception {
        MockHttpServletResponse response = send(get(FLEET + "?type=SCOOTER"), fleet, null);

        assertThat(response.getStatus()).isEqualTo(422);
        assertThat(response.getContentType()).startsWith("application/problem+json");
        assertThat(JsonPath.<String>read(response.getContentAsString(), "$.code"))
                .isEqualTo("VALIDATION_FAILED");
        assertThat(JsonPath.<List<String>>read(response.getContentAsString(), "$.fields[*].field"))
                .containsExactly("type");
    }

    @Test
    void w26D11AMalformedClientIdIsRefusedWithTheField() throws Exception {
        MockHttpServletResponse response = send(get(FLEET + "?clientId=not-a-uuid"), fleet, null);

        assertThat(response.getStatus()).isEqualTo(422);
        assertThat(JsonPath.<List<String>>read(response.getContentAsString(), "$.fields[*].field"))
                .containsExactly("clientId");
    }

    @ParameterizedTest
    @ValueSource(strings = {"0d4e5b0c-0000-4000-8000-000000000000", OPERATOR_ORGANIZATION})
    void w26D11AnOrganizationThatIsNotAClientIsNotFound(String id) throws Exception {
        MockHttpServletResponse response = send(get(FLEET + "?clientId=" + id), fleet, null);

        assertThat(response.getStatus()).isEqualTo(404);
        assertThat(JsonPath.<String>read(response.getContentAsString(), "$.code"))
                .isEqualTo("CLIENT_NOT_FOUND");
    }
}
