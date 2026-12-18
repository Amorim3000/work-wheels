package pt.ua.workwheels.maintenance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.jayway.jsonpath.JsonPath;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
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
 * WW-32 through the real security filter chain, tenant filter, row-level security and PostgreSQL.
 * The employee is marta.oliveira, an employee of Hospital da Ria; vehicles are registered through
 * the real API and allocated with the fleet fixture (allocation, WW-13, has no API yet).
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({PostgresTestConfiguration.class, TestJwtConfiguration.class, FleetTestConfiguration.class})
class FaultReportApiIT {
    private static final String REPORTS = "/api/v1/fault-reports";
    private static final UUID HOSPITAL_DA_RIA =
            UUID.fromString("c5a995de-49f9-4541-9e48-57186f68e851");

    @Autowired private MockMvc mvc;
    @Autowired private VehicleFixtures vehicles;
    @Autowired private TicketJpaRepository stored;

    private final String employee = TestTokens.employee();

    private static String unique() {
        return "FR-" + UUID.randomUUID().toString().substring(0, 8);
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

    /** A vehicle registered through the real API and allocated to {@code organization}. */
    private String vehicleOf(UUID organization) throws Exception {
        String identifier = unique();
        MockHttpServletResponse response =
                send(
                        post("/api/v1/vehicles"),
                        TestTokens.fleetManager(),
                        "{\"identifier\":\""
                                + identifier
                                + "\",\"type\":\"ELECTRIC_BIKE\",\"attributes\":{\"model\":\"M\"}}");
        assertThat(response.getStatus()).as(response.getContentAsString()).isEqualTo(201);
        if (organization != null) {
            vehicles.allocate(identifier, organization);
        }
        return identifier;
    }

    private static String reportJson(String identifier, String category, String note) {
        return "{\"vehicleIdentifier\":\""
                + identifier
                + "\",\"faultCategory\":\""
                + category
                + "\""
                + (note == null ? "" : ",\"note\":\"" + note + "\"")
                + "}";
    }

    private MockHttpServletResponse report(String token, String identifier, String category)
            throws Exception {
        return send(post(REPORTS), token, reportJson(identifier, category, "It is broken"));
    }

    private List<TicketEntity> ticketsOf(String identifier) {
        UUID vehicleId = vehicles.stored(identifier).getId();
        return TenantContext.system(stored::findAll).stream()
                .filter(t -> t.getVehicleId().equals(vehicleId))
                .toList();
    }

    private static String read(MockHttpServletResponse response, String path) throws Exception {
        return JsonPath.read(response.getContentAsString(), path).toString();
    }

    /** The problem body without {@code instance}, which repeats the request path. */
    private static Map<String, Object> withoutInstance(MockHttpServletResponse response)
            throws Exception {
        Map<String, Object> body =
                new java.util.HashMap<>(JsonPath.read(response.getContentAsString(), "$"));
        body.remove("instance");
        return body;
    }

    // --- AC1 ---

    @Test
    void ac1AnEmployeeReportsAFaultAndSeesTheTicketReferenceAndTheVehicleIdentifier()
            throws Exception {
        String bike = vehicleOf(HOSPITAL_DA_RIA);

        MockHttpServletResponse response =
                send(post(REPORTS), employee, reportJson(bike, "BRAKES", "Front brake is loose"));

        assertThat(response.getStatus()).as(response.getContentAsString()).isEqualTo(201);
        assertThat(read(response, "$.vehicleIdentifier")).isEqualTo(bike);
        assertThat(read(response, "$.outcome")).isEqualTo("CREATED");
        assertThat(read(response, "$.status")).isEqualTo("OPEN");
        List<TicketEntity> stored = ticketsOf(bike);
        assertThat(stored).hasSize(1);
        TicketEntity ticket = stored.get(0);
        assertThat(read(response, "$.ticketId")).isEqualTo(ticket.getId().toString());
        assertThat(ticket.getCreatedBy()).isEqualTo("marta.oliveira");
        assertThat(ticket.getOrganizationId()).isEqualTo(HOSPITAL_DA_RIA);
        assertThat(ticket.getFaultCategory()).isEqualTo("BRAKES");
        assertThat(ticket.getDescription())
                .isEqualTo("Reported by an employee: Front brake is loose");
        assertThat(response.getContentAsString())
                .as("priority, deadline and assignee are operator information")
                .doesNotContain("priority", "deadline", "assignee");
    }

    // --- AC2 ---

    @ParameterizedTest
    @CsvSource({
        "BRAKES,true,MAINTENANCE",
        "BATTERY,true,MAINTENANCE",
        "COSMETIC_BODY,false,AVAILABLE"
    })
    void ac2ABlockingFaultTakesTheVehicleOutOfServiceAndACosmeticOneOnlyOpensATicket(
            String category, boolean blocking, String state) throws Exception {
        String bike = vehicleOf(HOSPITAL_DA_RIA);

        MockHttpServletResponse response = report(employee, bike, category);

        assertThat(response.getStatus()).as(response.getContentAsString()).isEqualTo(201);
        assertThat(ticketsOf(bike).get(0).isBlocking()).isEqualTo(blocking);
        assertThat(vehicles.stored(bike).getState()).isEqualTo(state);
    }

    // --- AC3 ---

    @Test
    void ac3ABlockingFaultDuringATripOpensTheTicketAndLeavesTheVehicleInUse() throws Exception {
        String bike = vehicleOf(HOSPITAL_DA_RIA);
        vehicles.setState(bike, "IN_USE");

        MockHttpServletResponse response = report(employee, bike, "BRAKES");

        assertThat(response.getStatus()).as(response.getContentAsString()).isEqualTo(201);
        assertThat(ticketsOf(bike))
                .singleElement()
                .satisfies(t -> assertThat(t.isBlocking()).isTrue());
        assertThat(vehicles.stored(bike).getState()).isEqualTo("IN_USE");
    }

    // --- AC5 ---

    @Test
    void ac5TheSameUnresolvedFaultReportedAgainReturnsTheSameTicketAndOpensNoOther()
            throws Exception {
        String bike = vehicleOf(HOSPITAL_DA_RIA);
        MockHttpServletResponse first = report(employee, bike, "MOTOR");

        MockHttpServletResponse again = report(employee, bike, "MOTOR");

        assertThat(again.getStatus()).as(again.getContentAsString()).isEqualTo(200);
        assertThat(read(again, "$.outcome")).isEqualTo("EXISTING");
        assertThat(read(again, "$.ticketId")).isEqualTo(read(first, "$.ticketId"));
        assertThat(ticketsOf(bike)).hasSize(1);
    }

    // --- AC6 ---

    @Test
    void ac6AVehicleOfAnotherOrganizationIsRefusedLikeAMissingOneAndNothingChanges()
            throws Exception {
        String theirs = vehicleOf(FleetTestConfiguration.OTHER_ORGANIZATION);
        String unallocated = vehicleOf(null);
        String mine = vehicleOf(HOSPITAL_DA_RIA);
        // Positive control: the same employee can report their own organization's vehicle.
        assertThat(report(employee, mine, "BRAKES").getStatus()).isEqualTo(201);

        MockHttpServletResponse foreign = report(employee, theirs, "BRAKES");
        MockHttpServletResponse loose = report(employee, unallocated, "BRAKES");
        MockHttpServletResponse missing = report(employee, unique(), "BRAKES");

        assertThat(foreign.getStatus()).isEqualTo(404);
        assertThat(loose.getStatus()).isEqualTo(404);
        assertThat(read(foreign, "$.code")).isEqualTo("VEHICLE_NOT_FOUND");
        assertThat(withoutInstance(foreign))
                .as("no existence leak: same body as a vehicle that does not exist")
                .isEqualTo(withoutInstance(missing))
                .isEqualTo(withoutInstance(loose));
        assertThat(ticketsOf(theirs)).isEmpty();
        assertThat(ticketsOf(unallocated)).isEmpty();
        assertThat(vehicles.stored(theirs).getState()).isEqualTo("AVAILABLE");
    }

    // --- W32-D1: only employees report through this route ---

    @Test
    void w32D1OnlyAnEmployeeMayReportOrReadTheCategories() throws Exception {
        String bike = vehicleOf(HOSPITAL_DA_RIA);
        for (String token :
                List.of(
                        TestTokens.fleetManager(),
                        TestTokens.technician(),
                        TestTokens.clientManager(),
                        TestTokens.admin())) {
            assertThat(report(token, bike, "BRAKES").getStatus()).isEqualTo(403);
            assertThat(send(get(REPORTS + "/categories"), token, null).getStatus()).isEqualTo(403);
        }
        assertThat(report(null, bike, "BRAKES").getStatus()).isEqualTo(401);
        assertThat(ticketsOf(bike)).isEmpty();
    }

    @Test
    void w32D2TheEmployeeGetsTheCatalogueCategoriesWithTheirSeverity() throws Exception {
        MockHttpServletResponse response = send(get(REPORTS + "/categories"), employee, null);

        assertThat(response.getStatus()).isEqualTo(200);
        List<String> keys = JsonPath.read(response.getContentAsString(), "$[*].category");
        assertThat(keys)
                .containsExactly(
                        "BRAKES",
                        "BATTERY",
                        "MOTOR",
                        "SAFETY",
                        "COSMETIC_BODY",
                        "COSMETIC_SADDLE",
                        "UNKNOWN");
        List<Boolean> blocking =
                JsonPath.read(
                        response.getContentAsString(),
                        "$[?(@.category=='COSMETIC_BODY')].blocking");
        assertThat(blocking).containsExactly(false);
    }

    @Test
    void anInvalidReportIsRefusedWithEveryInvalidField() throws Exception {
        MockHttpServletResponse response =
                send(
                        post(REPORTS),
                        employee,
                        "{\"vehicleIdentifier\":\"\",\"faultCategory\":\"BELL\"}");

        assertThat(response.getStatus()).isEqualTo(422);
        List<String> fields = JsonPath.read(response.getContentAsString(), "$.fields[*].field");
        assertThat(fields).containsExactlyInAnyOrder("vehicleIdentifier", "faultCategory");
    }
}
