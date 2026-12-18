package pt.ua.workwheels.maintenance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.head;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import com.jayway.jsonpath.JsonPath;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.support.TransactionTemplate;
import pt.ua.workwheels.fleet.api.FleetApi;
import pt.ua.workwheels.fleet.api.MaintenanceChange;
import pt.ua.workwheels.maintenance.adapter.persistence.TicketEventEntity;
import pt.ua.workwheels.maintenance.adapter.persistence.TicketEventJpaRepository;
import pt.ua.workwheels.maintenance.application.TicketKindEffects;
import pt.ua.workwheels.maintenance.application.TicketWorkService;
import pt.ua.workwheels.maintenance.domain.BlockingSpan;
import pt.ua.workwheels.maintenance.domain.SlaPolicy;
import pt.ua.workwheels.maintenance.domain.Ticket;
import pt.ua.workwheels.maintenance.domain.TicketRepository;
import pt.ua.workwheels.organization.api.TenantContext;
import pt.ua.workwheels.support.FleetTestConfiguration;
import pt.ua.workwheels.support.FleetTestConfiguration.VehicleFixtures;
import pt.ua.workwheels.support.PostgresTestConfiguration;
import pt.ua.workwheels.support.TestJwtConfiguration;
import pt.ua.workwheels.support.TestTokens;
import pt.ua.workwheels.telemetry.api.LatestTelemetryQuery;
import pt.ua.workwheels.telemetry.domain.LatestTelemetryStore;
import pt.ua.workwheels.telemetry.domain.VehicleObservation;

/**
 * WW-35 through the real security filter chain and PostgreSQL: start and resolve (AC1, AC2), the
 * vehicle release of BR18 (two blockers, active fault, inactive and retired vehicles), refusals
 * that leave the history untouched (AC3), retries and concurrent duplicates without a second
 * history row (AC4), the history for technician and operator (AC5), and the race between a
 * resolution and a new blocking ticket (W35-D8). Every assertion reads the HTTP answer or the
 * stored rows, never the code under test.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({PostgresTestConfiguration.class, TestJwtConfiguration.class, FleetTestConfiguration.class})
class TicketResolutionApiIT {
    private static final String MINE = "/api/v1/technician/tickets";

    @Autowired private MockMvc mvc;
    @Autowired private VehicleFixtures vehicles;
    @Autowired private LatestTelemetryStore telemetry;
    @Autowired private TicketEventJpaRepository events;
    @Autowired private TicketRepository ticketRepository;
    @Autowired private FleetApi fleetApi;
    @Autowired private LatestTelemetryQuery latestTelemetry;
    @Autowired private TransactionTemplate transaction;
    @Autowired private JdbcTemplate jdbc;

    private final String fleet = TestTokens.fleetManager(); // ines.duarte
    private final String carlos = TestTokens.technician(); // carlos.mendes
    private final String bruno = TestTokens.token("bruno.sousa", "work-wheels-technician");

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
        String identifier = "RES-" + UUID.randomUUID().toString().substring(0, 8);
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

    private MockHttpServletResponse open(Vehicle vehicle, String category, boolean blocking)
            throws Exception {
        return send(
                post("/api/v1/tickets"),
                fleet,
                "{\"vehicleId\":\""
                        + vehicle.id()
                        + "\",\"kind\":\"REPAIR\",\"priority\":\"P2\",\"blocking\":"
                        + blocking
                        + ",\"faultCategory\":\""
                        + category
                        + "\",\"description\":\"Needs a look\"}");
    }

    /** Opened and assigned as the fleet manager; returns the ticket id. */
    private String assigned(Vehicle vehicle, String category, boolean blocking, String technician)
            throws Exception {
        MockHttpServletResponse opened = open(vehicle, category, blocking);
        assertThat(opened.getStatus()).as(opened.getContentAsString()).isEqualTo(201);
        String id = JsonPath.read(opened.getContentAsString(), "$.id");
        MockHttpServletResponse done =
                send(
                        put("/api/v1/tickets/" + id + "/assignee"),
                        fleet,
                        "{\"technician\":\"" + technician + "\",\"version\":0}");
        assertThat(done.getStatus()).as(done.getContentAsString()).isEqualTo(200);
        return id;
    }

    private MockHttpServletResponse status(String id, String token, String status, long version)
            throws Exception {
        return send(
                put(MINE + "/" + id + "/status"),
                token,
                "{\"status\":\"" + status + "\",\"version\":" + version + "}");
    }

    private long version(MockHttpServletResponse response) throws Exception {
        return ((Number) JsonPath.read(response.getContentAsString(), "$.ticket.version"))
                .longValue();
    }

    /** Assigned (version 1) and started by carlos; returns the version after the start. */
    private long started(String id) throws Exception {
        MockHttpServletResponse response = status(id, carlos, "IN_PROGRESS", 1);
        assertThat(response.getStatus()).as(response.getContentAsString()).isEqualTo(200);
        return version(response);
    }

    private List<TicketEventEntity> rows(String ticketId) {
        return TenantContext.system(
                () -> events.findByTicketIdOrderByTicketVersionAsc(UUID.fromString(ticketId)));
    }

    private String stateOf(Vehicle vehicle) {
        return vehicles.stored(vehicle.identifier()).getState();
    }

    private void reports(Vehicle vehicle, String... faults) {
        TenantContext.system(() ->
                telemetry.upsertIfNewer(
                        UUID.fromString(vehicle.id()),
                        new VehicleObservation(
                                vehicle.identifier(),
                                Instant.now().minusSeconds(2),
                                70,
                                "HUB-AVEIRO",
                                false,
                                List.of(faults)),
                        Instant.now()));
    }

    // --- AC1, AC2 and BR18 ---

    @Test
    void ac1Ac2StartAndResolveRecordTheTechnicianAndTimeAndTheOnlyBlockerReleasesTheVehicle()
            throws Exception {
        Vehicle bike = vehicle();
        String id = assigned(bike, "BRAKES", true, "carlos.mendes");
        assertThat(stateOf(bike))
                .as("precondition: the blocking ticket took it out")
                .isEqualTo("MAINTENANCE");
        Instant before = Instant.now();

        MockHttpServletResponse start = status(id, carlos, "IN_PROGRESS", 1);

        assertThat(start.getStatus()).as(start.getContentAsString()).isEqualTo(200);
        assertThat((String) JsonPath.read(start.getContentAsString(), "$.ticket.status"))
                .isEqualTo("IN_PROGRESS");
        assertThat((String) JsonPath.read(start.getContentAsString(), "$.change.actor"))
                .isEqualTo("carlos.mendes");
        assertThat(stateOf(bike)).isEqualTo("MAINTENANCE");

        MockHttpServletResponse resolve = status(id, carlos, "RESOLVED", version(start));

        assertThat(resolve.getStatus()).as(resolve.getContentAsString()).isEqualTo(200);
        assertThat((String) JsonPath.read(resolve.getContentAsString(), "$.ticket.status"))
                .isEqualTo("RESOLVED");
        assertThat((String) JsonPath.read(resolve.getContentAsString(), "$.vehicleRelease"))
                .isEqualTo("RELEASED");
        assertThat(stateOf(bike)).isEqualTo("AVAILABLE");
        List<TicketEventEntity> rows = rows(id);
        assertThat(rows)
                .extracting(TicketEventEntity::getEventType)
                .containsExactly("OPENED", "ASSIGNED", "IN_PROGRESS", "RESOLVED");
        assertThat(rows)
                .extracting(TicketEventEntity::getActorSubject)
                .containsExactly("ines.duarte", "ines.duarte", "carlos.mendes", "carlos.mendes");
        assertThat(rows.get(2).getOccurredAt()).isAfterOrEqualTo(before.minusSeconds(1));
        assertThat(rows.get(3).getOccurredAt()).isAfterOrEqualTo(rows.get(2).getOccurredAt());
    }

    /**
     * Shared contract with WW-34 (PR #105 review): the list is outstanding work, so a resolved
     * ticket leaves it, but its detail stays readable by its assigned technician and by nobody
     * else.
     */
    @Test
    void aResolvedTicketLeavesTheListButItsDetailStaysVisibleToItsTechnicianOnly()
            throws Exception {
        Vehicle bike = vehicle();
        String id = assigned(bike, "MOTOR", true, "carlos.mendes");
        MockHttpServletResponse resolve = status(id, carlos, "RESOLVED", started(id));
        assertThat(resolve.getStatus()).as(resolve.getContentAsString()).isEqualTo(200);

        String list = send(get(MINE), carlos, null).getContentAsString();
        List<String> listed = JsonPath.read(list, "$[*].id");
        assertThat(listed).doesNotContain(id);

        MockHttpServletResponse detail = send(get(MINE + "/" + id), carlos, null);
        assertThat(detail.getStatus()).as(detail.getContentAsString()).isEqualTo(200);
        assertThat((String) JsonPath.read(detail.getContentAsString(), "$.status"))
                .isEqualTo("RESOLVED");

        assertThat(send(get(MINE + "/" + id), bruno, null).getStatus()).isEqualTo(404);
    }

    @Test
    void br18FixtureTwoBlockersResolvingOneKeepsTheVehicleInMaintenance() throws Exception {
        Vehicle bike = vehicle();
        String brakes = assigned(bike, "BRAKES", true, "carlos.mendes");
        String motor = assigned(bike, "MOTOR", true, "carlos.mendes");

        MockHttpServletResponse first = status(brakes, carlos, "RESOLVED", started(brakes));

        assertThat(first.getStatus()).isEqualTo(200);
        assertThat((String) JsonPath.read(first.getContentAsString(), "$.vehicleRelease"))
                .isEqualTo("KEPT_BY_TICKET");
        assertThat(stateOf(bike)).isEqualTo("MAINTENANCE");

        MockHttpServletResponse second = status(motor, carlos, "RESOLVED", started(motor));

        assertThat((String) JsonPath.read(second.getContentAsString(), "$.vehicleRelease"))
                .isEqualTo("RELEASED");
        assertThat(stateOf(bike)).isEqualTo("AVAILABLE");
    }

    @Test
    void br18AnActiveBlockingFaultKeepsTheVehicleInMaintenance() throws Exception {
        Vehicle bike = vehicle();
        String id = assigned(bike, "BRAKES", true, "carlos.mendes");
        reports(bike, "E10");

        MockHttpServletResponse resolve = status(id, carlos, "RESOLVED", started(id));

        assertThat(resolve.getStatus()).isEqualTo(200);
        assertThat((String) JsonPath.read(resolve.getContentAsString(), "$.vehicleRelease"))
                .isEqualTo("KEPT_BY_FAULT");
        assertThat(stateOf(bike)).isEqualTo("MAINTENANCE");
    }

    @Test
    void br18AnInactiveVehicleIsReleasedButStaysInactive() throws Exception {
        Vehicle bike = vehicle();
        vehicles.setActive(bike.identifier(), false);
        String id = assigned(bike, "BRAKES", true, "carlos.mendes");

        MockHttpServletResponse resolve = status(id, carlos, "RESOLVED", started(id));

        assertThat((Boolean) JsonPath.read(resolve.getContentAsString(), "$.vehicleActive"))
                .isFalse();
        assertThat(stateOf(bike)).isEqualTo("AVAILABLE");
        assertThat(vehicles.stored(bike.identifier()).isActive()).isFalse();
    }

    @Test
    void br18ARetiredVehicleStaysRetired() throws Exception {
        Vehicle bike = vehicle();
        String id = assigned(bike, "BRAKES", true, "carlos.mendes");
        long version = started(id);
        vehicles.setState(bike.identifier(), "RETIRED");

        MockHttpServletResponse resolve = status(id, carlos, "RESOLVED", version);

        assertThat(resolve.getStatus()).isEqualTo(200);
        assertThat((String) JsonPath.read(resolve.getContentAsString(), "$.vehicleRelease"))
                .isEqualTo("NOT_IN_MAINTENANCE");
        assertThat(stateOf(bike)).isEqualTo("RETIRED");
    }

    // --- AC3: refusals ---

    @Test
    void ac3InvalidTransitionsAre409WithAStableCodeAndLeaveTheHistoryUntouched() throws Exception {
        Vehicle bike = vehicle();
        String id = assigned(bike, "BRAKES", true, "carlos.mendes");
        int before = rows(id).size();

        MockHttpServletResponse early = status(id, carlos, "RESOLVED", 1);

        assertThat(early.getStatus()).isEqualTo(409);
        assertThat((String) JsonPath.read(early.getContentAsString(), "$.code"))
                .isEqualTo("TICKET_TRANSITION_INVALID");
        assertThat((String) JsonPath.read(early.getContentAsString(), "$.currentStatus"))
                .isEqualTo("ASSIGNED");

        long done = version(status(id, carlos, "RESOLVED", started(id)));
        int after = rows(id).size();
        MockHttpServletResponse restart = status(id, carlos, "IN_PROGRESS", done);
        assertThat(restart.getStatus()).isEqualTo(409);
        assertThat((String) JsonPath.read(restart.getContentAsString(), "$.code"))
                .isEqualTo("TICKET_TRANSITION_INVALID");
        assertThat(rows(id)).hasSize(after);
        assertThat(after).isEqualTo(before + 2);
    }

    @Test
    void ac3AnotherTechniciansUnassignedOrUnknownTicketIsTheSame404AndNothingChanges()
            throws Exception {
        Vehicle bike = vehicle();
        String brunos = assigned(bike, "BRAKES", true, "bruno.sousa");
        MockHttpServletResponse opened = open(vehicle(), "MOTOR", true);
        String unassigned = JsonPath.read(opened.getContentAsString(), "$.id");

        List<MockHttpServletResponse> answers = new ArrayList<>();
        answers.add(status(brunos, carlos, "IN_PROGRESS", 1));
        answers.add(status(unassigned, carlos, "IN_PROGRESS", 0));
        answers.add(status(UUID.randomUUID().toString(), carlos, "IN_PROGRESS", 0));
        answers.add(status("not-a-uuid", carlos, "IN_PROGRESS", 0));
        answers.add(send(get(MINE + "/" + brunos + "/history"), carlos, null));

        for (MockHttpServletResponse answer : answers) {
            assertThat(answer.getStatus()).as(answer.getContentAsString()).isEqualTo(404);
            assertThat((String) JsonPath.read(answer.getContentAsString(), "$.code"))
                    .isEqualTo("TICKET_NOT_FOUND");
            assertThat(answer.getContentAsString()).doesNotContain("bruno");
        }
        assertThat(rows(brunos))
                .extracting(TicketEventEntity::getEventType)
                .containsExactly("OPENED", "ASSIGNED");
        assertThat(stateOf(bike)).isEqualTo("MAINTENANCE");
    }

    @Test
    void ac3OnlyATechnicianMayChangeTheStatusAndTheBodyIsValidated() throws Exception {
        String id = assigned(vehicle(), "BRAKES", true, "carlos.mendes");
        String body = "{\"status\":\"IN_PROGRESS\",\"version\":1}";
        for (String token :
                List.of(
                        fleet,
                        TestTokens.employee(),
                        TestTokens.clientManager(),
                        TestTokens.admin())) {
            assertThat(send(put(MINE + "/" + id + "/status"), token, body).getStatus())
                    .isEqualTo(403);
        }
        assertThat(send(put(MINE + "/" + id + "/status"), null, body).getStatus()).isEqualTo(401);
        MockHttpServletResponse noVersion =
                send(put(MINE + "/" + id + "/status"), carlos, "{\"status\":\"IN_PROGRESS\"}");
        assertThat(noVersion.getStatus()).isEqualTo(422);
        MockHttpServletResponse badStatus = status(id, carlos, "OPEN", 1);
        assertThat(badStatus.getStatus()).isEqualTo(422);
        assertThat((String) JsonPath.read(badStatus.getContentAsString(), "$.code"))
                .isEqualTo("VALIDATION_FAILED");
        assertThat(rows(id)).hasSize(2);
    }

    @Test
    void reviewL7ANegativeVersionIsInvalidInputNotAConflictNorARepeat() throws Exception {
        String id = assigned(vehicle(), "BRAKES", true, "carlos.mendes");
        started(id);

        MockHttpServletResponse change = status(id, carlos, "RESOLVED", -1);
        MockHttpServletResponse repeat = status(id, carlos, "IN_PROGRESS", -1);

        for (MockHttpServletResponse negative : List.of(change, repeat)) {
            assertThat(negative.getStatus()).as(negative.getContentAsString()).isEqualTo(422);
            assertThat((String) JsonPath.read(negative.getContentAsString(), "$.code"))
                    .isEqualTo("VALIDATION_FAILED");
        }
        assertThat(rows(id)).hasSize(3);
    }

    @Test
    void reviewL7ARetriedResolveStillSaysWhatHappenedToTheVehicle() throws Exception {
        Vehicle bike = vehicle();
        String id = assigned(bike, "BRAKES", true, "carlos.mendes");
        long afterStart = started(id);
        assertThat(status(id, carlos, "RESOLVED", afterStart).getStatus()).isEqualTo(200);

        MockHttpServletResponse retry = status(id, carlos, "RESOLVED", afterStart);

        assertThat(retry.getStatus()).isEqualTo(200);
        assertThat((Object) JsonPath.read(retry.getContentAsString(), "$.change")).isNull();
        assertThat((String) JsonPath.read(retry.getContentAsString(), "$.vehicleRelease"))
                .isEqualTo("RELEASED");
        assertThat(stateOf(bike)).isEqualTo("AVAILABLE");
    }

    /**
     * Review finding L6: the status change, its history row and the release are one transaction. A
     * fleet that releases the vehicle and then fails must leave the ticket, the history and the
     * vehicle exactly as they were.
     */
    @Test
    void w35D8AFailureDuringTheReleaseRollsBackTheTicketTheHistoryRowAndTheVehicle()
            throws Exception {
        Vehicle bike = vehicle();
        String id = assigned(bike, "BRAKES", true, "carlos.mendes");
        long afterStart = started(id);
        FleetApi releasesThenFails =
                (FleetApi)
                        java.lang.reflect.Proxy.newProxyInstance(
                                FleetApi.class.getClassLoader(),
                                new Class<?>[] {FleetApi.class},
                                (proxy, method, args) -> {
                                    Object result;
                                    try {
                                        result = method.invoke(fleetApi, args);
                                    } catch (java.lang.reflect.InvocationTargetException e) {
                                        throw e.getCause();
                                    }
                                    if (method.getName().equals("releaseFromMaintenance")) {
                                        throw new IllegalStateException(
                                                "fleet failed after the release (test)");
                                    }
                                    return result;
                                });
        TicketWorkService failing =
                new TicketWorkService(
                        ticketRepository,
                        releasesThenFails,
                        latestTelemetry,
                        java.time.Clock.systemUTC(),
                        java.time.Duration.ofSeconds(50),
                        TicketKindEffects.NONE);

        org.assertj.core.api.Assertions.assertThatThrownBy(() ->
                        TenantContext.system(() ->
                                failing.changeStatus(
                                        UUID.fromString(id),
                                        "carlos.mendes",
                                        "RESOLVED",
                                        afterStart)))
                .hasMessageContaining("fleet failed after the release");

        assertThat(stateOf(bike)).as("the release is rolled back").isEqualTo("MAINTENANCE");
        assertThat(rows(id))
                .extracting(TicketEventEntity::getEventType)
                .as("no RESOLVED row")
                .containsExactly("OPENED", "ASSIGNED", "IN_PROGRESS");
        MockHttpServletResponse detail = send(get(MINE + "/" + id), carlos, null);
        assertThat((String) JsonPath.read(detail.getContentAsString(), "$.status"))
                .isEqualTo("IN_PROGRESS");
        assertThat(((Number) JsonPath.read(detail.getContentAsString(), "$.version")).longValue())
                .isEqualTo(afterStart);
    }

    @Test
    void ac3AStaleVersionIsAConflictWithTheStoredVersion() throws Exception {
        String id = assigned(vehicle(), "BRAKES", true, "carlos.mendes");

        MockHttpServletResponse stale = status(id, carlos, "IN_PROGRESS", 0);

        assertThat(stale.getStatus()).isEqualTo(409);
        assertThat((String) JsonPath.read(stale.getContentAsString(), "$.code"))
                .isEqualTo("TICKET_VERSION_CONFLICT");
        assertThat((Integer) JsonPath.read(stale.getContentAsString(), "$.currentVersion"))
                .isEqualTo(1);
        assertThat(rows(id)).hasSize(2);
    }

    // --- AC4: retries ---

    @Test
    void ac4ARetriedRequestIs200WithTheCurrentTicketAndNoSecondHistoryRow() throws Exception {
        String id = assigned(vehicle(), "BRAKES", true, "carlos.mendes");
        long afterStart = started(id);

        MockHttpServletResponse retry = status(id, carlos, "IN_PROGRESS", 1);

        assertThat(retry.getStatus()).isEqualTo(200);
        assertThat((String) JsonPath.read(retry.getContentAsString(), "$.ticket.status"))
                .isEqualTo("IN_PROGRESS");
        assertThat((Object) JsonPath.read(retry.getContentAsString(), "$.change")).isNull();
        assertThat(version(retry)).isEqualTo(afterStart);
        assertThat(rows(id)).hasSize(3);
    }

    @Test
    void ac4IdenticalResolutionsSentAtOnceAllAnswer200AndLeaveOneRow() throws Exception {
        Vehicle bike = vehicle();
        String id = assigned(bike, "BRAKES", true, "carlos.mendes");
        long version = started(id);
        int requests = 6;
        ExecutorService pool = Executors.newFixedThreadPool(requests);
        CountDownLatch go = new CountDownLatch(1);
        List<Future<Integer>> answers = new ArrayList<>();
        for (int i = 0; i < requests; i++) {
            answers.add(
                    pool.submit(() -> {
                        go.await();
                        return status(id, carlos, "RESOLVED", version).getStatus();
                    }));
        }
        go.countDown();
        for (Future<Integer> answer : answers) {
            assertThat(answer.get(30, TimeUnit.SECONDS)).isEqualTo(200);
        }
        pool.shutdown();

        assertThat(rows(id))
                .extracting(TicketEventEntity::getEventType)
                .containsExactly("OPENED", "ASSIGNED", "IN_PROGRESS", "RESOLVED");
        assertThat(stateOf(bike)).isEqualTo("AVAILABLE");
    }

    // --- W35-D8: a new blocker while the last one is resolved ---

    @Test
    void w35D8ABlockingTicketOpenedWhileTheLastBlockerIsResolvedAlwaysEndsInMaintenance()
            throws Exception {
        int rounds = 12;
        ExecutorService pool = Executors.newFixedThreadPool(2);
        for (int round = 0; round < rounds; round++) {
            Vehicle bike = vehicle();
            String id = assigned(bike, "BRAKES", true, "carlos.mendes");
            long version = started(id);
            CountDownLatch go = new CountDownLatch(1);
            Future<MockHttpServletResponse> resolving =
                    pool.submit(() -> {
                        go.await();
                        return status(id, carlos, "RESOLVED", version);
                    });
            Future<MockHttpServletResponse> opening =
                    pool.submit(() -> {
                        go.await();
                        return open(bike, "MOTOR", true);
                    });
            go.countDown();
            assertThat(resolving.get(30, TimeUnit.SECONDS).getStatus()).isEqualTo(200);
            assertThat(opening.get(30, TimeUnit.SECONDS).getStatus()).isEqualTo(201);

            assertThat(stateOf(bike))
                    .as("round %d: an unresolved blocking ticket exists, so no release", round)
                    .isEqualTo("MAINTENANCE");
        }
        pool.shutdown();
    }

    // --- W35-D8 (PO, 2026-12-14): a blocking fault reported while the last blocker is resolved ---

    /**
     * Forces the interleaving the PO ruled out: telemetry has stored a blocking fault and called
     * the fleet block, but not committed, when the technician resolves the last blocker. The
     * release must wait for the vehicle row and then see the fault. Before the fix the release read
     * the uncommitted state (no fault), and telemetry's block found the vehicle still in
     * maintenance and did nothing, so the vehicle ended AVAILABLE with a blocking fault.
     */
    @Test
    void w35D8AFaultCommittedDuringTheReleaseKeepsTheVehicleInMaintenance() throws Exception {
        Vehicle bike = vehicle();
        String id = assigned(bike, "MOTOR", true, "carlos.mendes");
        long version = started(id);
        UUID vehicleId = UUID.fromString(bike.id());
        Long vehicleVersion = vehicles.stored(bike.identifier()).getVersion();
        CountDownLatch telemetryHoldsTheFault = new CountDownLatch(1);
        CountDownLatch commitTelemetry = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<?> ingestion =
                    pool.submit(() ->
                            TenantContext.system(() ->
                                    transaction.execute(status -> {
                                        telemetry.upsertIfNewer(
                                                vehicleId,
                                                new VehicleObservation(
                                                        bike.identifier(),
                                                        Instant.now().minusSeconds(1),
                                                        70,
                                                        "HUB-AVEIRO",
                                                        false,
                                                        List.of("E10")),
                                                Instant.now());
                                        fleetApi.markUnderMaintenanceUnlessInUse(
                                                vehicleId, new MaintenanceChange(null, null));
                                        telemetryHoldsTheFault.countDown();
                                        await(commitTelemetry);
                                        return null;
                                    })));
            assertThat(telemetryHoldsTheFault.await(30, TimeUnit.SECONDS)).isTrue();
            Future<MockHttpServletResponse> resolving =
                    pool.submit(() -> status(id, carlos, "RESOLVED", version));
            waitUntilBlockedOrDone(resolving);
            commitTelemetry.countDown();
            ingestion.get(30, TimeUnit.SECONDS);
            MockHttpServletResponse resolved = resolving.get(30, TimeUnit.SECONDS);

            assertThat(resolved.getStatus()).as(resolved.getContentAsString()).isEqualTo(200);
            assertThat(stateOf(bike))
                    .as("a blocking fault is reported, so the vehicle must not be available")
                    .isEqualTo("MAINTENANCE");
            assertThat(vehicles.stored(bike.identifier()).getVersion())
                    .as("never released, even for a moment (a post-commit re-check would hide it)")
                    .isEqualTo(vehicleVersion);
            assertThat((String) JsonPath.read(resolved.getContentAsString(), "$.vehicleRelease"))
                    .isEqualTo("KEPT_BY_FAULT");
        } finally {
            commitTelemetry.countDown();
            pool.shutdownNow();
        }
    }

    // --- WW-240 (F-01 of EXP-I5-MAINT-01): the ticket in the answer is shown as the list does ---

    @Test
    void ww240TheTicketInAStatusChangeAnswerCarriesTheVehicleIdentifierAndTimeLeft()
            throws Exception {
        Vehicle bike = vehicle();
        String id = assigned(bike, "BRAKES", true, "carlos.mendes");

        MockHttpServletResponse start = status(id, carlos, "IN_PROGRESS", 1);

        assertThat(start.getStatus()).as(start.getContentAsString()).isEqualTo(200);
        String body = start.getContentAsString();
        assertThat((String) JsonPath.read(body, "$.ticket.vehicleIdentifier"))
                .isEqualTo(bike.identifier());
        assertThat(((Number) JsonPath.read(body, "$.ticket.timeLeftSeconds")).longValue())
                .as("a P2 ticket: 24 h window, just opened")
                .isBetween(86_000L, 86_400L);
        assertThat((Boolean) JsonPath.read(body, "$.ticket.nearDeadline"))
                .as("the highlight applies to unassigned tickets only")
                .isFalse();

        MockHttpServletResponse resolve = status(id, carlos, "RESOLVED", version(start));

        assertThat(resolve.getStatus()).as(resolve.getContentAsString()).isEqualTo(200);
        assertThat(
                        (String)
                                JsonPath.read(
                                        resolve.getContentAsString(), "$.ticket.vehicleIdentifier"))
                .isEqualTo(bike.identifier());
        assertThat((Object) JsonPath.read(resolve.getContentAsString(), "$.ticket.timeLeftSeconds"))
                .isNotNull();
    }

    private static void await(CountDownLatch latch) {
        try {
            if (!latch.await(30, TimeUnit.SECONDS)) {
                throw new IllegalStateException("timed out");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    /** Until another backend waits on a lock, or the request has finished (then the test fails). */
    private void waitUntilBlockedOrDone(Future<?> request) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (!request.isDone() && System.nanoTime() < deadline) {
            Integer waiting =
                    jdbc.queryForObject(
                            "select count(*) from pg_stat_activity where wait_event_type = 'Lock'"
                                    + " and datname = current_database()",
                            Integer.class);
            if (waiting != null && waiting > 0) {
                return;
            }
            Thread.sleep(20);
        }
    }

    // --- W35-D6 (PO, 2026-12-14): a telemetry fault needs a fresh, clean reading to release ---

    private record Started(String id, long version) {}

    /**
     * A blocking ticket opened by telemetry, the vehicle blocked, assigned to and started by
     * carlos.
     */
    private Started telemetryTicketStarted(Vehicle bike) throws Exception {
        UUID vehicleId = UUID.fromString(bike.id());
        Ticket ticket =
                TenantContext.system(() -> {
                    Ticket stored =
                            ticketRepository.insert(
                                    Ticket.open(
                                            vehicleId,
                                            null,
                                            "REPAIR",
                                            "P1",
                                            true,
                                            "BRAKES",
                                            "Telemetry reported E10",
                                            BlockingSpan.TELEMETRY_ACTOR,
                                            Instant.now(),
                                            SlaPolicy.defaults()));
                    fleetApi.markUnderMaintenance(vehicleId);
                    return stored;
                });
        String id = ticket.id().toString();
        MockHttpServletResponse done =
                send(
                        put("/api/v1/tickets/" + id + "/assignee"),
                        fleet,
                        "{\"technician\":\"carlos.mendes\",\"version\":0}");
        assertThat(done.getStatus()).as(done.getContentAsString()).isEqualTo(200);
        return new Started(id, started(id));
    }

    @Test
    void w35D6ATelemetryTicketWithoutAReadingIsResolvedButTheVehicleAwaitsOne() throws Exception {
        Vehicle bike = vehicle();
        Started ticket = telemetryTicketStarted(bike);

        MockHttpServletResponse resolved =
                status(ticket.id(), carlos, "RESOLVED", ticket.version());

        assertThat(resolved.getStatus()).as(resolved.getContentAsString()).isEqualTo(200);
        assertThat((String) JsonPath.read(resolved.getContentAsString(), "$.vehicleRelease"))
                .isEqualTo("KEPT_AWAITING_READING");
        assertThat(stateOf(bike)).isEqualTo("MAINTENANCE");
    }

    @Test
    void w35D6ATelemetryTicketWithAFreshCleanReadingReleasesTheVehicle() throws Exception {
        Vehicle bike = vehicle();
        Started ticket = telemetryTicketStarted(bike);
        reports(bike); // fresh, no fault codes

        MockHttpServletResponse resolved =
                status(ticket.id(), carlos, "RESOLVED", ticket.version());

        assertThat((String) JsonPath.read(resolved.getContentAsString(), "$.vehicleRelease"))
                .isEqualTo("RELEASED");
        assertThat(stateOf(bike)).isEqualTo("AVAILABLE");
    }

    // --- AC5: history ---

    @Test
    void ac5TheTechnicianAndTheOperatorSeeEveryChangeWithTimeAndUser() throws Exception {
        String id = assigned(vehicle(), "BRAKES", true, "carlos.mendes");
        status(id, carlos, "RESOLVED", started(id));

        for (String path :
                List.of(MINE + "/" + id + "/history", "/api/v1/tickets/" + id + "/history")) {
            MockHttpServletResponse history =
                    send(get(path), path.startsWith(MINE) ? carlos : fleet, null);

            assertThat(history.getStatus()).as(path).isEqualTo(200);
            String json = history.getContentAsString();
            assertThat((List<String>) JsonPath.read(json, "$[*].type"))
                    .containsExactly("OPENED", "ASSIGNED", "IN_PROGRESS", "RESOLVED");
            assertThat((List<String>) JsonPath.read(json, "$[*].actor"))
                    .containsExactly(
                            "ines.duarte", "ines.duarte", "carlos.mendes", "carlos.mendes");
            assertThat((List<String>) JsonPath.read(json, "$[*].occurredAt"))
                    .allMatch(t -> !t.isBlank());
            assertThat((String) JsonPath.read(json, "$[2].actorName")).isEqualTo("Carlos Mendes");
            assertThat((String) JsonPath.read(json, "$[1].assignee")).isEqualTo("carlos.mendes");
            assertThat((String) JsonPath.read(json, "$[3].fromStatus")).isEqualTo("IN_PROGRESS");
        }
        assertThat(send(head(MINE + "/" + id + "/history"), carlos, null).getStatus())
                .isEqualTo(200);
        assertThat(send(head("/api/v1/tickets/" + id + "/history"), fleet, null).getStatus())
                .isEqualTo(200);
        assertThat(send(get("/api/v1/tickets/" + id + "/history"), carlos, null).getStatus())
                .isEqualTo(403);
        assertThat(send(get(MINE + "/" + id + "/history"), fleet, null).getStatus()).isEqualTo(403);
        assertThat(
                        send(get("/api/v1/tickets/" + UUID.randomUUID() + "/history"), fleet, null)
                                .getStatus())
                .isEqualTo(404);
    }

    @Test
    void ac5AnEscalationAndAReassignmentAreChangesInTheHistoryToo() throws Exception {
        Vehicle bike = vehicle();
        String id = assigned(bike, "MOTOR", false, "bruno.sousa");
        MockHttpServletResponse raised =
                send(
                        post("/api/v1/tickets"),
                        fleet,
                        "{\"vehicleId\":\""
                                + bike.id()
                                + "\",\"kind\":\"REPAIR\",\"priority\":\"P1\",\"blocking\":true,"
                                + "\"faultCategory\":\"MOTOR\",\"description\":\"Worse\"}");
        assertThat((String) JsonPath.read(raised.getContentAsString(), "$.outcome"))
                .isEqualTo("ESCALATED");
        long version =
                ((Number) JsonPath.read(raised.getContentAsString(), "$.version")).longValue();
        assertThat(
                        send(
                                        put("/api/v1/tickets/" + id + "/assignee"),
                                        fleet,
                                        "{\"technician\":\"carlos.mendes\",\"version\":"
                                                + version
                                                + "}")
                                .getStatus())
                .isEqualTo(200);

        String json = send(get(MINE + "/" + id + "/history"), carlos, null).getContentAsString();

        assertThat((List<String>) JsonPath.read(json, "$[*].type"))
                .containsExactly("OPENED", "ASSIGNED", "ESCALATED", "ASSIGNED");
        assertThat((String) JsonPath.read(json, "$[2].priority")).isEqualTo("P1");
        assertThat((Boolean) JsonPath.read(json, "$[2].blocking")).isTrue();
        assertThat((String) JsonPath.read(json, "$[3].assignee")).isEqualTo("carlos.mendes");
        assertThat(send(get(MINE + "/" + id + "/history"), bruno, null).getStatus())
                .as("the previous technician no longer sees it")
                .isEqualTo(404);
    }
}
