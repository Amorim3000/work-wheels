package pt.ua.workwheels.maintenance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.transaction.support.TransactionTemplate;
import pt.ua.workwheels.support.FleetTestConfiguration;
import pt.ua.workwheels.support.LifecycleITSupport;
import pt.ua.workwheels.support.PostgresTestConfiguration;
import pt.ua.workwheels.support.TestJwtConfiguration;

/**
 * WW-33 races on real PostgreSQL, each made deterministic: another transaction holds the contended
 * row, the requests are seen waiting for it in the order given, and only then does it commit. Trips
 * do not exist yet, so a trip start is simulated by the row update WW-87 will make.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({PostgresTestConfiguration.class, TestJwtConfiguration.class, FleetTestConfiguration.class})
class RelocationConcurrencyIT extends LifecycleITSupport {
    @Autowired private JdbcClient client;
    @Autowired private TransactionTemplate template;

    private RelocationFixture f;

    @BeforeEach
    void twoHubs() {
        f = new RelocationFixture(mvc, client, template);
    }

    private void hold(String table, UUID id) {
        holder.queryForList("SELECT id FROM " + table + " WHERE id = ? FOR UPDATE", id);
    }

    private Call starting(String ticket) {
        return () ->
                send(
                        put(RelocationFixture.MINE + "/" + ticket + "/status"),
                        f.carlos,
                        "{\"status\":\"IN_PROGRESS\",\"version\":1}");
    }

    private Call arriving(String ticket) {
        return () ->
                send(
                        put(RelocationFixture.MINE + "/" + ticket + "/status"),
                        f.carlos,
                        "{\"status\":\"RESOLVED\",\"version\":2}");
    }

    private Call creating(UUID vehicle, UUID destination) {
        return () ->
                send(
                        post(RelocationFixture.RELOCATIONS),
                        fleet,
                        RelocationFixture.body(vehicle, f.north, destination));
    }

    private Call placing(UUID vehicle, UUID hub) {
        return () ->
                send(
                        put("/api/v1/vehicles/" + vehicle + "/current-hub"),
                        fleet,
                        "{\"hubId\":\"" + hub + "\"}");
    }

    private static List<Integer> statuses(List<MockHttpServletResponse> responses) {
        return responses.stream().map(MockHttpServletResponse::getStatus).toList();
    }

    private static String code(MockHttpServletResponse response) throws Exception {
        return read(response, "$.code");
    }

    @Test
    void twoArrivalsForTheLastPlaceLeaveExactlyOneInTransit() throws Exception {
        UUID first = f.parked();
        UUID second = f.parked();
        String a = f.inTransit(first);
        String b = f.inTransit(second);
        f.fx.setRule(f.south, 1);

        List<MockHttpServletResponse> responses =
                whileHolding(() -> hold("hub", f.south), List.of(arriving(a), arriving(b)));

        assertThat(statuses(responses)).containsExactlyInAnyOrder(200, 409);
        assertThat(code(responses.stream().filter(r -> r.getStatus() == 409).findFirst().get()))
                .isEqualTo("HUB_FULL");
        assertThat(f.fx.occupancy(f.south)).isEqualTo(1);
        assertThat(List.of(f.row(first), f.row(second)))
                .filteredOn(r -> f.south.equals(r.transit()))
                .hasSize(1);
        assertThat(List.of(f.ticketStatus(a), f.ticketStatus(b)))
                .containsExactlyInAnyOrder("RESOLVED", "IN_PROGRESS");
        f.fx.assertInvariants(f.org);
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void anArrivalAndAVehicleReturningToTheLastPlaceNeverOverfill(boolean arrivalFirst)
            throws Exception {
        UUID bike = f.parked();
        String ticket = f.inTransit(bike);
        f.fx.setRule(f.south, 1);
        UUID returning = f.fx.vehicle(f.org, "AVAILABLE", true, null);
        List<Call> calls =
                arrivalFirst
                        ? List.of(arriving(ticket), placing(returning, f.south))
                        : List.of(placing(returning, f.south), arriving(ticket));

        List<MockHttpServletResponse> responses = whileHolding(() -> hold("hub", f.south), calls);

        assertThat(statuses(responses)).containsExactly(200, 409);
        assertThat(code(responses.get(1))).isEqualTo("HUB_FULL");
        assertThat(f.fx.occupancy(f.south)).isEqualTo(1);
        assertThat(f.row(bike).transit()).isEqualTo(arrivalFirst ? null : f.south);
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void anArrivalAndACapacityReductionSerializeOnTheHub(boolean arrivalFirst) throws Exception {
        f.fx.vehicle(f.org, "AVAILABLE", true, f.south);
        UUID bike = f.parked();
        String ticket = f.inTransit(bike);
        Call reduce =
                () ->
                        send(
                                put("/api/v1/hubs/" + f.south + "/capacity"),
                                fleet,
                                "{\"physicalCapacity\":1,\"version\":0}");
        List<Call> calls =
                arrivalFirst
                        ? List.of(arriving(ticket), reduce)
                        : List.of(reduce, arriving(ticket));

        List<MockHttpServletResponse> responses = whileHolding(() -> hold("hub", f.south), calls);

        assertThat(statuses(responses)).containsExactly(200, 409);
        assertThat(code(responses.get(1)))
                .isEqualTo(arrivalFirst ? "HUB_CAPACITY_BELOW_OCCUPANCY" : "HUB_FULL");
        assertThat(f.fx.occupancy(f.south)).isEqualTo(arrivalFirst ? 2 : 1);
        assertThat(f.fx.physical(f.south)).isEqualTo(arrivalFirst ? 10 : 1);
        f.fx.assertInvariants(f.org);
    }

    @Test
    void aStartWaitsForATripBeingStartedAndIsThenRefused() throws Exception {
        UUID bike = f.parked();
        String ticket = f.assigned(bike);

        MockHttpServletResponse start =
                whileHolding(
                        () ->
                                holder.update(
                                        "UPDATE vehicle SET state = 'IN_USE', current_hub_id = NULL WHERE id = ?",
                                        bike),
                        starting(ticket));

        assertThat(start.getStatus()).as(start.getContentAsString()).isEqualTo(409);
        assertThat(code(start)).isEqualTo("VEHICLE_IN_TRIP");
        assertThat(f.row(bike).transit()).isNull();
        assertThat(f.history(ticket)).containsExactly("OPENED", "ASSIGNED");
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void aStartAndABlockingTicketSerializeOnTheVehicle(boolean startFirst) throws Exception {
        UUID bike = f.parked();
        String ticket = f.assigned(bike);
        Call fault = () -> openBlockingTicket(bike);
        List<Call> calls =
                startFirst ? List.of(starting(ticket), fault) : List.of(fault, starting(ticket));

        List<MockHttpServletResponse> responses = whileHolding(() -> hold("vehicle", bike), calls);

        assertThat(f.row(bike).state()).isEqualTo("MAINTENANCE");
        if (startFirst) {
            assertThat(statuses(responses)).containsExactly(200, 201);
            assertThat(f.row(bike).transit()).isEqualTo(f.south);
        } else {
            assertThat(statuses(responses)).containsExactly(201, 409);
            assertThat(code(responses.get(1))).isEqualTo("VEHICLE_NOT_RELOCATABLE");
            assertThat(f.row(bike).hub()).isEqualTo(f.north);
            assertThat(f.ticketStatus(ticket)).isEqualTo("ASSIGNED");
        }
    }

    @Test
    void identicalCreationsSentAtOnceLeaveOneRelocation() throws Exception {
        UUID bike = f.parked();

        List<MockHttpServletResponse> responses =
                whileHolding(
                        () -> hold("vehicle", bike),
                        List.of(
                                creating(bike, f.south),
                                creating(bike, f.south),
                                creating(bike, f.south),
                                creating(bike, f.south)));

        assertThat(statuses(responses)).containsExactly(201, 200, 200, 200);
        assertThat(f.tickets(bike)).isEqualTo(1);
        assertThat(f.routes(bike)).isEqualTo(1);
    }

    @Test
    void incompatibleCreationsSentAtOnceKeepTheFirstRoute() throws Exception {
        UUID bike = f.parked();
        UUID east = f.fx.hub(f.org, "East", 4);

        List<MockHttpServletResponse> responses =
                whileHolding(
                        () -> hold("vehicle", bike),
                        List.of(creating(bike, f.south), creating(bike, east)));

        assertThat(statuses(responses)).containsExactly(201, 409);
        assertThat(code(responses.get(1))).isEqualTo("RELOCATION_ALREADY_OPEN");
        assertThat(f.routes(bike)).isEqualTo(1);
    }

    @Test
    void repeatedStartsAndArrivalsSentAtOnceTakeEffectOnce() throws Exception {
        UUID bike = f.parked();
        String ticket = f.assigned(bike);

        assertThat(
                        statuses(
                                whileHolding(
                                        () -> hold("vehicle", bike),
                                        List.of(starting(ticket), starting(ticket)))))
                .containsExactly(200, 200);
        assertThat(
                        statuses(
                                whileHolding(
                                        () -> hold("vehicle", bike),
                                        List.of(arriving(ticket), arriving(ticket)))))
                .containsExactly(200, 200);

        assertThat(f.history(ticket))
                .containsExactly("OPENED", "ASSIGNED", "IN_PROGRESS", "RESOLVED");
        assertThat(f.fx.occupancy(f.south)).isEqualTo(1);
        assertThat(f.row(bike).transit()).isNull();
    }

    /**
     * A retired vehicle in transit. Arrival first: the removal, sent with the version the arrival
     * leaves, takes the vehicle off the destination. Removal first: refused while the relocation is
     * unresolved. Either way no marker is left behind.
     */
    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void anArrivalAndAPhysicalRemovalSerialize(boolean arrivalFirst) throws Exception {
        UUID bike = f.parked();
        String ticket = f.inTransit(bike);
        jdbc().sql("UPDATE vehicle SET state = 'RETIRED', active = false WHERE id = ?")
                .param(bike)
                .update();
        long version = version(bike) + (arrivalFirst ? 1 : 0);
        Call removal =
                () ->
                        send(
                                post("/api/v1/vehicles/" + bike + "/confirm-removal"),
                                fleet,
                                "{\"version\":" + version + "}");
        List<Call> calls =
                arrivalFirst
                        ? List.of(arriving(ticket), removal)
                        : List.of(removal, arriving(ticket));

        List<MockHttpServletResponse> responses = whileHolding(() -> hold("vehicle", bike), calls);

        assertThat(statuses(responses))
                .as(responses.get(1).getContentAsString())
                .containsExactlyElementsOf(arrivalFirst ? List.of(200, 200) : List.of(409, 200));
        assertThat(f.row(bike).organization()).isEqualTo(arrivalFirst ? null : f.org);
        assertThat(f.row(bike).hub()).isEqualTo(arrivalFirst ? null : f.south);
        assertThat(f.row(bike).transit()).isNull();
        assertThat(f.ticketStatus(ticket)).isEqualTo("RESOLVED");
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void anArrivalAndARetirementSerializeOnTheVehicle(boolean arrivalFirst) throws Exception {
        UUID bike = f.parked();
        String ticket = f.inTransit(bike);
        long version = version(bike) + (arrivalFirst ? 1 : 0);
        Call retire = () -> operate(fleet, bike, "retire", version);
        List<Call> calls =
                arrivalFirst
                        ? List.of(arriving(ticket), retire)
                        : List.of(retire, arriving(ticket));

        List<MockHttpServletResponse> responses = whileHolding(() -> hold("vehicle", bike), calls);

        assertThat(statuses(responses))
                .as(responses.get(1).getContentAsString())
                .containsExactly(200, 200);
        assertThat(f.row(bike).state()).isEqualTo("RETIRED");
        assertThat(f.row(bike).hub()).isEqualTo(f.south);
        assertThat(f.row(bike).transit()).isNull();
    }

    /** Initial placement must never put a vehicle on a hub while it is on its way. */
    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void anArrivalAndAnInitialPlacementOfTheSameVehicleNeverDoubleIt(boolean arrivalFirst)
            throws Exception {
        UUID bike = f.parked();
        String ticket = f.inTransit(bike);
        List<Call> calls =
                arrivalFirst
                        ? List.of(arriving(ticket), placing(bike, f.north))
                        : List.of(placing(bike, f.north), arriving(ticket));

        List<MockHttpServletResponse> responses = whileHolding(() -> hold("vehicle", bike), calls);

        assertThat(responses.get(arrivalFirst ? 0 : 1).getStatus()).isEqualTo(200);
        MockHttpServletResponse placement = responses.get(arrivalFirst ? 1 : 0);
        assertThat(placement.getStatus()).as(placement.getContentAsString()).isEqualTo(409);
        assertThat(code(placement)).isEqualTo("VEHICLE_NOT_PLACEABLE");
        assertThat(f.row(bike).hub()).isEqualTo(f.south);
        assertThat(f.row(bike).transit()).isNull();
        assertThat(f.fx.occupancy(f.north)).isZero();
    }
}
