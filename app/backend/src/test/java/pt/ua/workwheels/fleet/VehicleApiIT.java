package pt.ua.workwheels.fleet;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.head;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import com.jayway.jsonpath.JsonPath;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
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
import pt.ua.workwheels.support.FleetTestConfiguration;
import pt.ua.workwheels.support.FleetTestConfiguration.VehicleFixtures;
import pt.ua.workwheels.support.PostgresTestConfiguration;
import pt.ua.workwheels.support.TestJwtConfiguration;
import pt.ua.workwheels.support.TestTokens;

/**
 * WW-25 through the real security filter chain (RS256-signed test tokens, production
 * issuer/audience rules), real Flyway schema and real PostgreSQL. Every assertion on stored data
 * goes through a fresh repository query. Identifiers are unique per test because the database is
 * shared across the JVM.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({PostgresTestConfiguration.class, TestJwtConfiguration.class, FleetTestConfiguration.class})
class VehicleApiIT {
    private static final String HOSPITAL_DA_RIA = "c5a995de-49f9-4541-9e48-57186f68e851";

    @Autowired private MockMvc mvc;
    @Autowired private VehicleFixtures db;

    private final String fleet = TestTokens.fleetManager();

    private static String unique() {
        return "IT-" + UUID.randomUUID().toString().substring(0, 8);
    }

    private static String json(String identifier, String type, String attributes, String extra) {
        return "{"
                + (identifier == null ? "" : "\"identifier\":\"" + identifier + "\",")
                + (type == null ? "" : "\"type\":\"" + type + "\",")
                + "\"attributes\":"
                + attributes
                + extra
                + "}";
    }

    private static String model(String value) {
        return "{\"model\":\"" + value + "\"}";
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

    private MockHttpServletResponse register(
            String token, String identifier, String type, String attributes) throws Exception {
        return send(post("/api/v1/vehicles"), token, json(identifier, type, attributes, ""));
    }

    private String registerOk(String identifier) throws Exception {
        MockHttpServletResponse response =
                register(fleet, identifier, "ELECTRIC_BIKE", model("Original"));
        assertThat(response.getStatus()).as(response.getContentAsString()).isEqualTo(201);
        return JsonPath.read(response.getContentAsString(), "$.id");
    }

    /**
     * PUT with the stored version added when the body has none (it is mandatory, H13); tests of
     * that rule use {@link #editRaw}.
     */
    private MockHttpServletResponse edit(String token, String id, String body) throws Exception {
        if (!body.contains("\"version\"")) {
            MockHttpServletResponse current = send(get("/api/v1/vehicles/" + id), fleet, null);
            if (current.getStatus() == 200) {
                long version =
                        ((Number) JsonPath.read(current.getContentAsString(), "$.version"))
                                .longValue();
                body = body.substring(0, body.length() - 1) + ",\"version\":" + version + "}";
            }
        }
        return editRaw(token, id, body);
    }

    private MockHttpServletResponse editRaw(String token, String id, String body) throws Exception {
        return send(put("/api/v1/vehicles/" + id), token, body);
    }

    private static String code(MockHttpServletResponse response) throws Exception {
        return JsonPath.read(response.getContentAsString(), "$.code");
    }

    private static String withoutInstance(MockHttpServletResponse response) throws Exception {
        return response.getContentAsString().replaceAll("\"instance\":\"[^\"]*\",?", "");
    }

    private List<String> listedIdentifiers(String token) throws Exception {
        MockHttpServletResponse response = send(get("/api/v1/vehicles"), token, null);
        assertThat(response.getStatus()).isEqualTo(200);
        return JsonPath.read(response.getContentAsString(), "$[*].identifier");
    }

    // ---- registration (AC1, AC2, AC4, AC5, AC6) ----

    @Test
    void registrationCreatesAnAvailableUnallocatedVehicleAndPersistsIt() throws Exception {
        String identifier = unique();

        MockHttpServletResponse response =
                register(
                        fleet,
                        identifier,
                        "CARGO_BIKE",
                        "{\"model\":\"Cargo-9\",\"colour\":\"red\"}");

        assertThat(response.getStatus()).isEqualTo(201);
        String body = response.getContentAsString();
        String id = JsonPath.read(body, "$.id");
        assertThat(response.getHeader("Location")).isEqualTo("/api/v1/vehicles/" + id);
        assertThat((String) JsonPath.read(body, "$.state")).isEqualTo("AVAILABLE");
        assertThat((Boolean) JsonPath.read(body, "$.active"))
                .as("ADR 0013: created inactive")
                .isFalse();
        assertThat((Object) JsonPath.read(body, "$.organizationId")).isNull();
        assertThat(((Number) JsonPath.read(body, "$.version")).longValue()).isZero();
        var stored = db.stored(identifier);
        assertThat(stored.getState()).isEqualTo("AVAILABLE");
        assertThat(stored.isActive()).isFalse();
        assertThat(stored.getType()).isEqualTo("CARGO_BIKE");
        assertThat(stored.getAttributes())
                .containsOnly(Map.entry("model", "Cargo-9"), Map.entry("colour", "red"));
        assertThat(stored.getOrganizationId()).isNull();
    }

    @Test
    void newVehicleIsListedExactlyOnceWithIdentifierAndState() throws Exception {
        String identifier = unique();
        registerOk(identifier);

        MockHttpServletResponse list = send(get("/api/v1/vehicles"), fleet, null);

        List<Map<String, Object>> matches =
                JsonPath.read(
                        list.getContentAsString(), "$[?(@.identifier=='" + identifier + "')]");
        assertThat(matches).hasSize(1);
        assertThat(matches.get(0)).containsEntry("state", "AVAILABLE");
    }

    @Test
    void duplicateIdentifierIsRejectedAndTheOriginalIsUnchanged() throws Exception {
        String identifier = unique();
        registerOk(identifier);

        MockHttpServletResponse second =
                register(fleet, identifier, "CARGO_BIKE", model("Intruder"));

        assertThat(second.getStatus()).isEqualTo(409);
        assertThat(code(second)).isEqualTo("VEHICLE_IDENTIFIER_TAKEN");
        assertThat(second.getContentAsString())
                .as("fields only for validation errors")
                .doesNotContain("fields");
        var stored = db.stored(identifier);
        assertThat(stored.getType()).isEqualTo("ELECTRIC_BIKE");
        assertThat(stored.getAttributes()).containsOnly(Map.entry("model", "Original"));
        assertThat(db.count(identifier)).isEqualTo(1);
    }

    @Test
    void identifierIsGloballyUniqueEvenWhenTheVehicleIsAllocatedToAnOrganization()
            throws Exception {
        String identifier = unique();
        registerOk(identifier);
        db.allocate(identifier, UUID.fromString(HOSPITAL_DA_RIA));

        MockHttpServletResponse second =
                register(fleet, identifier, "ELECTRIC_BIKE", model("Again"));

        assertThat(second.getStatus()).isEqualTo(409);
        assertThat(db.count(identifier)).isEqualTo(1);
    }

    @Test
    void concurrentRegistrationsOfTheSameIdentifierCreateExactlyOneVehicle() throws Exception {
        String identifier = unique();
        int threads = 12;
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        try {
            List<Future<MockHttpServletResponse>> futures = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                String attributes = model("Racer-" + i);
                Callable<MockHttpServletResponse> task =
                        () -> {
                            start.await();
                            return register(fleet, identifier, "ELECTRIC_BIKE", attributes);
                        };
                futures.add(pool.submit(task));
            }
            start.countDown();
            List<Integer> statuses = new ArrayList<>();
            for (Future<MockHttpServletResponse> future : futures) {
                MockHttpServletResponse response = future.get();
                statuses.add(response.getStatus());
                if (response.getStatus() == 409) {
                    assertThat(code(response)).isEqualTo("VEHICLE_IDENTIFIER_TAKEN");
                }
            }
            assertThat(statuses.stream().filter(s -> s == 201)).hasSize(1);
            assertThat(statuses.stream().filter(s -> s == 409)).hasSize(threads - 1);
            assertThat(db.count(identifier)).isEqualTo(1);
        } finally {
            pool.shutdownNow();
        }
    }

    @ParameterizedTest
    @CsvSource(
            delimiter = '|',
            nullValues = "null",
            value = {
                "HOVERBOARD|{\"model\":\"m\"}|type",
                "null|{\"model\":\"m\"}|type",
                "ELECTRIC_BIKE|{}|attributes.model",
                "ELECTRIC_BIKE|{\"model\":\" \"}|attributes.model",
                "ELECTRIC_BIKE|{\"model\":\"m\",\"Bad Key\":\"x\"}|attributes.Bad Key"
            })
    void invalidTypeOrAttributesFailWithAFieldErrorAndStoreNothing(
            String type, String attributes, String field) throws Exception {
        String identifier = unique();

        MockHttpServletResponse response = register(fleet, identifier, type, attributes);

        assertThat(response.getStatus()).isEqualTo(422);
        assertThat(code(response)).isEqualTo("VALIDATION_FAILED");
        // RFC 9457 Problem Details: the stable refusal code is an extension member beside
        // status/title/detail.
        assertThat(response.getContentType()).startsWith("application/problem+json");
        assertThat((Integer) JsonPath.read(response.getContentAsString(), "$.status"))
                .isEqualTo(422);
        assertThat((String) JsonPath.read(response.getContentAsString(), "$.title"))
                .isEqualTo("Unprocessable Content");
        List<String> fields = JsonPath.read(response.getContentAsString(), "$.fields[*].field");
        assertThat(fields).contains(field);
        assertThat(db.count(identifier)).isZero();
        assertThat(listedIdentifiers(fleet)).doesNotContain(identifier);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "ab", "-starts-with-dash", "has space", "slash/inside"})
    void invalidIdentifierFailsWithAFieldError(String identifier) throws Exception {
        MockHttpServletResponse response = register(fleet, identifier, "ELECTRIC_BIKE", model("m"));

        assertThat(response.getStatus()).isEqualTo(422);
        List<String> fields = JsonPath.read(response.getContentAsString(), "$.fields[*].field");
        assertThat(fields).contains("identifier");
    }

    @Test
    void malformedJsonIsABadRequest() throws Exception {
        MockHttpServletResponse response = send(post("/api/v1/vehicles"), fleet, "{not json");

        assertThat(response.getStatus()).isEqualTo(400);
        assertThat(code(response)).isEqualTo("MALFORMED_REQUEST");
    }

    // ---- editing (AC3, AC5, AC6) ----

    @Test
    void editingTypeAndAttributesShowsInGetAndListAndKeepsStateAndOrganization() throws Exception {
        String identifier = unique();
        String id = registerOk(identifier);
        db.allocate(identifier, UUID.fromString(HOSPITAL_DA_RIA));

        MockHttpServletResponse response =
                edit(
                        fleet,
                        id,
                        json(
                                identifier,
                                "CARGO_BIKE",
                                "{\"model\":\"After\",\"colour\":\"blue\"}",
                                ""));

        assertThat(response.getStatus()).as(response.getContentAsString()).isEqualTo(200);
        var stored = db.stored(identifier);
        assertThat(stored.getType()).isEqualTo("CARGO_BIKE");
        assertThat(stored.getAttributes())
                .containsOnly(Map.entry("model", "After"), Map.entry("colour", "blue"));
        assertThat(stored.getState()).isEqualTo("AVAILABLE");
        assertThat(stored.getOrganizationId()).isEqualTo(UUID.fromString(HOSPITAL_DA_RIA));
        assertThat(stored.getVersion()).isGreaterThan(0L);
        MockHttpServletResponse fetched = send(get("/api/v1/vehicles/" + id), fleet, null);
        assertThat((String) JsonPath.read(fetched.getContentAsString(), "$.type"))
                .isEqualTo("CARGO_BIKE");
        List<Map<String, Object>> listed =
                JsonPath.read(
                        send(get("/api/v1/vehicles"), fleet, null).getContentAsString(),
                        "$[?(@.identifier=='" + identifier + "')]");
        assertThat(listed).hasSize(1);
        assertThat(listed.get(0)).containsEntry("type", "CARGO_BIKE");
    }

    @Test
    void invalidEditFailsWithFieldErrorsAndChangesNothing() throws Exception {
        String identifier = unique();
        String id = registerOk(identifier);

        MockHttpServletResponse badType =
                edit(fleet, id, json(identifier, "HOVERBOARD", model("Changed"), ""));
        MockHttpServletResponse noModel =
                edit(fleet, id, json(identifier, "CARGO_BIKE", "{\"colour\":\"red\"}", ""));
        MockHttpServletResponse otherIdentifier =
                edit(fleet, id, json("SOMETHING-ELSE", "CARGO_BIKE", model("Changed"), ""));

        assertThat(badType.getStatus()).isEqualTo(422);
        assertThat((List<String>) JsonPath.read(badType.getContentAsString(), "$.fields[*].field"))
                .contains("type");
        assertThat(noModel.getStatus()).isEqualTo(422);
        assertThat((List<String>) JsonPath.read(noModel.getContentAsString(), "$.fields[*].field"))
                .contains("attributes.model");
        assertThat(otherIdentifier.getStatus()).isEqualTo(422);
        assertThat(
                        (List<String>)
                                JsonPath.read(
                                        otherIdentifier.getContentAsString(), "$.fields[*].field"))
                .contains("identifier");
        var stored = db.stored(identifier);
        assertThat(stored.getType()).isEqualTo("ELECTRIC_BIKE");
        assertThat(stored.getAttributes()).containsOnly(Map.entry("model", "Original"));
        assertThat(stored.getVersion()).isZero();
        assertThat(db.count("SOMETHING-ELSE")).isZero();
    }

    @ParameterizedTest
    @ValueSource(strings = {"RESERVED", "IN_USE", "MAINTENANCE"})
    void attributeEditOfABusyVehicleKeepsItsStateAndOrganizationButItsTypeIsLocked(String state)
            throws Exception {
        String identifier = unique();
        String id = registerOk(identifier);
        db.setState(identifier, state);
        db.allocate(identifier, UUID.fromString(HOSPITAL_DA_RIA));

        // A client-supplied "state" in the body must be ignored: state is not editable through PUT.
        MockHttpServletResponse edited =
                edit(
                        fleet,
                        id,
                        json(
                                identifier,
                                "ELECTRIC_BIKE",
                                model("Edited"),
                                ",\"state\":\"AVAILABLE\",\"organizationId\":null"));
        MockHttpServletResponse retyped =
                edit(fleet, id, json(identifier, "CARGO_BIKE", model("Edited2"), ""));

        assertThat(edited.getStatus()).as(edited.getContentAsString()).isEqualTo(200);
        assertThat((String) JsonPath.read(edited.getContentAsString(), "$.state")).isEqualTo(state);
        assertThat(retyped.getStatus()).isEqualTo(409);
        assertThat(code(retyped)).isEqualTo("VEHICLE_TYPE_LOCKED");
        var stored = db.stored(identifier);
        assertThat(stored.getState()).isEqualTo(state);
        assertThat(stored.getOrganizationId()).isEqualTo(UUID.fromString(HOSPITAL_DA_RIA));
        assertThat(stored.getType()).isEqualTo("ELECTRIC_BIKE");
        assertThat(stored.getAttributes()).containsOnly(Map.entry("model", "Edited"));
    }

    @Test
    void retiredVehicleCannotBeEditedAtAll() throws Exception {
        String identifier = unique();
        String id = registerOk(identifier);
        db.setState(identifier, "RETIRED");

        MockHttpServletResponse response =
                edit(fleet, id, json(identifier, "ELECTRIC_BIKE", model("Edited"), ""));

        assertThat(response.getStatus()).isEqualTo(409);
        assertThat(code(response)).isEqualTo("VEHICLE_NOT_EDITABLE");
        assertThat((String) JsonPath.read(response.getContentAsString(), "$.currentState"))
                .isEqualTo("RETIRED");
        assertThat(db.stored(identifier).getAttributes())
                .containsOnly(Map.entry("model", "Original"));
        assertThat(db.stored(identifier).getState()).isEqualTo("RETIRED");
    }

    @Test
    void editingAnUnknownVehicleIsNotFound() throws Exception {
        MockHttpServletResponse response =
                edit(
                        fleet,
                        UUID.randomUUID().toString(),
                        json("X-1234", "ELECTRIC_BIKE", model("m"), ""));

        assertThat(response.getStatus()).isEqualTo(404);
        assertThat(code(response)).isEqualTo("VEHICLE_NOT_FOUND");
        assertThat(response.getContentType()).startsWith("application/problem+json");
        assertThat((Integer) JsonPath.read(response.getContentAsString(), "$.status"))
                .isEqualTo(404);
        assertThat(send(get("/api/v1/vehicles/not-a-uuid"), fleet, null).getStatus())
                .isEqualTo(404);
    }

    @Test
    void editNeverChangesTheActiveFlagAndStateIsIndependentOfIt() throws Exception {
        String identifier = unique();
        String id = registerOk(identifier);
        db.setActive(identifier, true);

        MockHttpServletResponse response =
                edit(
                        fleet,
                        id,
                        json(identifier, "ELECTRIC_BIKE", model("Edited"), ",\"active\":false"));

        assertThat(response.getStatus()).isEqualTo(200);
        assertThat((Boolean) JsonPath.read(response.getContentAsString(), "$.active")).isTrue();
        assertThat(db.stored(identifier).isActive()).isTrue();
        assertThat(db.stored(identifier).getState()).isEqualTo("AVAILABLE");
    }

    // ---- identifier normalization (PROPOSED H6) ----

    @Test
    void identifierIsUniqueIgnoringCaseAndSurroundingSpaces() throws Exception {
        String identifier = unique();
        registerOk(identifier);

        MockHttpServletResponse lower =
                register(fleet, identifier.toLowerCase(), "CARGO_BIKE", model("Intruder"));
        MockHttpServletResponse padded =
                register(fleet, " " + identifier + " ", "CARGO_BIKE", model("Intruder"));

        assertThat(lower.getStatus()).isEqualTo(409);
        assertThat(code(lower)).isEqualTo("VEHICLE_IDENTIFIER_TAKEN");
        assertThat(padded.getStatus()).isEqualTo(409);
        assertThat(db.count(identifier)).isEqualTo(1);
        assertThat(db.stored(identifier).getAttributes())
                .containsOnly(Map.entry("model", "Original"));
    }

    @Test
    void concurrentRegistrationsDifferingOnlyByCaseCreateExactlyOneVehicle() throws Exception {
        String base = "RACE-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            List<Future<MockHttpServletResponse>> futures = new ArrayList<>();
            for (String identifier : List.of(base, base.toLowerCase())) {
                futures.add(
                        pool.submit(() -> {
                            start.await();
                            return register(fleet, identifier, "ELECTRIC_BIKE", model("Racer"));
                        }));
            }
            start.countDown();
            List<Integer> statuses = new ArrayList<>();
            for (Future<MockHttpServletResponse> future : futures) {
                MockHttpServletResponse response = future.get();
                statuses.add(response.getStatus());
                if (response.getStatus() == 409) {
                    assertThat(code(response)).isEqualTo("VEHICLE_IDENTIFIER_TAKEN");
                }
            }
            assertThat(statuses).containsExactlyInAnyOrder(201, 409);
            assertThat(db.count(base)).isEqualTo(1);
        } finally {
            pool.shutdownNow();
        }
    }

    // ---- optimistic locking ----

    @Test
    void editWithoutVersionIsRejectedOnFieldVersionAndChangesNothing() throws Exception {
        String identifier = unique();
        String id = registerOk(identifier);

        MockHttpServletResponse response =
                editRaw(fleet, id, json(identifier, "ELECTRIC_BIKE", model("NoVersion"), ""));

        assertThat(response.getStatus()).isEqualTo(422);
        assertThat(code(response)).isEqualTo("VALIDATION_FAILED");
        assertThat((List<String>) JsonPath.read(response.getContentAsString(), "$.fields[*].field"))
                .contains("version");
        assertThat(db.stored(identifier).getAttributes())
                .containsOnly(Map.entry("model", "Original"));
        assertThat(db.stored(identifier).getVersion()).isZero();
    }

    @Test
    void editWithAStaleVersionIsRejected() throws Exception {
        String identifier = unique();
        String id = registerOk(identifier);
        assertThat(
                        editRaw(
                                        fleet,
                                        id,
                                        json(
                                                identifier,
                                                "ELECTRIC_BIKE",
                                                model("First"),
                                                ",\"version\":0"))
                                .getStatus())
                .isEqualTo(200);

        MockHttpServletResponse stale =
                edit(
                        fleet,
                        id,
                        json(identifier, "ELECTRIC_BIKE", model("Second"), ",\"version\":0"));

        assertThat(stale.getStatus()).isEqualTo(409);
        assertThat(code(stale)).isEqualTo("VEHICLE_VERSION_CONFLICT");
        assertThat(db.stored(identifier).getAttributes()).containsOnly(Map.entry("model", "First"));
    }

    @Test
    void concurrentEditsWithTheSameVersionHaveExactlyOneWinner() throws Exception {
        String identifier = unique();
        String id = registerOk(identifier);
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            List<Future<MockHttpServletResponse>> futures = new ArrayList<>();
            for (String name : List.of("WinnerA", "WinnerB")) {
                futures.add(
                        pool.submit(() -> {
                            start.await();
                            return edit(
                                    fleet,
                                    id,
                                    json(
                                            identifier,
                                            "ELECTRIC_BIKE",
                                            model(name),
                                            ",\"version\":0"));
                        }));
            }
            start.countDown();
            List<Integer> statuses = new ArrayList<>();
            for (Future<MockHttpServletResponse> future : futures) {
                MockHttpServletResponse response = future.get();
                statuses.add(response.getStatus());
                if (response.getStatus() == 409) {
                    assertThat(code(response)).isEqualTo("VEHICLE_VERSION_CONFLICT");
                }
            }
            assertThat(statuses).containsExactlyInAnyOrder(200, 409);
            assertThat(db.stored(identifier).getVersion()).isEqualTo(1L);
        } finally {
            pool.shutdownNow();
        }
    }

    // ---- authorization (AC7 plus role gates) ----

    @Test
    void onlyAFleetManagerMayRegisterOrEdit() throws Exception {
        String identifier = unique();
        String id = registerOk(identifier);
        String attempted = unique();

        for (String token :
                List.of(
                        TestTokens.employee(),
                        TestTokens.technician(),
                        TestTokens.clientManager())) {
            assertThat(register(token, attempted, "ELECTRIC_BIKE", model("m")).getStatus())
                    .isEqualTo(403);
            MockHttpServletResponse edit =
                    edit(token, id, json(identifier, "ELECTRIC_BIKE", model("Hacked"), ""));
            assertThat(edit.getStatus()).isEqualTo(403);
            assertThat(code(edit)).isEqualTo("ACCESS_DENIED");
        }
        assertThat(register(null, attempted, "ELECTRIC_BIKE", model("m")).getStatus())
                .isEqualTo(401);
        assertThat(
                        edit(null, id, json(identifier, "ELECTRIC_BIKE", model("Hacked"), ""))
                                .getStatus())
                .isEqualTo(401);
        assertThat(db.count(attempted)).isZero();
        assertThat(db.stored(identifier).getAttributes())
                .containsOnly(Map.entry("model", "Original"));
    }

    @Test
    void employeeAndTechnicianCannotReadTheInventory() throws Exception {
        assertThat(send(get("/api/v1/vehicles"), TestTokens.employee(), null).getStatus())
                .isEqualTo(403);
        assertThat(send(get("/api/v1/vehicles"), TestTokens.technician(), null).getStatus())
                .isEqualTo(403);
        assertThat(send(get("/api/v1/vehicles"), null, null).getStatus()).isEqualTo(401);
    }

    @Test
    void clientManagersSeeOnlyVehiclesAllocatedToTheirOwnOrganization() throws Exception {
        String ownedByHospital = unique();
        String ownedByOther = unique();
        String unallocated = unique();
        String hospitalVehicleId = registerOk(ownedByHospital);
        String otherVehicleId = registerOk(ownedByOther);
        registerOk(unallocated);
        db.allocate(ownedByHospital, UUID.fromString(HOSPITAL_DA_RIA));
        db.allocate(ownedByOther, FleetTestConfiguration.OTHER_ORGANIZATION);
        String hospitalManager = TestTokens.clientManager();
        String otherManager = FleetTestConfiguration.otherClientManagerToken();

        // Positive controls first, so the isolation assertions cannot pass vacuously.
        assertThat(listedIdentifiers(fleet)).contains(ownedByHospital, ownedByOther, unallocated);
        assertThat(listedIdentifiers(hospitalManager))
                .contains(ownedByHospital)
                .doesNotContain(ownedByOther, unallocated);
        assertThat(listedIdentifiers(otherManager))
                .contains(ownedByOther)
                .doesNotContain(ownedByHospital, unallocated);

        assertThat(
                        send(get("/api/v1/vehicles/" + hospitalVehicleId), hospitalManager, null)
                                .getStatus())
                .isEqualTo(200);
        MockHttpServletResponse foreign =
                send(get("/api/v1/vehicles/" + otherVehicleId), hospitalManager, null);
        MockHttpServletResponse missing =
                send(get("/api/v1/vehicles/" + UUID.randomUUID()), hospitalManager, null);
        assertThat(foreign.getStatus()).isEqualTo(404);
        // Contract change (RFC 9457): the body now carries `instance`, the requested path, which
        // differs by construction; the rest must match.
        assertThat(withoutInstance(foreign))
                .as("no existence leak: same body as a missing vehicle")
                .isEqualTo(withoutInstance(missing))
                .doesNotContain(ownedByOther);
    }

    @Test
    void clientManagerWithoutLocalMembershipIsForbidden() throws Exception {
        assertThat(
                        send(
                                        get("/api/v1/vehicles"),
                                        FleetTestConfiguration
                                                .clientManagerWithoutMembershipToken(),
                                        null)
                                .getStatus())
                .isEqualTo(403);
    }

    @Test
    void clientManagerWithoutOrganizationIsForbiddenNotUnscoped() throws Exception {
        register(fleet, unique(), "ELECTRIC_BIKE", model("Scope"));
        String token = FleetTestConfiguration.orglessClientManagerToken();
        assertThat(send(get("/api/v1/vehicles"), token, null).getStatus()).isEqualTo(403);
    }

    @Test
    void headRequestsFollowTheSameRoleRuleAsGet() throws Exception {
        String id =
                JsonPath.read(
                        register(fleet, unique(), "ELECTRIC_BIKE", model("Head"))
                                .getContentAsString(),
                        "$.id");
        for (String token : List.of(TestTokens.employee(), TestTokens.technician())) {
            assertThat(send(head("/api/v1/vehicles"), token, null).getStatus()).isEqualTo(403);
            assertThat(send(head("/api/v1/vehicles/" + id), token, null).getStatus())
                    .isEqualTo(403);
            assertThat(send(head("/api/v1/vehicles/" + UUID.randomUUID()), token, null).getStatus())
                    .isEqualTo(403);
        }
        assertThat(send(head("/api/v1/vehicles/" + id), fleet, null).getStatus()).isEqualTo(200);
    }

    // WW-105: a blank hub id in a placement is a missing field, a malformed one an unknown hub.
    @ParameterizedTest
    @ValueSource(strings = {"{}", "{\"hubId\": null}", "{\"hubId\": \"\"}", "{\"hubId\": \"   \"}"})
    void placementWithoutAHubIdIsAFieldError(String body) throws Exception {
        var response =
                send(put("/api/v1/vehicles/" + UUID.randomUUID() + "/current-hub"), fleet, body);
        assertThat(response.getStatus()).isEqualTo(422);
        assertThat((String) JsonPath.read(response.getContentAsString(), "$.fields[0].field"))
                .isEqualTo("hubId");
    }

    @Test
    void placementWithAMalformedHubIdIsNotFound() throws Exception {
        var response =
                send(
                        put("/api/v1/vehicles/" + UUID.randomUUID() + "/current-hub"),
                        fleet,
                        "{\"hubId\": \"not-a-uuid\"}");
        assertThat(response.getStatus()).isEqualTo(404);
        assertThat((String) JsonPath.read(response.getContentAsString(), "$.code"))
                .isEqualTo("HUB_NOT_FOUND");
    }
}
