package pt.ua.workwheels.fleet;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.mock.web.MockHttpServletResponse;
import pt.ua.workwheels.fleet.api.FleetApi;
import pt.ua.workwheels.fleet.api.VehicleLifecycleChange;
import pt.ua.workwheels.fleet.api.VehicleLifecycleChange.ActorKind;
import pt.ua.workwheels.fleet.api.VehicleLifecycleHistory;
import pt.ua.workwheels.fleet.api.VehicleWithdrawn;
import pt.ua.workwheels.maintenance.application.OpenTicketCommand;
import pt.ua.workwheels.maintenance.application.TelemetryFaultTickets;
import pt.ua.workwheels.maintenance.application.TicketService;
import pt.ua.workwheels.organization.api.TenantContext;
import pt.ua.workwheels.support.FleetTestConfiguration;
import pt.ua.workwheels.support.LifecycleITSupport;
import pt.ua.workwheels.support.PostgresTestConfiguration;
import pt.ua.workwheels.support.TestJwtConfiguration;
import pt.ua.workwheels.support.TestTokens;

/**
 * WW-91 through the real security chain, Flyway schema and PostgreSQL: the lifecycle operations,
 * the append-only history (C3) and the withdrawal event (C2, with a test consumer: WW-30 does not
 * exist yet, so no reassignment is shown here).
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({
    PostgresTestConfiguration.class,
    TestJwtConfiguration.class,
    FleetTestConfiguration.class,
    LifecycleITSupport.Consumer.class
})
class VehicleLifecycleApiIT extends LifecycleITSupport {
    @Autowired private org.springframework.transaction.support.TransactionTemplate transaction;
    @Autowired private pt.ua.workwheels.fleet.application.VehicleService vehicles;
    @Autowired private Withdrawals withdrawals;
    @Autowired private VehicleLifecycleHistory history;
    @Autowired private TicketService tickets;
    @Autowired private FleetApi fleetApi;

    @AfterEach
    void healTheConsumer() {
        withdrawals.fail = false;
    }

    @Test
    void everyOperationThatChangesSomethingWritesOneEntryAndARepeatWritesNone() throws Exception {
        UUID id = register();
        assertThat(entries(id))
                .singleElement()
                .satisfies(e -> {
                    assertThat(e.cause()).isEqualTo("REGISTER");
                    assertThat(e.fromState()).isNull();
                    assertThat(e.toState()).isEqualTo("AVAILABLE");
                    assertThat(e.toActive()).isFalse();
                    assertThat(e.actorKind()).isEqualTo(ActorKind.USER);
                    assertThat(e.vehicleVersion()).isEqualTo(version(id));
                });

        send(
                put("/api/v1/vehicles/" + id),
                fleet,
                "{\"identifier\":\"LC-E-"
                        + id.toString().substring(0, 8)
                        + "\",\"type\":\"ELECTRIC_BIKE\",\"attributes\":{\"model\":\"N\"},\"version\":"
                        + version(id)
                        + "}");
        assertThat(entries(id)).as("editing attributes is not a lifecycle change").hasSize(1);

        for (String operation : new String[] {"activate", "deactivate", "retire"}) {
            long before = version(id);
            MockHttpServletResponse response = operate(id, operation);
            assertThat(response.getStatus()).as(response.getContentAsString()).isEqualTo(200);
            VehicleLifecycleChange last = entries(id).getLast();
            assertThat(last.cause()).isEqualTo(operation.toUpperCase());
            assertThat(last.vehicleVersion()).isEqualTo(version(id)).isGreaterThan(before);
            assertThat(last.actorKind()).isEqualTo(ActorKind.USER);
            assertThat(last.actorSubject()).isEqualTo("ines.duarte");
            assertThat(last.fromActive() + ">" + last.toActive())
                    .isEqualTo(
                            operation.equals("activate")
                                    ? "false>true"
                                    : operation.equals("deactivate")
                                            ? "true>false"
                                            : "false>false");
            assertThat(last.fromState() + ">" + last.toState())
                    .isEqualTo(
                            operation.equals("retire")
                                    ? "AVAILABLE>RETIRED"
                                    : "AVAILABLE>AVAILABLE");
        }
        assertThat(entries(id)).hasSize(4);
        assertThat(stored(id)).isEqualTo("RETIRED/false/-/-");

        UUID repeated = register();
        assertThat(operate(repeated, "activate").getStatus()).isEqualTo(200);
        long version = version(repeated);
        MockHttpServletResponse again = operate(repeated, "activate");
        assertThat(again.getStatus()).isEqualTo(200);
        assertThat(read(again, "$.version")).isEqualTo(String.valueOf(version));
        assertThat(entries(repeated)).hasSize(2);
    }

    @Test
    void activationKeepsTheMaintenanceRestrictionAndNeverMakesTheVehicleAvailable()
            throws Exception {
        UUID id = register();
        assertThat(openBlockingTicket(id).getStatus()).isEqualTo(201);

        MockHttpServletResponse response = operate(id, "activate");

        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(read(response, "$.state")).isEqualTo("MAINTENANCE");
        assertThat(read(response, "$.active")).isEqualTo("true");
    }

    @Test
    void refusalsSayWhatTheVehicleIsAndWriteNothing() throws Exception {
        UUID inUse = vehicle("IN_USE", true, CLIENT);
        long version = version(inUse);
        for (String operation : new String[] {"deactivate", "retire"}) {
            MockHttpServletResponse response = operate(inUse, operation);
            assertThat(response.getStatus()).isEqualTo(409);
            assertThat(read(response, "$.code")).isEqualTo("VEHICLE_LIFECYCLE_CONFLICT");
            assertThat(read(response, "$.currentState")).isEqualTo("IN_USE");
            assertThat(read(response, "$.active")).isEqualTo("true");
        }
        assertThat(version(inUse)).isEqualTo(version);
        assertThat(entries(inUse)).hasSize(1);
        assertThat(withdrawals.of(inUse)).isEmpty();

        MockHttpServletResponse stale = operate(fleet, inUse, "activate", version - 1);
        assertThat(stale.getStatus()).isEqualTo(409);
        assertThat(read(stale, "$.code")).isEqualTo("VEHICLE_VERSION_CONFLICT");

        MockHttpServletResponse noVersion =
                send(post("/api/v1/vehicles/" + inUse + "/retire"), fleet, "{}");
        assertThat(noVersion.getStatus()).isEqualTo(422);
        assertThat(read(noVersion, "$.code")).isEqualTo("VALIDATION_FAILED");

        MockHttpServletResponse unknown = operate(fleet, UUID.randomUUID(), "activate", 0);
        assertThat(unknown.getStatus()).isEqualTo(404);
        assertThat(read(unknown, "$.code")).isEqualTo("VEHICLE_NOT_FOUND");

        UUID retired = register();
        assertThat(operate(retired, "retire").getStatus()).isEqualTo(200);
        for (String operation : new String[] {"activate", "deactivate", "retire"}) {
            MockHttpServletResponse response = operate(retired, operation);
            assertThat(response.getStatus()).isEqualTo(409);
            assertThat(read(response, "$.currentState")).isEqualTo("RETIRED");
        }
        assertThat(entries(retired)).hasSize(2);
    }

    @Test
    void onlyTheFleetManagerMayOperateAndAnonymousCallersAreRejected() throws Exception {
        UUID id = register();
        for (String operation :
                new String[] {"activate", "deactivate", "retire", "confirm-removal"}) {
            for (String token :
                    new String[] {
                        TestTokens.clientManager(),
                        TestTokens.employee(),
                        TestTokens.technician(),
                        TestTokens.admin()
                    }) {
                assertThat(operate(token, id, operation, version(id)).getStatus()).isEqualTo(403);
            }
            assertThat(operate(null, id, operation, version(id)).getStatus()).isEqualTo(401);
        }
        assertThat(entries(id)).hasSize(1);
    }

    @Test
    void maintenanceMovesAreRecordedWithTheTicketAndWhoCausedThem() throws Exception {
        UUID id = register();
        MockHttpServletResponse opened = openBlockingTicket(id);
        assertThat(opened.getStatus()).isEqualTo(201);
        UUID ticket = UUID.fromString(read(opened, "$.id"));

        VehicleLifecycleChange blocked = entries(id).getLast();
        assertThat(blocked.cause()).isEqualTo("BLOCKING_FAULT");
        assertThat(blocked.ticketId()).isEqualTo(ticket);
        assertThat(blocked.actorKind()).isEqualTo(ActorKind.USER);
        assertThat(blocked.fromState()).isEqualTo("AVAILABLE");

        resolve(ticket, "carlos.mendes");

        VehicleLifecycleChange released = entries(id).getLast();
        assertThat(released.cause()).isEqualTo("MAINTENANCE_RELEASED");
        assertThat(released.ticketId()).isEqualTo(ticket);
        assertThat(released.actorSubject()).isEqualTo("carlos.mendes");
        assertThat(released.fromState()).isEqualTo("MAINTENANCE");
        assertThat(released.toState()).isEqualTo("AVAILABLE");
        assertThat(released.toActive()).as("the release never touches the flag").isFalse();
        assertThat(entries(id)).hasSize(3);
    }

    @Test
    void withdrawalIsPublishedOnceAfterTheCommitOnlyWhenSomethingChanged() throws Exception {
        UUID id = register();
        assertThat(operate(id, "activate").getStatus()).isEqualTo(200);
        assertThat(withdrawals.of(id)).isEmpty();

        assertThat(operate(id, "deactivate").getStatus()).isEqualTo(200);
        assertThat(operate(id, "deactivate").getStatus()).isEqualTo(200);

        assertThat(withdrawals.of(id))
                .singleElement()
                .satisfies(seen -> {
                    assertThat(seen.event().reason())
                            .isEqualTo(VehicleWithdrawn.Reason.DEACTIVATED);
                    assertThat(seen.event().vehicleVersion()).isEqualTo(version(id));
                    assertThat(seen.committedVersion()).isEqualTo(seen.event().vehicleVersion());
                    assertThat(seen.event().organizationId()).isNull();
                    assertThat(seen.event().occurredAt())
                            .isBetween(Instant.now().minusSeconds(60), Instant.now());
                });

        UUID allocated = vehicle("AVAILABLE", true, CLIENT);
        assertThat(operate(allocated, "deactivate").getStatus()).isEqualTo(200);
        assertThat(withdrawals.of(allocated).getLast().event().organizationId()).isEqualTo(CLIENT);

        assertThat(operate(id, "retire").getStatus()).isEqualTo(200);
        assertThat(withdrawals.of(id)).hasSize(2);
        assertThat(withdrawals.of(id).getLast().event().reason())
                .isEqualTo(VehicleWithdrawn.Reason.RETIRED);
    }

    @Test
    void aFailingConsumerNeitherUndoesTheWithdrawalNorFailsTheRequest() throws Exception {
        UUID id = register();
        withdrawals.fail = true;

        MockHttpServletResponse response = operate(id, "retire");

        assertThat(response.getStatus()).as(response.getContentAsString()).isEqualTo(200);
        assertThat(stored(id)).startsWith("RETIRED/false");
        // The durable record a recovery sweep would read (FR-018).
        assertThat(entries(id).getLast().cause()).isEqualTo("RETIRE");
        assertThat(entries(id).getLast().vehicleVersion()).isEqualTo(version(id));
    }

    @Test
    void whenTheHistoryCannotBeWrittenTheChangeRollsBackAndNothingIsPublished() throws Exception {
        UUID id = register();
        long version = version(id);
        // The next entry's (vehicle, version) pair is already taken: the append must fail.
        jdbc().sql(
                        "INSERT INTO vehicle_lifecycle_change (vehicle_id, vehicle_version, changed_at, actor_kind, cause, from_state, to_state, from_active, to_active)"
                                + " VALUES (?, ?, now(), 'SYSTEM', 'ALLOCATED', 'AVAILABLE', 'AVAILABLE', false, false)")
                .params(id, version + 1)
                .update();

        assertThatThrownBy(() -> operate(fleet, id, "retire", version))
                .hasStackTraceContaining("uq_vehicle_lifecycle_version");

        assertThat(stored(id)).isEqualTo("AVAILABLE/false/-/-");
        assertThat(version(id)).isEqualTo(version);
        assertThat(withdrawals.of(id)).isEmpty();
    }

    /** C2: a consumer never hears of a change that a surrounding transaction then rolls back. */
    @Test
    void aRolledBackCallersTransactionPublishesNothing() throws Exception {
        UUID id = register();
        long version = version(id);

        TenantContext.system(() ->
                transaction.execute(status -> {
                    vehicles.retire(id, version, "ines.duarte");
                    status.setRollbackOnly();
                    return null;
                }));

        assertThat(withdrawals.of(id)).isEmpty();
        assertThat(stored(id)).startsWith("AVAILABLE/");
    }

    @Test
    void theHistoryIsAppendOnlyEvenForAConnectionThatMayWriteEveryTable() throws Exception {
        UUID id = register();

        assertThatThrownBy(() ->
                        jdbc().sql(
                                        "UPDATE vehicle_lifecycle_change SET cause = 'RETIRE' WHERE vehicle_id = ?")
                                .param(id)
                                .update())
                .hasStackTraceContaining("append-only");
        assertThatThrownBy(() ->
                        jdbc().sql("DELETE FROM vehicle_lifecycle_change WHERE vehicle_id = ?")
                                .param(id)
                                .update())
                .hasStackTraceContaining("append-only");
    }

    @Test
    void theReadContractIsScopedByOrganizationAndGivesTheStateAtThePeriodStart() throws Exception {
        Instant before = Instant.now().minusSeconds(60);
        UUID mine = vehicle("AVAILABLE", false, CLIENT);
        assertThat(operate(mine, "activate").getStatus()).isEqualTo(200);
        Instant after = Instant.now().plusSeconds(60);

        assertThat(TenantContext.system(() -> history.changesBetween(before, after)))
                .filteredOn(e -> e.vehicleId().equals(mine))
                .extracting(VehicleLifecycleChange::cause)
                .containsExactly("REGISTER", "ACTIVATE");
        // The registration happened in the pool: the organization only sees what it owned.
        TenantContext.Scope client = TenantContext.Scope.of(CLIENT);
        assertThat(TenantContext.call(client, () -> history.changesBetween(before, after)))
                .filteredOn(e -> e.vehicleId().equals(mine))
                .extracting(VehicleLifecycleChange::cause)
                .containsExactly("ACTIVATE");
        TenantContext.Scope other =
                TenantContext.Scope.of(FleetTestConfiguration.OTHER_ORGANIZATION);
        assertThat(TenantContext.call(other, () -> history.changesBetween(before, after)))
                .noneMatch(e -> e.vehicleId().equals(mine));
        assertThat(TenantContext.system(() -> history.latestBefore(after)))
                .filteredOn(e -> e.vehicleId().equals(mine))
                .singleElement()
                .satisfies(e -> assertThat(e.toActive()).isTrue());
    }

    @Test
    void aPeriodAfterTheRemovalShowsTheAllocationAsOverAndKeepsOperatorDataFromTheClient()
            throws Exception {
        UUID id = vehicle("RETIRED", false, CLIENT);
        Instant beforeRemoval = Instant.now();
        assertThat(operate(id, "confirm-removal").getStatus()).isEqualTo(200);
        Instant afterRemoval = Instant.now().plusSeconds(60);
        TenantContext.Scope client = TenantContext.Scope.of(CLIENT);

        // Before the removal nothing the client may see exists: unknown, not "no vehicles".
        assertThat(TenantContext.call(client, () -> history.latestBefore(beforeRemoval)))
                .noneMatch(e -> e.vehicleId().equals(id));
        assertThat(TenantContext.call(client, () -> history.latestBefore(afterRemoval)))
                .filteredOn(e -> e.vehicleId().equals(id))
                .singleElement()
                .satisfies(e -> {
                    assertThat(e.organizationId()).isEqualTo(CLIENT);
                    assertThat(e.endsAllocation()).isTrue();
                    assertThat(e.allocatedOrganizationId()).isNull();
                    assertThat(e.toState()).isEqualTo("RETIRED");
                    assertThat(e.actorSubject()).isNull();
                    assertThat(e.ticketId()).isNull();
                });
        assertThat(
                        TenantContext.call(
                                client, () -> history.changesBetween(beforeRemoval, afterRemoval)))
                .filteredOn(e -> e.vehicleId().equals(id))
                .extracting(VehicleLifecycleChange::actorSubject)
                .containsOnlyNulls();
        // The operator keeps the actor.
        assertThat(TenantContext.system(() -> history.latestBefore(afterRemoval)))
                .filteredOn(e -> e.vehicleId().equals(id))
                .extracting(VehicleLifecycleChange::actorSubject)
                .containsExactly("ines.duarte");
    }

    @Test
    void theTicketBehindAChangeIsReadByTheOperatorOnly() throws Exception {
        UUID id = vehicle("AVAILABLE", false, CLIENT);
        assertThat(openBlockingTicket(id).getStatus()).isEqualTo(201);
        Instant after = Instant.now().plusSeconds(60);

        assertThat(TenantContext.system(() -> history.latestBefore(after)))
                .filteredOn(e -> e.vehicleId().equals(id))
                .singleElement()
                .satisfies(e -> assertThat(e.ticketId()).isNotNull());
        assertThat(
                        TenantContext.call(
                                TenantContext.Scope.of(CLIENT), () -> history.latestBefore(after)))
                .filteredOn(e -> e.vehicleId().equals(id))
                .singleElement()
                .satisfies(e -> {
                    assertThat(e.cause()).isEqualTo("BLOCKING_FAULT");
                    assertThat(e.ticketId()).isNull();
                    assertThat(e.actorSubject()).isNull();
                });
    }

    /** FR-010: what no person asked for is recorded as the system, never as a made-up user. */
    @Test
    void movesWithNoPersonBehindThemAreRecordedAsTheSystem() throws Exception {
        UUID byTelemetry = register();
        var opened =
                TenantContext.system(() ->
                        tickets.open(
                                new OpenTicketCommand(
                                        byTelemetry,
                                        "REPAIR",
                                        "P1",
                                        true,
                                        "BRAKES",
                                        "Synthetic fault",
                                        TelemetryFaultTickets.CREATED_BY)));
        UUID direct = register();
        TenantContext.system(() -> {
            fleetApi.markUnderMaintenance(direct);
            return null;
        });

        for (UUID id : new UUID[] {byTelemetry, direct}) {
            VehicleLifecycleChange last = entries(id).getLast();
            assertThat(last.cause()).isEqualTo("BLOCKING_FAULT");
            assertThat(last.actorKind()).isEqualTo(ActorKind.SYSTEM);
            assertThat(last.actorSubject()).isNull();
        }
        assertThat(entries(byTelemetry).getLast().ticketId()).isEqualTo(opened.ticket().id());
    }

    @Test
    void aSeededVehicleHasSystemEntriesOnceHoweverOftenItIsSeeded() throws Exception {
        String identifier = "LC-SEED-" + UUID.randomUUID().toString().substring(0, 8);
        UUID id = null;
        for (int run = 0; run < 2; run++) {
            id =
                    TenantContext.system(() ->
                                    fleetApi.registerIfAbsent(
                                            identifier,
                                            "ELECTRIC_BIKE",
                                            Map.of("model", "M"),
                                            CLIENT,
                                            null))
                            .id();
        }

        assertThat(entries(id))
                .extracting(e -> e.cause() + "/" + e.actorKind())
                .first()
                .isEqualTo("REGISTER/SYSTEM");
        assertThat(entries(id))
                .allSatisfy(e -> assertThat(e.actorKind()).isEqualTo(ActorKind.SYSTEM));
        assertThat(entries(id)).extracting(VehicleLifecycleChange::cause).doesNotHaveDuplicates();
    }
}
