package pt.ua.workwheels.maintenance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.head;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import com.jayway.jsonpath.JsonPath;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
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
 * WW-116 through the real security filter chain, real Flyway schema (V9) and real PostgreSQL.
 * Assertions on stored data use a fresh repository query. Identifiers are unique per test because
 * the database is shared across the JVM.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({PostgresTestConfiguration.class, TestJwtConfiguration.class, FleetTestConfiguration.class})
class TicketApiIT {
    private static final String TICKETS = "/api/v1/tickets";
    private static final String HOSPITAL_DA_RIA = "c5a995de-49f9-4541-9e48-57186f68e851";

    @Autowired private MockMvc mvc;
    @Autowired private VehicleFixtures vehicles;
    @Autowired private TicketJpaRepository stored;

    private final String fleet = TestTokens.fleetManager();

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

    /** Registers a vehicle through the real API and returns its id; the identifier is unique. */
    private String vehicle(String identifier) throws Exception {
        MockHttpServletResponse response =
                send(
                        post("/api/v1/vehicles"),
                        fleet,
                        "{\"identifier\":\""
                                + identifier
                                + "\",\"type\":\"ELECTRIC_BIKE\",\"attributes\":{\"model\":\"M\"}}");
        assertThat(response.getStatus()).as(response.getContentAsString()).isEqualTo(201);
        return JsonPath.read(response.getContentAsString(), "$.id");
    }

    private static String ticketJson(
            String vehicleId, String kind, String priority, boolean blocking, String category) {
        return "{"
                + "\"vehicleId\":\""
                + vehicleId
                + "\",\"kind\":\""
                + kind
                + "\",\"priority\":\""
                + priority
                + "\",\"blocking\":"
                + blocking
                + ",\"faultCategory\":\""
                + category
                + "\",\"description\":\"Something is wrong\"}";
    }

    private MockHttpServletResponse open(
            String token, String vehicleId, String priority, boolean blocking, String category)
            throws Exception {
        return send(
                post(TICKETS),
                token,
                ticketJson(vehicleId, "REPAIR", priority, blocking, category));
    }

    private String openOk(String vehicleId, String priority, boolean blocking, String category)
            throws Exception {
        MockHttpServletResponse response = open(fleet, vehicleId, priority, blocking, category);
        assertThat(response.getStatus()).as(response.getContentAsString()).isEqualTo(201);
        return JsonPath.read(response.getContentAsString(), "$.id");
    }

    private static String code(MockHttpServletResponse response) throws Exception {
        return JsonPath.read(response.getContentAsString(), "$.code");
    }

    private long count(String vehicleId) {
        return TenantContext.system(stored::findAll).stream()
                .filter(t -> t.getVehicleId().equals(UUID.fromString(vehicleId)))
                .count();
    }

    private TicketEntity row(String ticketId) {
        return TenantContext.system(() -> stored.findById(UUID.fromString(ticketId)).orElseThrow());
    }

    // --- AC1: kind, priority, blocking flag, description; Open with deadline = creation + SLA ---

    @ParameterizedTest
    @CsvSource({"P1,4", "P2,24", "P3,72"})
    void ac1AFleetManagerOpensATicketThatStartsOpenWithTheSlaDeadline(String priority, long hours)
            throws Exception {
        String vehicleId = vehicle(unique());
        Instant before = Instant.now();

        MockHttpServletResponse response = open(fleet, vehicleId, priority, false, "COSMETIC_BODY");
        Instant after = Instant.now();

        assertThat(response.getStatus()).isEqualTo(201);
        String body = response.getContentAsString();
        assertThat((String) JsonPath.read(body, "$.status")).isEqualTo("OPEN");
        assertThat((String) JsonPath.read(body, "$.kind")).isEqualTo("REPAIR");
        assertThat((String) JsonPath.read(body, "$.priority")).isEqualTo(priority);
        assertThat((Boolean) JsonPath.read(body, "$.blocking")).isFalse();
        assertThat((String) JsonPath.read(body, "$.vehicleId")).isEqualTo(vehicleId);
        assertThat(response.getHeader("Location"))
                .as("there is no GET by id, so no link is promised")
                .isNull();
        Instant created = Instant.parse(JsonPath.read(body, "$.createdAt"));
        Instant deadline = Instant.parse(JsonPath.read(body, "$.deadline"));
        assertThat(created).isBetween(before.minusSeconds(1), after.plusSeconds(1));
        assertThat(Duration.between(created, deadline)).isEqualTo(Duration.ofHours(hours));
        assertThat(count(vehicleId)).isEqualTo(1);
    }

    @Test
    void ac1EveryKindIsAcceptedAndAnInvalidOneIsRefusedWithItsField() throws Exception {
        // WW-33: a relocation needs a route and is refused here (RelocationApiIT).
        for (String kind : List.of("REPAIR", "RECOVERY")) {
            String vehicleId = vehicle(unique());
            MockHttpServletResponse ok =
                    send(
                            post(TICKETS),
                            fleet,
                            ticketJson(
                                    vehicleId,
                                    kind,
                                    "P2",
                                    false,
                                    kind.equals("REPAIR") ? "BRAKES" : kind));
            assertThat(ok.getStatus()).as(kind).isEqualTo(201);
        }
        String vehicleId = vehicle(unique());
        MockHttpServletResponse bad =
                send(post(TICKETS), fleet, ticketJson(vehicleId, "FIX", "P9", true, "BRAKES"));

        assertThat(bad.getStatus()).isEqualTo(422);
        assertThat(code(bad)).isEqualTo("VALIDATION_FAILED");
        List<String> fields = JsonPath.read(bad.getContentAsString(), "$.fields[*].field");
        assertThat(fields).containsExactlyInAnyOrder("kind", "priority");
        assertThat(count(vehicleId)).isZero();
    }

    @Test
    void aMissingDescriptionOrBodyIsRefusedAsValidationNotAServerError() throws Exception {
        String vehicleId = vehicle(unique());

        MockHttpServletResponse noDescription =
                send(
                        post(TICKETS),
                        fleet,
                        "{\"vehicleId\":\""
                                + vehicleId
                                + "\",\"kind\":\"REPAIR\",\"priority\":\"P1\",\"blocking\":true,"
                                + "\"faultCategory\":\"BRAKES\"}");
        MockHttpServletResponse malformed = send(post(TICKETS), fleet, "{not json");

        assertThat(noDescription.getStatus()).isEqualTo(422);
        assertThat(malformed.getStatus()).isEqualTo(400);
        assertThat(code(malformed)).isEqualTo("MALFORMED_REQUEST");
    }

    @Test
    void d3AFaultCategoryOutsideTheTelemetryCatalogueIsRefusedOnItsField() throws Exception {
        String vehicleId = vehicle(unique());

        MockHttpServletResponse response = open(fleet, vehicleId, "P1", true, "HOVERBOARD");
        MockHttpServletResponse unknownIsAccepted = open(fleet, vehicleId, "P1", true, "UNKNOWN");

        assertThat(response.getStatus()).isEqualTo(422);
        assertThat(code(response)).isEqualTo("VALIDATION_FAILED");
        List<String> fields = JsonPath.read(response.getContentAsString(), "$.fields[*].field");
        assertThat(fields).containsExactly("faultCategory");
        assertThat(unknownIsAccepted.getStatus())
                .as("D-12: an unknown fault code is a known, blocking category")
                .isEqualTo(201);
        assertThat(count(vehicleId)).isEqualTo(1);
    }

    @Test
    void aTicketForAnUnknownVehicleIsNotFoundAndARetiredVehicleIsAConflict() throws Exception {
        MockHttpServletResponse unknown =
                open(fleet, UUID.randomUUID().toString(), "P1", true, "BRAKES");
        String identifier = unique();
        String retiredId = vehicle(identifier);
        vehicles.setState(identifier, "RETIRED");
        MockHttpServletResponse retired = open(fleet, retiredId, "P1", true, "BRAKES");

        assertThat(unknown.getStatus()).isEqualTo(404);
        assertThat(code(unknown)).isEqualTo("VEHICLE_NOT_FOUND");
        assertThat(retired.getStatus()).isEqualTo(409);
        assertThat(code(retired)).isEqualTo("VEHICLE_RETIRED");
        assertThat(count(retiredId)).isZero();
    }

    // --- AC2: blocking takes the vehicle out of service, cosmetic does not ---

    @Test
    void ac2ABlockingTicketPutsTheVehicleInMaintenance() throws Exception {
        String identifier = unique();
        String vehicleId = vehicle(identifier);

        open(fleet, vehicleId, "P1", true, "BRAKES");

        assertThat(vehicles.stored(identifier).getState()).isEqualTo("MAINTENANCE");
    }

    @Test
    void ac2ACosmeticTicketLeavesTheVehicleAvailable() throws Exception {
        String identifier = unique();
        String vehicleId = vehicle(identifier);

        MockHttpServletResponse response = open(fleet, vehicleId, "P3", false, "COSMETIC_BODY");

        assertThat(response.getStatus()).isEqualTo(201);
        assertThat(vehicles.stored(identifier).getState()).isEqualTo("AVAILABLE");
    }

    @Test
    void d2ABlockingTicketOnAVehicleInUseDoesNotInterruptTheTrip() throws Exception {
        String identifier = unique();
        String vehicleId = vehicle(identifier);
        vehicles.setState(identifier, "IN_USE");

        MockHttpServletResponse response = open(fleet, vehicleId, "P1", true, "BRAKES");

        assertThat(response.getStatus()).isEqualTo(201);
        assertThat(vehicles.stored(identifier).getState()).as("WW-107 D-04").isEqualTo("IN_USE");
        assertThat(count(vehicleId)).isEqualTo(1);
    }

    @Test
    void aTicketCopiesTheOrganizationOfTheVehicleAndAnUnallocatedVehicleHasNone() throws Exception {
        String allocated = unique();
        String allocatedId = vehicle(allocated);
        vehicles.allocate(allocated, UUID.fromString(HOSPITAL_DA_RIA));
        String unallocatedId = vehicle(unique());

        String withOrganization = openOk(allocatedId, "P2", false, "COSMETIC_BODY");
        String withoutOrganization = openOk(unallocatedId, "P2", false, "COSMETIC_BODY");

        assertThat(row(withOrganization).getOrganizationId())
                .isEqualTo(UUID.fromString(HOSPITAL_DA_RIA));
        assertThat(row(withoutOrganization).getOrganizationId()).isNull();
    }

    // --- AC4: one unresolved ticket per vehicle and fault category (BR6, D6) ---

    @Test
    void ac4ASecondRequestReturnsTheExistingTicketWith200AndStoresNoSecondOne() throws Exception {
        String vehicleId = vehicle(unique());
        MockHttpServletResponse first = open(fleet, vehicleId, "P1", true, "BRAKES");

        MockHttpServletResponse second = open(fleet, vehicleId, "P3", false, "BRAKES");

        assertThat(first.getStatus()).isEqualTo(201);
        assertThat(second.getStatus()).isEqualTo(200);
        assertThat((String) JsonPath.read(second.getContentAsString(), "$.id"))
                .isEqualTo(JsonPath.<String>read(first.getContentAsString(), "$.id"));
        assertThat((String) JsonPath.read(second.getContentAsString(), "$.priority"))
                .as("the existing ticket is returned unchanged")
                .isEqualTo("P1");
        assertThat(count(vehicleId)).isEqualTo(1);
    }

    @Test
    void ac4ADifferentCategoryOnTheSameVehicleIsAnotherTicket() throws Exception {
        String vehicleId = vehicle(unique());

        openOk(vehicleId, "P1", true, "BRAKES");
        openOk(vehicleId, "P1", true, "MOTOR");

        assertThat(count(vehicleId)).isEqualTo(2);
    }

    @Test
    void ac4TwoSimultaneousRequestsLeaveExactlyOneTicketAndTheDatabaseDecides() throws Exception {
        String vehicleId = vehicle(unique());
        int requests = 8;
        ExecutorService pool = Executors.newFixedThreadPool(requests);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<MockHttpServletResponse>> futures = new ArrayList<>();
            for (int i = 0; i < requests; i++) {
                Callable<MockHttpServletResponse> task =
                        () -> {
                            start.await();
                            return open(fleet, vehicleId, "P1", true, "BRAKES");
                        };
                futures.add(pool.submit(task));
            }
            start.countDown();
            List<Integer> statuses = new ArrayList<>();
            List<String> ids = new ArrayList<>();
            for (Future<MockHttpServletResponse> future : futures) {
                MockHttpServletResponse response = future.get();
                statuses.add(response.getStatus());
                ids.add(JsonPath.read(response.getContentAsString(), "$.id"));
            }

            assertThat(statuses).containsOnly(200, 201);
            assertThat(statuses.stream().filter(s -> s == 201)).hasSize(1);
            assertThat(ids.stream().distinct()).hasSize(1);
            assertThat(count(vehicleId)).isEqualTo(1);
        } finally {
            pool.shutdownNow();
        }
    }

    // --- US2: assignment ---

    @Test
    void assigningAnOpenTicketToATechnicianMakesItAssigned() throws Exception {
        String ticketId = openOk(vehicle(unique()), "P1", true, "BRAKES");

        MockHttpServletResponse response =
                send(
                        put(TICKETS + "/" + ticketId + "/assignee"),
                        fleet,
                        "{\"technician\":\"carlos.mendes\",\"version\":0}");

        assertThat(response.getStatus()).as(response.getContentAsString()).isEqualTo(200);
        String body = response.getContentAsString();
        assertThat((String) JsonPath.read(body, "$.status")).isEqualTo("ASSIGNED");
        assertThat((String) JsonPath.read(body, "$.assignee")).isEqualTo("carlos.mendes");
        assertThat(((Number) JsonPath.read(body, "$.version")).longValue()).isEqualTo(1);
        assertThat(row(ticketId).getStatus()).isEqualTo("ASSIGNED");
        assertThat(row(ticketId).getAssigneeSubject()).isEqualTo("carlos.mendes");
    }

    @Test
    void aRetriedAssignmentIsIdempotentAndAStaleVersionToSomeoneElseIsAConflict() throws Exception {
        String ticketId = openOk(vehicle(unique()), "P1", true, "BRAKES");
        String url = TICKETS + "/" + ticketId + "/assignee";
        send(put(url), fleet, "{\"technician\":\"carlos.mendes\",\"version\":0}");

        MockHttpServletResponse retry =
                send(put(url), fleet, "{\"technician\":\"carlos.mendes\",\"version\":0}");
        MockHttpServletResponse stale =
                send(put(url), fleet, "{\"technician\":\"bruno.sousa\",\"version\":0}");

        assertThat(retry.getStatus()).isEqualTo(200);
        assertThat(((Number) JsonPath.read(retry.getContentAsString(), "$.version")).longValue())
                .isEqualTo(1);
        assertThat(stale.getStatus()).isEqualTo(409);
        assertThat(code(stale)).isEqualTo("TICKET_VERSION_CONFLICT");
        assertThat(
                        ((Number) JsonPath.read(stale.getContentAsString(), "$.currentVersion"))
                                .longValue())
                .isEqualTo(1);
        assertThat(row(ticketId).getAssigneeSubject()).isEqualTo("carlos.mendes");
    }

    @Test
    void aSubjectThatIsNotATechnicianIsRefusedAndTheTicketIsUnchanged() throws Exception {
        String ticketId = openOk(vehicle(unique()), "P1", true, "BRAKES");

        MockHttpServletResponse response =
                send(
                        put(TICKETS + "/" + ticketId + "/assignee"),
                        fleet,
                        "{\"technician\":\"marta.oliveira\",\"version\":0}");

        assertThat(response.getStatus()).isEqualTo(422);
        assertThat(code(response)).isEqualTo("NOT_A_TECHNICIAN");
        assertThat(row(ticketId).getStatus()).isEqualTo("OPEN");
        assertThat(row(ticketId).getAssigneeSubject()).isNull();
    }

    @Test
    void assigningAnUnknownTicketIsNotFoundAndAMissingVersionIsValidation() throws Exception {
        String ticketId = openOk(vehicle(unique()), "P1", true, "BRAKES");

        MockHttpServletResponse unknown =
                send(
                        put(TICKETS + "/" + UUID.randomUUID() + "/assignee"),
                        fleet,
                        "{\"technician\":\"carlos.mendes\",\"version\":0}");
        MockHttpServletResponse noVersion =
                send(
                        put(TICKETS + "/" + ticketId + "/assignee"),
                        fleet,
                        "{\"technician\":\"carlos.mendes\"}");
        MockHttpServletResponse notAUuid =
                send(
                        put(TICKETS + "/not-a-uuid/assignee"),
                        fleet,
                        "{\"technician\":\"carlos.mendes\",\"version\":0}");

        assertThat(unknown.getStatus()).isEqualTo(404);
        assertThat(code(unknown)).isEqualTo("TICKET_NOT_FOUND");
        assertThat(noVersion.getStatus()).isEqualTo(422);
        assertThat(notAUuid.getStatus()).isEqualTo(404);
    }

    @Test
    void d5ATicketInProgressCannotBeReassigned() throws Exception {
        String ticketId = openOk(vehicle(unique()), "P1", true, "BRAKES");
        String url = TICKETS + "/" + ticketId + "/assignee";
        send(put(url), fleet, "{\"technician\":\"carlos.mendes\",\"version\":0}");
        // WW-35 owns the transition to IN_PROGRESS; here it is put in place through the repository.
        TenantContext.system(() -> {
            TicketEntity entity = stored.findById(UUID.fromString(ticketId)).orElseThrow();
            entity.setStatus("IN_PROGRESS");
            return stored.saveAndFlush(entity);
        });
        long version = row(ticketId).getVersion();

        MockHttpServletResponse response =
                send(
                        put(url),
                        fleet,
                        "{\"technician\":\"bruno.sousa\",\"version\":" + version + "}");

        assertThat(response.getStatus()).isEqualTo(409);
        assertThat(code(response)).isEqualTo("TICKET_NOT_ASSIGNABLE");
        assertThat(row(ticketId).getAssigneeSubject()).isEqualTo("carlos.mendes");
    }

    @Test
    void theTechnicianPickerListsTechniciansOnly() throws Exception {
        MockHttpServletResponse response = send(get("/api/v1/technicians"), fleet, null);

        assertThat(response.getStatus()).isEqualTo(200);
        List<String> subjects = JsonPath.read(response.getContentAsString(), "$[*].subject");
        assertThat(subjects)
                .contains("carlos.mendes")
                .doesNotContain("marta.oliveira", "ines.duarte", "client.technician");
        List<String> names =
                JsonPath.read(
                        response.getContentAsString(), "$[?(@.subject=='carlos.mendes')].name");
        assertThat(names).containsExactly("Carlos Mendes");
    }

    @Test
    void aTechnicianWithoutAResolvableNameIsStillListedWithANullName() throws Exception {
        MockHttpServletResponse response = send(get("/api/v1/technicians"), fleet, null);

        List<Object> names =
                JsonPath.read(response.getContentAsString(), "$[?(@.subject=='bruno.sousa')].name");
        assertThat(names).hasSize(1);
        assertThat(names.get(0)).isNull();
    }

    // --- US3: the operator list ---

    @Test
    void theListShowsPriorityDeadlineAndTimeLeftOrderedByPriorityThenDeadline() throws Exception {
        String p3 = openOk(vehicle(unique()), "P3", false, "COSMETIC_BODY");
        String p2 = openOk(vehicle(unique()), "P2", true, "MOTOR");
        String p1a = openOk(vehicle(unique()), "P1", true, "BRAKES");
        String p1b = openOk(vehicle(unique()), "P1", true, "BATTERY");
        List<String> mine = List.of(p3, p2, p1a, p1b);

        MockHttpServletResponse response = send(get(TICKETS), fleet, null);

        assertThat(response.getStatus()).isEqualTo(200);
        List<String> ids = JsonPath.read(response.getContentAsString(), "$[*].id");
        assertThat(ids.stream().filter(mine::contains).toList()).containsExactly(p1a, p1b, p2, p3);
        List<Integer> left =
                JsonPath.read(
                        response.getContentAsString(), "$[?(@.id=='" + p1a + "')].timeLeftSeconds");
        assertThat(left).singleElement().satisfies(s -> assertThat(s).isBetween(14_000, 14_400));
        List<Boolean> near =
                JsonPath.read(
                        response.getContentAsString(), "$[?(@.id=='" + p1a + "')].nearDeadline");
        assertThat(near).containsExactly(false);
    }

    // --- WW-240 (F-01 of EXP-I5-MAINT-01): every answer shows the ticket as the list does ---

    @Test
    void ww240TheAnswersToOpenAndAssignCarryTheSameVehicleIdentifierTimeLeftAndHighlightAsTheList()
            throws Exception {
        String identifier = unique();
        String vehicleId = vehicle(identifier);

        MockHttpServletResponse opened = open(fleet, vehicleId, "P2", true, "BRAKES");
        assertThat(opened.getStatus()).as(opened.getContentAsString()).isEqualTo(201);
        String openBody = opened.getContentAsString();
        String ticketId = JsonPath.read(openBody, "$.id");
        assertSameAsTheList(openBody, ticketId, identifier, 86_000, 86_400, false);

        MockHttpServletResponse assigned =
                send(
                        put(TICKETS + "/" + ticketId + "/assignee"),
                        fleet,
                        "{\"technician\":\"carlos.mendes\",\"version\":0}");
        assertThat(assigned.getStatus()).as(assigned.getContentAsString()).isEqualTo(200);
        assertSameAsTheList(
                assigned.getContentAsString(), ticketId, identifier, 86_000, 86_400, false);
    }

    @Test
    void ww240AnUnassignedP1TicketAlreadyNearItsDeadlineIsHighlightedInTheAnswerToOpen()
            throws Exception {
        String vehicleId = vehicle(unique());
        String ticketId = openOk(vehicleId, "P1", true, "BRAKES");
        TicketEntity entity = row(ticketId);
        // Move the deadline inside the near-deadline window (a quarter of the 4 h P1 window).
        TenantContext.system(() -> {
            entity.setDeadline(Instant.now().plus(Duration.ofMinutes(30)));
            return stored.save(entity);
        });

        MockHttpServletResponse repeat = open(fleet, vehicleId, "P1", true, "BRAKES");

        assertThat(repeat.getStatus()).as(repeat.getContentAsString()).isEqualTo(200);
        String body = repeat.getContentAsString();
        assertThat((String) JsonPath.read(body, "$.outcome")).isEqualTo("EXISTING");
        assertThat((Boolean) JsonPath.read(body, "$.nearDeadline")).isTrue();
        assertThat(((Number) JsonPath.read(body, "$.timeLeftSeconds")).longValue())
                .isBetween(1_700L, 1_800L);
    }

    /** The answer's three list fields: as expected, and equal to the list's row for the ticket. */
    private void assertSameAsTheList(
            String answer,
            String ticketId,
            String identifier,
            long minLeft,
            long maxLeft,
            boolean near)
            throws Exception {
        assertThat((String) JsonPath.read(answer, "$.vehicleIdentifier")).isEqualTo(identifier);
        long left = ((Number) JsonPath.read(answer, "$.timeLeftSeconds")).longValue();
        assertThat(left).isBetween(minLeft, maxLeft);
        assertThat((Boolean) JsonPath.read(answer, "$.nearDeadline")).isEqualTo(near);

        String list = send(get(TICKETS), fleet, null).getContentAsString();
        List<String> listed =
                JsonPath.read(list, "$[?(@.id=='" + ticketId + "')].vehicleIdentifier");
        assertThat(listed).containsExactly(identifier);
        List<Number> listedLeft =
                JsonPath.read(list, "$[?(@.id=='" + ticketId + "')].timeLeftSeconds");
        assertThat(listedLeft)
                .singleElement()
                .satisfies(l -> assertThat(l.longValue()).isBetween(left - 5, left));
        List<Boolean> listedNear =
                JsonPath.read(list, "$[?(@.id=='" + ticketId + "')].nearDeadline");
        assertThat(listedNear).containsExactly(near);
    }

    @Test
    void theListDoesNotIncludeResolvedTickets() throws Exception {
        String ticketId = openOk(vehicle(unique()), "P1", true, "BRAKES");
        TenantContext.system(() -> {
            TicketEntity entity = stored.findById(UUID.fromString(ticketId)).orElseThrow();
            entity.setStatus("RESOLVED");
            return stored.saveAndFlush(entity);
        });

        MockHttpServletResponse response = send(get(TICKETS), fleet, null);

        List<String> ids = JsonPath.read(response.getContentAsString(), "$[*].id");
        assertThat(ids).doesNotContain(ticketId);
    }

    // --- AC6: access ---

    @ParameterizedTest
    @ValueSource(
            strings = {"employee", "technician", "clientManager", "admin", "otherClientManager"})
    void ac6OnlyAFleetManagerMayOpenAssignOrListAndOthersChangeNothing(String persona)
            throws Exception {
        String token =
                switch (persona) {
                    case "employee" -> TestTokens.employee();
                    case "technician" -> TestTokens.technician();
                    case "clientManager" -> TestTokens.clientManager();
                    case "admin" -> TestTokens.admin();
                    default -> FleetTestConfiguration.otherClientManagerToken();
                };
        String vehicleId = vehicle(unique());
        String ticketId = openOk(vehicle(unique()), "P1", true, "BRAKES");

        MockHttpServletResponse open = open(token, vehicleId, "P1", true, "BRAKES");
        MockHttpServletResponse assign =
                send(
                        put(TICKETS + "/" + ticketId + "/assignee"),
                        token,
                        "{\"technician\":\"carlos.mendes\",\"version\":0}");
        MockHttpServletResponse list = send(get(TICKETS), token, null);
        MockHttpServletResponse technicians = send(get("/api/v1/technicians"), token, null);

        assertThat(open.getStatus()).isEqualTo(403);
        assertThat(assign.getStatus()).isEqualTo(403);
        assertThat(list.getStatus()).isEqualTo(403);
        assertThat(technicians.getStatus()).isEqualTo(403);
        assertThat(count(vehicleId)).as("nothing was created").isZero();
        assertThat(row(ticketId).getStatus()).as("nothing was assigned").isEqualTo("OPEN");
    }

    @Test
    void withoutATokenEveryTicketRouteIsUnauthorized() throws Exception {
        assertThat(send(post(TICKETS), null, "{}").getStatus()).isEqualTo(401);
        assertThat(send(get(TICKETS), null, null).getStatus()).isEqualTo(401);
        assertThat(
                        send(put(TICKETS + "/" + UUID.randomUUID() + "/assignee"), null, "{}")
                                .getStatus())
                .isEqualTo(401);
        assertThat(send(get("/api/v1/technicians"), null, null).getStatus()).isEqualTo(401);
    }

    // --- D8: a repeated request that is stricter raises the existing ticket ---

    @Test
    void d8OutcomeNamesWhatTheRequestDid() throws Exception {
        String vehicleId = vehicle(unique());

        MockHttpServletResponse first = open(fleet, vehicleId, "P1", true, "BRAKES");
        MockHttpServletResponse same = open(fleet, vehicleId, "P1", true, "BRAKES");
        MockHttpServletResponse weaker = open(fleet, vehicleId, "P3", false, "BRAKES");

        assertThat((String) JsonPath.read(first.getContentAsString(), "$.outcome"))
                .isEqualTo("CREATED");
        assertThat((String) JsonPath.read(same.getContentAsString(), "$.outcome"))
                .isEqualTo("EXISTING");
        assertThat((String) JsonPath.read(weaker.getContentAsString(), "$.outcome"))
                .isEqualTo("EXISTING");
    }

    @Test
    void d8ABlockingMoreUrgentRepeatRaisesTheTicketAndTakesTheVehicleOutOfService()
            throws Exception {
        String identifier = unique();
        String vehicleId = vehicle(identifier);
        MockHttpServletResponse first = open(fleet, vehicleId, "P3", false, "BRAKES");
        assertThat(vehicles.stored(identifier).getState()).isEqualTo("AVAILABLE");

        MockHttpServletResponse second = open(fleet, vehicleId, "P1", true, "BRAKES");

        assertThat(second.getStatus()).isEqualTo(200);
        String id = JsonPath.read(first.getContentAsString(), "$.id");
        assertThat((String) JsonPath.read(second.getContentAsString(), "$.id")).isEqualTo(id);
        assertThat((String) JsonPath.read(second.getContentAsString(), "$.outcome"))
                .isEqualTo("ESCALATED");
        assertThat((String) JsonPath.read(second.getContentAsString(), "$.priority"))
                .isEqualTo("P1");
        assertThat((Boolean) JsonPath.read(second.getContentAsString(), "$.blocking")).isTrue();
        TicketEntity stored = row(id);
        assertThat(stored.getPriority()).isEqualTo("P1");
        assertThat(stored.isBlocking()).isTrue();
        assertThat(stored.getVersion()).isEqualTo(1);
        assertThat(stored.getDeadline())
                .isBetween(
                        stored.getCreatedAt().plus(Duration.ofHours(3)),
                        Instant.now().plus(Duration.ofHours(4)));
        assertThat(count(vehicleId)).isEqualTo(1);
        assertThat(vehicles.stored(identifier).getState()).isEqualTo("MAINTENANCE");
    }

    @Test
    void theCategoriesEndpointListsTheCatalogueKeysWithTheirSeverityAndUnknown() throws Exception {
        MockHttpServletResponse response = send(get(TICKETS + "/categories"), fleet, null);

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
        assertThat(send(get(TICKETS + "/categories"), TestTokens.employee(), null).getStatus())
                .isEqualTo(403);
        assertThat(send(get(TICKETS + "/categories"), null, null).getStatus()).isEqualTo(401);
    }

    @Test
    void sameAssignmentSentByManyAtOnceLeavesOneAssignmentAndNeverAServerError() throws Exception {
        String ticketId = openOk(vehicle(unique()), "P1", true, "BRAKES");
        String url = TICKETS + "/" + ticketId + "/assignee";
        int requests = 8;
        ExecutorService pool = Executors.newFixedThreadPool(requests);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<MockHttpServletResponse>> futures = new ArrayList<>();
            for (int i = 0; i < requests; i++) {
                Callable<MockHttpServletResponse> task =
                        () -> {
                            start.await();
                            return send(
                                    put(url),
                                    fleet,
                                    "{\"technician\":\"carlos.mendes\",\"version\":0}");
                        };
                futures.add(pool.submit(task));
            }
            start.countDown();
            for (Future<MockHttpServletResponse> future : futures) {
                int status = future.get(30, TimeUnit.SECONDS).getStatus();
                assertThat(status)
                        .as("an identical assignment is idempotent, never a conflict")
                        .isEqualTo(200);
            }
        } finally {
            pool.shutdownNow();
        }

        TicketEntity stored = row(ticketId);
        assertThat(stored.getAssigneeSubject()).isEqualTo("carlos.mendes");
        assertThat(stored.getStatus()).isEqualTo("ASSIGNED");
        assertThat(stored.getVersion()).as("one assignment, no duplicate history").isEqualTo(1);
    }

    @Test
    void aTechnicianOfAClientOrganizationIsRefusedAndTheTicketIsUnchanged() throws Exception {
        String ticketId = openOk(vehicle(unique()), "P2", false, "COSMETIC_BODY");

        MockHttpServletResponse response =
                send(
                        put(TICKETS + "/" + ticketId + "/assignee"),
                        fleet,
                        "{\"technician\":\"client.technician\",\"version\":0}");

        assertThat(response.getStatus()).isEqualTo(422);
        assertThat(code(response)).isEqualTo("NOT_A_TECHNICIAN");
        assertThat(row(ticketId).getStatus()).isEqualTo("OPEN");
        assertThat(row(ticketId).getAssigneeSubject()).isNull();
    }

    @Test
    void headOfTheCategoriesRouteIsAllowedForAFleetManagerLikeTheOtherTicketRoutes()
            throws Exception {
        assertThat(send(head(TICKETS + "/categories"), fleet, null).getStatus()).isEqualTo(200);
        assertThat(send(head(TICKETS + "/categories"), TestTokens.employee(), null).getStatus())
                .isEqualTo(403);
    }
}
