package pt.ua.workwheels.maintenance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.head;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static pt.ua.workwheels.maintenance.RelocationFixture.RELOCATIONS;

import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;
import pt.ua.workwheels.maintenance.RelocationFixture.Answer;
import pt.ua.workwheels.maintenance.application.OpenTicketCommand;
import pt.ua.workwheels.organization.api.TenantContext;
import pt.ua.workwheels.organization.api.TenantContext.Scope;
import pt.ua.workwheels.support.FleetTestConfiguration;
import pt.ua.workwheels.support.PostgresTestConfiguration;
import pt.ua.workwheels.support.TestJwtConfiguration;
import pt.ua.workwheels.support.TestTokens;

/**
 * WW-33 through the real security chain and PostgreSQL (application role without BYPASSRLS): the
 * relocation from creation to arrival, its refusals, idempotency, authorization, isolation and what
 * other operations may do to a vehicle in transit. This composition has no booking module, so
 * nothing here demonstrates FR-008 or FR-009 (see RelocationBookingIT).
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({PostgresTestConfiguration.class, TestJwtConfiguration.class, FleetTestConfiguration.class})
class RelocationApiIT {
    @org.springframework.beans.factory.annotation.Autowired
    private pt.ua.workwheels.maintenance.application.TicketService tickets;

    @Autowired private MockMvc mvc;
    @Autowired private JdbcClient jdbc;
    @Autowired private TransactionTemplate tx;

    private RelocationFixture f;

    @BeforeEach
    void twoHubs() {
        f = new RelocationFixture(mvc, jdbc, tx);
    }

    @Test
    void creationStoresTicketAndRouteAndDoesNotTouchTheVehicle() {
        UUID bike = f.parked();
        var before = f.row(bike);

        Answer created = f.create(bike, f.north, f.south);

        assertThat(created.status()).as(created.body()).isEqualTo(201);
        assertThat(created.<String>read("$.ticketStatus")).isEqualTo("OPEN");
        assertThat(created.<String>read("$.originHubName")).isEqualTo("North");
        assertThat(created.<String>read("$.destinationHubName")).isEqualTo("South");
        assertThat(created.<String>read("$.currentHubId")).isEqualTo(f.north.toString());
        assertThat(f.row(bike)).isEqualTo(before);
        assertThat(f.routes(bike)).isEqualTo(1);
        String ticket = created.read("$.ticketId");
        assertThat(
                        f.fx.system(() ->
                                jdbc.sql(
                                                "SELECT kind || ':' || fault_category || ':' || blocking::text"
                                                        + " FROM maintenance_ticket WHERE id = ?")
                                        .param(UUID.fromString(ticket))
                                        .query(String.class)
                                        .single()))
                .isEqualTo("RELOCATION:RELOCATION:false");
    }

    @Test
    void theGenericTicketEndpointCannotOpenARouteLessRelocation() {
        UUID bike = f.parked();

        Answer refused =
                f.send(
                        post("/api/v1/tickets"),
                        f.manager,
                        "{\"vehicleId\":\""
                                + bike
                                + "\",\"kind\":\"RELOCATION\",\"priority\":\"P2\",\"blocking\":false,"
                                + "\"faultCategory\":\"RELOCATION\",\"description\":\"Move it\"}");

        assertThat(refused.status()).isEqualTo(422);
        assertThat(f.tickets(bike)).isZero();
    }

    @Test
    void startFreesTheOriginAndArrivalOccupiesTheDestinationWithoutChangingTheVehicle() {
        UUID bike = f.fx.vehicle(f.org, "AVAILABLE", false, f.north);
        String ticket = f.assigned(bike);
        assertThat(f.fx.occupancy(f.north)).isEqualTo(1);

        Answer started = f.start(ticket);

        assertThat(started.status()).as(started.body()).isEqualTo(200);
        assertThat(f.row(bike))
                .isEqualTo(new RelocationFixture.Row("AVAILABLE", false, f.org, null, f.south));
        assertThat(f.fx.occupancy(f.north)).isZero();
        assertThat(f.fx.occupancy(f.south)).isZero();

        Answer completed = f.complete(ticket);

        assertThat(completed.status()).as(completed.body()).isEqualTo(200);
        assertThat(completed.<String>read("$.ticket.status")).isEqualTo("RESOLVED");
        assertThat(f.row(bike))
                .isEqualTo(new RelocationFixture.Row("AVAILABLE", false, f.org, f.south, null));
        assertThat(f.fx.occupancy(f.south)).isEqualTo(1);
        assertThat(f.history(ticket))
                .containsExactly("OPENED", "ASSIGNED", "IN_PROGRESS", "RESOLVED");
        assertThat(
                        f.fx.system(() ->
                                jdbc.sql(
                                                "SELECT count(*) FROM vehicle_lifecycle_change WHERE vehicle_id = ?")
                                        .param(bike)
                                        .query(Long.class)
                                        .single()))
                .as("a relocation changes no lifecycle value, so it writes no vehicle history")
                .isZero();
        f.fx.assertInvariants(f.org);
    }

    @Test
    void repeatingAStartOrAnArrivalChangesNothingEvenAfterTheVehicleMovedOn() {
        UUID bike = f.parked();
        String ticket = f.inTransit(bike);

        assertThat(f.start(ticket).status()).isEqualTo(200);
        assertThat(f.row(bike).transit()).isEqualTo(f.south);
        assertThat(f.complete(ticket).status()).isEqualTo(200);
        // The vehicle then does something else: it goes into a trip.
        f.sql("UPDATE vehicle SET current_hub_id = NULL, state = 'IN_USE' WHERE id = ?", bike);

        Answer repeat = f.complete(ticket);

        assertThat(repeat.status()).as(repeat.body()).isEqualTo(200);
        assertThat(repeat.<String>read("$.ticket.status")).isEqualTo("RESOLVED");
        assertThat(f.row(bike).hub()).isNull();
        assertThat(f.history(ticket))
                .containsExactly("OPENED", "ASSIGNED", "IN_PROGRESS", "RESOLVED");
    }

    @Test
    void repeatingTheCreationAnswersTheSameRelocationEvenAfterTheVehicleLeftTheOrigin() {
        UUID bike = f.parked();
        String ticket = f.inTransit(bike);

        Answer repeat = f.create(bike, f.north, f.south);

        assertThat(repeat.status()).as(repeat.body()).isEqualTo(200);
        assertThat(repeat.<String>read("$.ticketId")).isEqualTo(ticket);
        assertThat(f.tickets(bike)).isEqualTo(1);

        UUID east = f.fx.hub(f.org, "East", 4);
        Answer other = f.create(bike, f.north, east);

        assertThat(other.status()).isEqualTo(409);
        assertThat(other.code()).isEqualTo("RELOCATION_ALREADY_OPEN");
        assertThat(f.tickets(bike)).isEqualTo(1);
    }

    @ParameterizedTest
    @CsvSource({
        "IN_USE, VEHICLE_IN_TRIP",
        "RESERVED, VEHICLE_NOT_RELOCATABLE",
        "MAINTENANCE, VEHICLE_NOT_RELOCATABLE",
        "RETIRED, VEHICLE_NOT_RELOCATABLE"
    })
    void onlyAnAvailableVehicleGetsARelocation(String state, String code) {
        UUID bike = f.fx.vehicle(f.org, state, false, f.north);

        Answer refused = f.create(bike, f.north, f.south);

        assertThat(refused.status()).as(refused.body()).isEqualTo(409);
        assertThat(refused.code()).isEqualTo(code);
        assertThat(f.tickets(bike)).isZero();
    }

    @Test
    void theRouteMustStartWhereTheVehicleIsAndStayInItsOrganization() {
        UUID bike = f.parked();
        UUID otherOrg = f.fx.clientOrganization("Other");
        UUID foreign = f.fx.hub(otherOrg, "B-Central", 10);

        Answer mismatch = f.create(bike, f.south, f.north);
        Answer outside = f.create(bike, f.north, foreign);
        Answer unallocated =
                f.create(f.fx.vehicle(null, "AVAILABLE", true, null), f.north, f.south);
        Answer same = f.create(bike, f.north, f.north);
        Answer noHub = f.create(bike, f.north, UUID.randomUUID());
        Answer noVehicle = f.create(UUID.randomUUID(), f.north, f.south);

        assertThat(mismatch.code()).isEqualTo("ORIGIN_MISMATCH");
        assertThat(outside.code()).isEqualTo("HUB_NOT_IN_VEHICLE_ORGANIZATION");
        assertThat(unallocated.code()).isEqualTo("HUB_NOT_IN_VEHICLE_ORGANIZATION");
        assertThat(same.status()).isEqualTo(422);
        assertThat(same.code()).isEqualTo("VALIDATION_FAILED");
        assertThat(noHub.status()).isEqualTo(404);
        assertThat(noHub.code()).isEqualTo("HUB_NOT_FOUND");
        assertThat(noVehicle.status()).isEqualTo(404);
        assertThat(noVehicle.code()).isEqualTo("VEHICLE_NOT_FOUND");
        assertThat(f.tickets(bike)).isZero();
    }

    /** The checks are repeated at the start: the vehicle may have changed since creation. */
    @ParameterizedTest
    @CsvSource({
        "'state = ''RESERVED''', VEHICLE_NOT_RELOCATABLE",
        "'state = ''IN_USE'', current_hub_id = NULL', VEHICLE_IN_TRIP",
        "'current_hub_id = NULL', ORIGIN_MISMATCH"
    })
    void aRefusedStartLeavesTicketHistoryAndVehicleAsTheyWere(String change, String code) {
        UUID bike = f.parked();
        String ticket = f.assigned(bike);
        f.sql("UPDATE vehicle SET " + change + " WHERE id = ?", bike);
        var before = f.row(bike);

        Answer refused = f.start(ticket);

        assertThat(refused.status()).as(refused.body()).isEqualTo(409);
        assertThat(refused.code()).isEqualTo(code);
        assertThat(f.row(bike)).isEqualTo(before);
        assertThat(f.ticketStatus(ticket)).isEqualTo("ASSIGNED");
        assertThat(f.history(ticket)).containsExactly("OPENED", "ASSIGNED");
    }

    /** A vehicle that is no longer travelling there must not be put there by a late completion. */
    @Test
    void anArrivalIsRefusedWhenTheVehicleIsNoLongerInTransit() {
        UUID bike = f.parked();
        String ticket = f.inTransit(bike);
        f.sql("UPDATE vehicle SET relocating_to_hub_id = NULL WHERE id = ?", bike);
        var before = f.row(bike);

        Answer refused = f.complete(ticket);

        assertThat(refused.status()).as(refused.body()).isEqualTo(409);
        assertThat(refused.code()).isEqualTo("VEHICLE_NOT_RELOCATABLE");
        assertThat(f.row(bike)).isEqualTo(before);
        assertThat(f.ticketStatus(ticket)).isEqualTo("IN_PROGRESS");
    }

    /** BR11 binds on arrival, at the effective capacity of that moment (rule capacity, WW-23). */
    @Test
    void aFullDestinationKeepsTheRelocationInProgressAndTheSameRequestWorksLater() {
        UUID bike = f.parked();
        String ticket = f.inTransit(bike);
        UUID occupant = f.fx.vehicle(f.org, "AVAILABLE", true, f.south);
        f.fx.setRule(f.south, 1);
        var before = f.row(bike);

        Answer full = f.complete(ticket);

        assertThat(full.status()).as(full.body()).isEqualTo(409);
        assertThat(full.code()).isEqualTo("HUB_FULL");
        assertThat(f.row(bike)).isEqualTo(before);
        assertThat(f.ticketStatus(ticket)).isEqualTo("IN_PROGRESS");
        assertThat(f.history(ticket)).containsExactly("OPENED", "ASSIGNED", "IN_PROGRESS");

        f.sql("UPDATE vehicle SET current_hub_id = NULL WHERE id = ?", occupant);

        assertThat(f.complete(ticket).status()).isEqualTo(200);
        assertThat(f.row(bike).hub()).isEqualTo(f.south);
        assertThat(f.fx.occupancy(f.south)).isEqualTo(1);
    }

    @Test
    void onlyTheFleetManagerCreatesAndOnlyTheAssigneeSeesAndMovesTheRelocation() {
        UUID bike = f.parked();
        String body = RelocationFixture.body(bike, f.north, f.south);
        for (String token :
                new String[] {
                    f.carlos, TestTokens.clientManager(), TestTokens.employee(), TestTokens.admin()
                }) {
            assertThat(f.send(post(RELOCATIONS), token, body).status()).isEqualTo(403);
        }
        assertThat(f.send(post(RELOCATIONS), null, body).status()).isEqualTo(401);
        assertThat(f.tickets(bike)).isZero();

        String ticket = f.assigned(bike);

        assertThat(f.read(ticket, f.manager).status()).isEqualTo(200);
        assertThat(f.read(ticket, f.carlos).status()).isEqualTo(200);
        assertThat(f.read(ticket, f.bruno).status()).isEqualTo(404);
        for (String token :
                new String[] {
                    TestTokens.clientManager(), TestTokens.employee(), TestTokens.admin()
                }) {
            assertThat(f.read(ticket, token).status()).isEqualTo(403);
            assertThat(f.send(head(RELOCATIONS + "/" + ticket), token, null).status())
                    .isEqualTo(403);
        }
        assertThat(f.status(ticket, f.bruno, "IN_PROGRESS", 1).status()).isEqualTo(404);
        assertThat(f.status(ticket, f.manager, "IN_PROGRESS", 1).status()).isEqualTo(403);
        assertThat(f.row(bike).transit()).isNull();
        // Resolved, it leaves the technician's list but stays readable.
        assertThat(f.start(ticket).status()).isEqualTo(200);
        assertThat(f.complete(ticket).status()).isEqualTo(200);
        Answer resolved = f.read(ticket, f.carlos);
        assertThat(resolved.status()).isEqualTo(200);
        assertThat(resolved.<String>read("$.ticketStatus")).isEqualTo("RESOLVED");
    }

    @Test
    void theRouteIsIsolatedPerOrganizationAndCannotBeRewritten() {
        UUID bike = f.parked();
        String ticket = f.assigned(bike);
        UUID other = f.fx.clientOrganization("Other");

        assertThat(routesVisibleTo(Scope.of(f.org), ticket)).isEqualTo(1);
        assertThat(routesVisibleTo(Scope.of(other), ticket)).isZero();
        // No tenant context: fail closed.
        assertThat(jdbc.sql("SELECT count(*) FROM relocation_route").query(Integer.class).single())
                .isZero();
        // One organization cannot write a route for another.
        assertThatThrownBy(() ->
                        f.fx.in(
                                Scope.of(other),
                                () ->
                                        jdbc.sql(
                                                        "INSERT INTO relocation_route (ticket_id, organization_id,"
                                                                + " origin_hub_id, destination_hub_id) VALUES (?, ?, ?, ?)")
                                                .params(
                                                        UUID.fromString(ticket),
                                                        f.org,
                                                        f.north,
                                                        f.south)
                                                .update()))
                .hasStackTraceContaining("row-level security");
        assertThatThrownBy(() ->
                        f.sql(
                                "UPDATE relocation_route SET destination_hub_id = origin_hub_id WHERE ticket_id = ?",
                                UUID.fromString(ticket)))
                .hasMessageContaining("immutable");
    }

    private int routesVisibleTo(Scope scope, String ticket) {
        return f.fx.in(
                scope,
                () ->
                        jdbc.sql("SELECT count(*) FROM relocation_route WHERE ticket_id = ?")
                                .param(UUID.fromString(ticket))
                                .query(Integer.class)
                                .single());
    }

    @Test
    void aVehicleInTransitCannotBePlacedAsIfItWereAtTheOperator() {
        UUID bike = f.parked();
        f.inTransit(bike);

        Answer placed =
                f.send(
                        put("/api/v1/vehicles/" + bike + "/current-hub"),
                        f.manager,
                        "{\"hubId\":\"" + f.south + "\"}");

        assertThat(placed.status()).as(placed.body()).isEqualTo(409);
        assertThat(placed.code()).isEqualTo("VEHICLE_NOT_PLACEABLE");
        assertThat(f.row(bike).transit()).isEqualTo(f.south);
        assertThat(f.row(bike).hub()).isNull();
    }

    /**
     * A blocking fault in transit keeps the relocation valid; arriving neither repairs the vehicle
     * nor resolves the other ticket.
     */
    @Test
    void aBlockingFaultInTransitSurvivesTheArrival() {
        UUID bike = f.parked();
        String relocation = f.inTransit(bike);
        Answer repair =
                f.send(
                        post("/api/v1/tickets"),
                        f.manager,
                        "{\"vehicleId\":\""
                                + bike
                                + "\",\"kind\":\"REPAIR\",\"priority\":\"P1\",\"blocking\":true,"
                                + "\"faultCategory\":\"BRAKES\",\"description\":\"Broke on the way\"}");
        assertThat(repair.status()).as(repair.body()).isEqualTo(201);
        assertThat(f.row(bike).state()).isEqualTo("MAINTENANCE");
        assertThat(f.row(bike).transit()).isEqualTo(f.south);

        assertThat(f.complete(relocation).status()).isEqualTo(200);

        assertThat(f.row(bike).state()).isEqualTo("MAINTENANCE");
        assertThat(f.row(bike).hub()).isEqualTo(f.south);
        assertThat(f.ticketStatus(repair.read("$.id"))).isEqualTo("OPEN");
    }

    /**
     * Retired in transit: it stays retired and keeps its allocation; removal waits for the
     * unresolved relocation, which the arrival closes (provisional policy of WW-91, Q11/Q16).
     */
    @Test
    void aVehicleRetiredInTransitArrivesRetiredAndIsRemovableOnlyAfterwards() {
        UUID bike = f.parked();
        String ticket = f.inTransit(bike);
        assertThat(lifecycle(bike, "retire").status()).isEqualTo(200);
        assertThat(f.row(bike).transit()).isEqualTo(f.south);

        Answer early = lifecycle(bike, "confirm-removal");

        assertThat(early.status()).as(early.body()).isEqualTo(409);
        assertThat(f.row(bike).organization()).isEqualTo(f.org);

        assertThat(f.complete(ticket).status()).isEqualTo(200);
        assertThat(f.row(bike).state()).isEqualTo("RETIRED");
        assertThat(f.row(bike).hub()).isEqualTo(f.south);
        assertThat(lifecycle(bike, "confirm-removal").status()).isEqualTo(200);
        assertThat(f.row(bike).organization()).isNull();
        assertThat(f.row(bike).transit()).isNull();
    }

    private Answer lifecycle(UUID vehicle, String operation) {
        Long version =
                f.fx.system(() ->
                        jdbc.sql("SELECT version FROM vehicle WHERE id = ?")
                                .param(vehicle)
                                .query(Long.class)
                                .single());
        return f.send(
                post("/api/v1/vehicles/" + vehicle + "/" + operation),
                f.manager,
                "{\"version\":" + version + "}");
    }

    /** Without its route a relocation could be completed and move nothing. */
    @Test
    void noPathCanStoreANewRelocationTicketWithoutItsRoute() {
        UUID bike = f.parked();

        assertThatThrownBy(() ->
                        TenantContext.system(() ->
                                tickets.open(
                                        new OpenTicketCommand(
                                                bike,
                                                "RELOCATION",
                                                "P2",
                                                false,
                                                "RELOCATION",
                                                "Move it",
                                                "ines.duarte"))))
                .hasStackTraceContaining("relocation ticket needs a route");
        assertThat(
                        f.fx.system(() ->
                                jdbc.sql(
                                                "SELECT count(*) FROM maintenance_ticket WHERE vehicle_id = ?")
                                        .param(bike)
                                        .query(Long.class)
                                        .single()))
                .isZero();
    }

    /** A RELOCATION ticket opened before WW-33 has no route: it moves nothing. */
    @Test
    void anOldRelocationTicketWithoutARouteHasNoEffectOnTheVehicle() {
        UUID bike = f.parked();
        String ticket = f.assigned(bike);
        f.sql("DELETE FROM relocation_route WHERE ticket_id = ?", UUID.fromString(ticket));
        var before = f.row(bike);

        assertThat(f.read(ticket, f.manager).status()).isEqualTo(404);
        assertThat(f.create(bike, f.north, f.south).code()).isEqualTo("RELOCATION_ALREADY_OPEN");
        assertThat(f.start(ticket).status()).isEqualTo(200);
        assertThat(f.complete(ticket).status()).isEqualTo(200);
        assertThat(f.row(bike)).isEqualTo(before);
    }

    /**
     * Current behaviour, not a decision: a vehicle retired before departure leaves its relocation
     * assigned for good (no operation cancels a ticket), so it cannot be removed either. Open for
     * the Product Owner.
     */
    @Test
    void aVehicleRetiredBeforeDepartureCannotStartAndIsNotRemovable() {
        UUID bike = f.parked();
        String ticket = f.assigned(bike);
        f.sql("UPDATE vehicle SET state = 'RETIRED', active = false WHERE id = ?", bike);

        assertThat(f.start(ticket).code()).isEqualTo("VEHICLE_NOT_RELOCATABLE");
        Answer removal =
                f.send(
                        post("/api/v1/vehicles/" + bike + "/confirm-removal"),
                        f.manager,
                        "{\"version\":0}");
        assertThat(removal.status()).as(removal.body()).isEqualTo(409);
        assertThat(f.row(bike).organization()).isEqualTo(f.org);
    }

    @Test
    void retireIsRefusedWhileARelocationIsOpenBeforeStart() {
        UUID bike = f.parked();
        String ticket = f.assigned(bike);

        Answer beforeStart =
                f.send(post("/api/v1/vehicles/" + bike + "/retire"), f.manager, "{\"version\":0}");
        assertThat(beforeStart.status()).as(beforeStart.body()).isEqualTo(409);

        assertThat(f.start(ticket).status()).isEqualTo(200);
        assertThat(f.complete(ticket).status()).isEqualTo(200);
        Answer afterComplete =
                f.send(post("/api/v1/vehicles/" + bike + "/retire"), f.manager, "{\"version\":2}");
        assertThat(afterComplete.status()).as(afterComplete.body()).isEqualTo(200);
    }
}
