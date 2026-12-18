package pt.ua.workwheels.maintenance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import pt.ua.workwheels.maintenance.application.StatusChange;
import pt.ua.workwheels.maintenance.application.TicketKindEffects;
import pt.ua.workwheels.maintenance.application.TicketWorkService;
import pt.ua.workwheels.maintenance.application.VehicleRelease;
import pt.ua.workwheels.maintenance.domain.BlockingSpan;
import pt.ua.workwheels.maintenance.domain.SlaPolicy;
import pt.ua.workwheels.maintenance.domain.Ticket;
import pt.ua.workwheels.maintenance.domain.TicketChange;
import pt.ua.workwheels.maintenance.domain.TicketEvent;
import pt.ua.workwheels.maintenance.domain.TicketEventType;
import pt.ua.workwheels.maintenance.domain.TicketNotFoundException;
import pt.ua.workwheels.maintenance.domain.TicketStatus;
import pt.ua.workwheels.maintenance.domain.TicketTransitionException;
import pt.ua.workwheels.maintenance.domain.TicketValidationException;
import pt.ua.workwheels.maintenance.domain.TicketVersionConflictException;
import pt.ua.workwheels.maintenance.support.FakeVehicles;
import pt.ua.workwheels.maintenance.support.InMemoryTicketRepository;
import pt.ua.workwheels.telemetry.api.LatestTelemetry;
import pt.ua.workwheels.telemetry.api.LatestTelemetryQuery;

/**
 * WW-35 rules against in-memory ports and a fixed clock: transitions with actor and time (AC1,
 * AC2), the release of the vehicle (BR18, W35-D5, W35-D6), refusals that write nothing (AC3),
 * repeats without a second history row (AC4) and the history itself (AC5). Expected values come
 * from the spec, not from the code.
 */
class TicketWorkServiceTest {
    private static final Instant NOW = Instant.parse("2026-12-07T10:00:00Z");
    private static final Duration STALE_AFTER = Duration.ofSeconds(50);
    private static final String CARLOS = "carlos.mendes";
    private static final String BRUNO = "bruno.sousa";

    private final InMemoryTicketRepository tickets = new InMemoryTicketRepository();
    private final FakeVehicles fleet = new FakeVehicles();
    private final Map<UUID, Deque<LatestTelemetry>> readings = new HashMap<>();

    /** Each read takes the next queued reading; the last one stays (a later read sees it again). */
    private final LatestTelemetryQuery telemetry =
            vehicleId -> {
                Deque<LatestTelemetry> queue = readings.get(vehicleId);
                if (queue == null || queue.isEmpty()) {
                    return Optional.empty();
                }
                return Optional.of(queue.size() > 1 ? queue.poll() : queue.peek());
            };

    private final TicketWorkService service =
            new TicketWorkService(
                    tickets,
                    fleet,
                    telemetry,
                    Clock.fixed(NOW, ZoneOffset.UTC),
                    STALE_AFTER,
                    TicketKindEffects.NONE);

    private void reports(UUID vehicle, Duration age, String... codes) {
        readings.computeIfAbsent(vehicle, v -> new ArrayDeque<>())
                .add(
                        new LatestTelemetry(
                                vehicle,
                                80,
                                false,
                                "HUB-AVEIRO",
                                false,
                                List.of(codes),
                                NOW.minus(age),
                                NOW.minus(age)));
    }

    /** A ticket opened and assigned the way WW-116 does it, so the history has both rows. */
    private Ticket assigned(UUID vehicle, String category, boolean blocking, String technician) {
        Ticket open =
                tickets.insert(
                        Ticket.open(
                                vehicle,
                                null,
                                "REPAIR",
                                "P2",
                                blocking,
                                category,
                                "Reported by the operator",
                                "ines.duarte",
                                NOW.minus(Duration.ofHours(2)),
                                SlaPolicy.defaults()));
        return tickets.update(
                open.assignTo(technician),
                new TicketChange(
                        TicketEventType.ASSIGNED,
                        TicketStatus.OPEN,
                        "ines.duarte",
                        NOW.minus(Duration.ofHours(1))));
    }

    private Ticket inProgress(UUID vehicle, String category, boolean blocking) {
        Ticket ticket = assigned(vehicle, category, blocking, CARLOS);
        return service.changeStatus(ticket.id(), CARLOS, "IN_PROGRESS", ticket.version()).ticket();
    }

    private List<TicketEventType> historyTypes(Ticket ticket) {
        return tickets.history(ticket.id()).stream().map(TicketEvent::type).toList();
    }

    // --- AC1: start work ---

    @Test
    void ac1StartingAnAssignedTicketStoresInProgressWithTheTechnicianAndTheServerTime() {
        Ticket ticket = assigned(fleet.add("MAINTENANCE", null), "BRAKES", true, CARLOS);

        StatusChange result =
                service.changeStatus(ticket.id(), CARLOS, "IN_PROGRESS", ticket.version());

        assertThat(tickets.findById(ticket.id()).orElseThrow().status())
                .isEqualTo(TicketStatus.IN_PROGRESS);
        TicketEvent last = tickets.history(ticket.id()).getLast();
        assertThat(last.type()).isEqualTo(TicketEventType.IN_PROGRESS);
        assertThat(last.actor()).isEqualTo(CARLOS);
        assertThat(last.occurredAt()).isEqualTo(NOW);
        assertThat(last.fromStatus()).isEqualTo(TicketStatus.ASSIGNED);
        assertThat(last.toStatus()).isEqualTo(TicketStatus.IN_PROGRESS);
        assertThat(result.recorded()).isEqualTo(last);
        assertThat(result.release()).as("starting work never moves the vehicle").isNull();
        assertThat(fleet.releaseCalls()).isEmpty();
    }

    // --- AC2: resolve and BR18 ---

    @Test
    void ac2ResolvingStoresResolvedWithTheTechnicianAndTheServerTime() {
        Ticket ticket = inProgress(fleet.add("MAINTENANCE", null), "BRAKES", true);

        StatusChange result =
                service.changeStatus(ticket.id(), CARLOS, "RESOLVED", ticket.version());

        assertThat(result.ticket().status()).isEqualTo(TicketStatus.RESOLVED);
        TicketEvent last = tickets.history(ticket.id()).getLast();
        assertThat(last.type()).isEqualTo(TicketEventType.RESOLVED);
        assertThat(last.actor()).isEqualTo(CARLOS);
        assertThat(last.occurredAt()).isEqualTo(NOW);
        assertThat(last.fromStatus()).isEqualTo(TicketStatus.IN_PROGRESS);
    }

    @Test
    void br18ResolvingTheOnlyBlockerReturnsTheVehicleToAvailable() {
        UUID vehicle = fleet.add("MAINTENANCE", null);
        Ticket ticket = inProgress(vehicle, "BRAKES", true);

        StatusChange result =
                service.changeStatus(ticket.id(), CARLOS, "RESOLVED", ticket.version());

        assertThat(result.release()).isEqualTo(VehicleRelease.RELEASED);
        assertThat(fleet.state(vehicle)).isEqualTo("AVAILABLE");
        assertThat(result.vehicle().state()).isEqualTo("AVAILABLE");
    }

    @Test
    void br18FixtureTwoBlockersResolvingOneKeepsTheVehicleInMaintenanceAndTheSecondReleasesIt() {
        UUID vehicle = fleet.add("MAINTENANCE", null);
        Ticket brakes = inProgress(vehicle, "BRAKES", true);
        Ticket motor = inProgress(vehicle, "MOTOR", true);

        StatusChange first =
                service.changeStatus(brakes.id(), CARLOS, "RESOLVED", brakes.version());

        assertThat(first.release()).isEqualTo(VehicleRelease.KEPT_BY_TICKET);
        assertThat(fleet.state(vehicle)).isEqualTo("MAINTENANCE");
        assertThat(fleet.releaseCalls()).as("the fleet is not even asked").isEmpty();

        StatusChange second = service.changeStatus(motor.id(), CARLOS, "RESOLVED", motor.version());

        assertThat(second.release()).isEqualTo(VehicleRelease.RELEASED);
        assertThat(fleet.state(vehicle)).isEqualTo("AVAILABLE");
    }

    @Test
    void br18ACosmeticTicketDoesNotBlockSoItDoesNotKeepTheVehicleNorReleaseIt() {
        UUID vehicle = fleet.add("MAINTENANCE", null);
        Ticket brakes = inProgress(vehicle, "BRAKES", true);
        Ticket paint = inProgress(vehicle, "COSMETIC_BODY", false);

        assertThat(service.changeStatus(paint.id(), CARLOS, "RESOLVED", paint.version()).release())
                .isEqualTo(VehicleRelease.NOT_BLOCKING);
        assertThat(fleet.state(vehicle)).isEqualTo("MAINTENANCE");

        Ticket paint2 = inProgress(vehicle, "COSMETIC_SADDLE", false);
        assertThat(
                        service.changeStatus(brakes.id(), CARLOS, "RESOLVED", brakes.version())
                                .release())
                .as("an unresolved cosmetic ticket does not keep the vehicle")
                .isEqualTo(VehicleRelease.RELEASED);
        assertThat(paint2.status()).isEqualTo(TicketStatus.IN_PROGRESS);
    }

    @ParameterizedTest
    @ValueSource(strings = {"E10", "ZZ99"})
    void br18AnActiveBlockingOrUnknownFaultKeepsTheVehicleInMaintenance(String code) {
        UUID vehicle = fleet.add("MAINTENANCE", null);
        Ticket ticket = inProgress(vehicle, "BRAKES", true);
        reports(vehicle, Duration.ofSeconds(5), code);

        StatusChange result =
                service.changeStatus(ticket.id(), CARLOS, "RESOLVED", ticket.version());

        assertThat(result.release()).isEqualTo(VehicleRelease.KEPT_BY_FAULT);
        assertThat(result.ticket().status())
                .as("the ticket is resolved all the same")
                .isEqualTo(TicketStatus.RESOLVED);
        assertThat(fleet.state(vehicle)).isEqualTo("MAINTENANCE");
    }

    @Test
    void br18ANonBlockingFaultOrNoTelemetryAtAllDoesNotKeepTheVehicle() {
        UUID cosmetic = fleet.add("MAINTENANCE", null);
        Ticket first = inProgress(cosmetic, "BRAKES", true);
        reports(cosmetic, Duration.ofSeconds(5), "C01");
        assertThat(service.changeStatus(first.id(), CARLOS, "RESOLVED", first.version()).release())
                .isEqualTo(VehicleRelease.RELEASED);

        UUID silent = fleet.add("MAINTENANCE", null);
        Ticket second = inProgress(silent, "BRAKES", true);
        assertThat(
                        service.changeStatus(second.id(), CARLOS, "RESOLVED", second.version())
                                .release())
                .isEqualTo(VehicleRelease.RELEASED);
    }

    @Test
    void br18AnInactiveVehicleIsReleasedButStaysInactive() {
        UUID vehicle = fleet.add("MAINTENANCE", false);
        Ticket ticket = inProgress(vehicle, "BRAKES", true);

        StatusChange result =
                service.changeStatus(ticket.id(), CARLOS, "RESOLVED", ticket.version());

        assertThat(result.release()).isEqualTo(VehicleRelease.RELEASED);
        assertThat(fleet.state(vehicle)).isEqualTo("AVAILABLE");
        assertThat(fleet.active(vehicle)).isFalse();
        assertThat(result.vehicle().active()).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {"RETIRED", "IN_USE"})
    void br18ARetiredVehicleOrOneOnATripIsNotMoved(String state) {
        UUID vehicle = fleet.add(state, null);
        Ticket ticket = inProgress(vehicle, "BRAKES", true);

        StatusChange result =
                service.changeStatus(ticket.id(), CARLOS, "RESOLVED", ticket.version());

        assertThat(result.release()).isEqualTo(VehicleRelease.NOT_IN_MAINTENANCE);
        assertThat(fleet.state(vehicle)).isEqualTo(state);
    }

    @Test
    void w35D8AFaultReportedBetweenTheCheckAndTheCommitPutsTheVehicleBackInMaintenance() {
        UUID vehicle = fleet.add("MAINTENANCE", null);
        Ticket ticket = inProgress(vehicle, "BRAKES", true);
        reports(vehicle, Duration.ofSeconds(5)); // read inside the lock: no fault
        reports(vehicle, Duration.ofSeconds(1), "E10"); // read after the commit: a brake fault

        StatusChange result =
                service.changeStatus(ticket.id(), CARLOS, "RESOLVED", ticket.version());

        assertThat(fleet.releaseCalls()).containsExactly(vehicle);
        assertThat(fleet.maintenanceCalls()).as("put back, as telemetry would").contains(vehicle);
        assertThat(fleet.state(vehicle)).isEqualTo("MAINTENANCE");
        assertThat(result.release()).isEqualTo(VehicleRelease.KEPT_BY_FAULT);
    }

    @Test
    void w35D8TheRecheckAfterTheCommitDoesNotInterruptATripThatStartedSinceTheRelease() {
        // WW-107 D-04: a blocking fault never stops a trip in progress. Review of PR #106: the
        // recheck used the unguarded move, which pulled an IN_USE vehicle into maintenance.
        UUID vehicle = fleet.add("MAINTENANCE", null);
        Ticket ticket = inProgress(vehicle, "BRAKES", true);
        LatestTelemetryQuery tripStartsBeforeTheRecheck =
                new LatestTelemetryQuery() {
                    private int reads;

                    @Override
                    public Optional<LatestTelemetry> findByVehicleId(UUID id) {
                        if (++reads == 1) {
                            return Optional.empty(); // inside the lock: no fault, release
                        }
                        fleet.setState(id, "IN_USE"); // a trip starts on the released vehicle
                        return Optional.of(
                                new LatestTelemetry(
                                        id,
                                        80,
                                        false,
                                        "HUB-AVEIRO",
                                        false,
                                        List.of("E10"),
                                        NOW,
                                        NOW));
                    }
                };
        TicketWorkService racing =
                new TicketWorkService(
                        tickets,
                        fleet,
                        tripStartsBeforeTheRecheck,
                        Clock.fixed(NOW, ZoneOffset.UTC),
                        STALE_AFTER,
                        TicketKindEffects.NONE);

        racing.changeStatus(ticket.id(), CARLOS, "RESOLVED", ticket.version());

        assertThat(fleet.releaseCalls()).containsExactly(vehicle);
        assertThat(fleet.unlessInUseCalls()).as("the guarded move is asked").contains(vehicle);
        assertThat(fleet.maintenanceCalls()).as("the trip is not interrupted").isEmpty();
        assertThat(fleet.state(vehicle)).isEqualTo("IN_USE");
    }

    // --- W35-D6: which reading counts ---

    @Test
    void w35D6ByDefaultAnOldReadingWithABlockingFaultStillKeepsTheVehicle() {
        UUID vehicle = fleet.add("MAINTENANCE", null);
        Ticket ticket = inProgress(vehicle, "BRAKES", true);
        reports(vehicle, Duration.ofDays(3), "E10");

        assertThat(
                        service.changeStatus(ticket.id(), CARLOS, "RESOLVED", ticket.version())
                                .release())
                .isEqualTo(VehicleRelease.KEPT_BY_FAULT);
    }

    @Test
    void w35D6AReadingJustOlderThanTheStalenessLimitWithABlockingFaultStillKeepsTheVehicle() {
        // PO, PR #106 (2026-12-09): stale telemetry is not proof that the fault is gone.
        UUID vehicle = fleet.add("MAINTENANCE", null);
        Ticket ticket = inProgress(vehicle, "BRAKES", true);
        reports(vehicle, STALE_AFTER.plusSeconds(1), "E10");

        StatusChange result =
                service.changeStatus(ticket.id(), CARLOS, "RESOLVED", ticket.version());

        assertThat(result.release()).isEqualTo(VehicleRelease.KEPT_BY_FAULT);
        assertThat(fleet.state(vehicle)).isEqualTo("MAINTENANCE");
        assertThat(fleet.releaseCalls()).isEmpty();
    }

    // --- W35-D3: ASSIGNED -> IN_PROGRESS -> RESOLVED is mandatory (PO, PR #106) ---

    @Test
    void w35D3ByDefaultAnAssignedTicketMustBeStartedBeforeItIsResolved() {
        Ticket ticket = assigned(fleet.add("MAINTENANCE", null), "BRAKES", true, CARLOS);
        int rows = tickets.allEvents().size();

        assertThatThrownBy(() ->
                        service.changeStatus(ticket.id(), CARLOS, "RESOLVED", ticket.version()))
                .isInstanceOfSatisfying(
                        TicketTransitionException.class,
                        e -> assertThat(e.currentStatus()).isEqualTo(TicketStatus.ASSIGNED));
        assertThat(tickets.allEvents()).hasSize(rows);
    }

    // --- AC3: refusals write nothing ---

    @Test
    void ac3InvalidTransitionsAreRefusedAndTheHistoryIsUntouched() {
        UUID vehicle = fleet.add("MAINTENANCE", null);
        Ticket open =
                tickets.insert(
                        Ticket.open(
                                vehicle,
                                null,
                                "REPAIR",
                                "P2",
                                true,
                                "BRAKES",
                                "d",
                                "ines.duarte",
                                NOW,
                                SlaPolicy.defaults()));
        Ticket resolved = inProgress(fleet.add("MAINTENANCE", null), "MOTOR", true);
        resolved =
                service.changeStatus(resolved.id(), CARLOS, "RESOLVED", resolved.version())
                        .ticket();
        int rows = tickets.allEvents().size();
        Ticket done = resolved;

        assertThatThrownBy(() -> service.changeStatus(open.id(), CARLOS, "RESOLVED", 0))
                .as("an open ticket is nobody's")
                .isInstanceOf(TicketNotFoundException.class);
        assertThatThrownBy(() ->
                        service.changeStatus(done.id(), CARLOS, "IN_PROGRESS", done.version()))
                .isInstanceOfSatisfying(
                        TicketTransitionException.class,
                        e -> assertThat(e.currentStatus()).isEqualTo(TicketStatus.RESOLVED));
        assertThat(tickets.allEvents()).hasSize(rows);
        assertThat(tickets.findById(done.id()).orElseThrow()).isEqualTo(done);
    }

    @Test
    void ac3AnotherTechniciansOrAnUnknownTicketIsNotFoundAndNothingIsWritten() {
        UUID vehicle = fleet.add("MAINTENANCE", null);
        Ticket brunos = assigned(vehicle, "BRAKES", true, BRUNO);
        int rows = tickets.allEvents().size();

        assertThatThrownBy(() ->
                        service.changeStatus(brunos.id(), CARLOS, "IN_PROGRESS", brunos.version()))
                .isInstanceOf(TicketNotFoundException.class);
        assertThatThrownBy(() -> service.changeStatus(UUID.randomUUID(), CARLOS, "IN_PROGRESS", 0))
                .isInstanceOf(TicketNotFoundException.class);
        assertThatThrownBy(() -> service.historyFor(brunos.id(), CARLOS))
                .isInstanceOf(TicketNotFoundException.class);
        assertThat(tickets.allEvents()).hasSize(rows);
        assertThat(tickets.findById(brunos.id()).orElseThrow().status())
                .isEqualTo(TicketStatus.ASSIGNED);
        assertThat(fleet.state(vehicle)).isEqualTo("MAINTENANCE");
    }

    @Test
    void ac3AStaleVersionForADifferentChangeIsAConflictWithTheStoredVersion() {
        Ticket ticket = assigned(fleet.add("MAINTENANCE", null), "BRAKES", true, CARLOS);
        int rows = tickets.allEvents().size();

        assertThatThrownBy(() ->
                        service.changeStatus(
                                ticket.id(), CARLOS, "IN_PROGRESS", ticket.version() - 1))
                .isInstanceOfSatisfying(
                        TicketVersionConflictException.class,
                        e -> assertThat(e.currentVersion()).isEqualTo(ticket.version()));
        assertThat(tickets.allEvents()).hasSize(rows);
    }

    @ParameterizedTest
    @ValueSource(strings = {"OPEN", "ASSIGNED", "in_progress", ""})
    void ac3OnlyInProgressAndResolvedCanBeRequested(String status) {
        Ticket ticket = assigned(fleet.add("MAINTENANCE", null), "BRAKES", true, CARLOS);

        assertThatThrownBy(
                        () -> service.changeStatus(ticket.id(), CARLOS, status, ticket.version()))
                .isInstanceOf(TicketValidationException.class);
        assertThatThrownBy(() -> service.changeStatus(ticket.id(), CARLOS, null, ticket.version()))
                .isInstanceOf(TicketValidationException.class);
    }

    // --- AC4: retries ---

    @Test
    void ac4ARetriedStartOrResolveIsAnsweredWithTheCurrentTicketAndAddsNoHistory() {
        UUID vehicle = fleet.add("MAINTENANCE", null);
        Ticket ticket = assigned(vehicle, "BRAKES", true, CARLOS);
        long seen = ticket.version();
        service.changeStatus(ticket.id(), CARLOS, "IN_PROGRESS", seen);
        int afterStart = tickets.allEvents().size();

        StatusChange retry = service.changeStatus(ticket.id(), CARLOS, "IN_PROGRESS", seen);

        assertThat(retry.ticket().status()).isEqualTo(TicketStatus.IN_PROGRESS);
        assertThat(retry.recorded()).isNull();
        assertThat(tickets.allEvents()).hasSize(afterStart);

        long started = retry.ticket().version();
        service.changeStatus(ticket.id(), CARLOS, "RESOLVED", started);
        int afterResolve = tickets.allEvents().size();
        StatusChange again = service.changeStatus(ticket.id(), CARLOS, "RESOLVED", started);
        assertThat(again.recorded()).isNull();
        assertThat(again.release())
                .as("review L7: a repeat describes the outcome instead of answering nothing")
                .isEqualTo(VehicleRelease.RELEASED);
        assertThat(tickets.allEvents()).hasSize(afterResolve);
        assertThat(fleet.releaseCalls())
                .as("a repeat does not run the release again")
                .containsExactly(vehicle);
    }

    @Test
    void reviewL7ARepeatedResolveReportsWhyTheVehicleIsStillInMaintenance() {
        UUID vehicle = fleet.add("MAINTENANCE", null);
        Ticket first = inProgress(vehicle, "BRAKES", true);
        assigned(vehicle, "MOTOR", true, BRUNO); // a second blocker
        long seen = first.version();
        service.changeStatus(first.id(), CARLOS, "RESOLVED", seen);

        StatusChange again = service.changeStatus(first.id(), CARLOS, "RESOLVED", seen);

        assertThat(again.release()).isEqualTo(VehicleRelease.KEPT_BY_TICKET);
        assertThat(fleet.state(vehicle)).isEqualTo("MAINTENANCE");
    }

    @Test
    void reviewL7ARepeatedResolveOfACosmeticTicketSaysItDidNotBlock() {
        UUID vehicle = fleet.add("AVAILABLE", null);
        Ticket ticket = inProgress(vehicle, "COSMETIC", false);
        service.changeStatus(ticket.id(), CARLOS, "RESOLVED", ticket.version());

        StatusChange again =
                service.changeStatus(ticket.id(), CARLOS, "RESOLVED", ticket.version());

        assertThat(again.release()).isEqualTo(VehicleRelease.NOT_BLOCKING);
    }

    @Test
    void reviewL7ARepeatedStartNeverReportsARelease() {
        UUID vehicle = fleet.add("MAINTENANCE", null);
        Ticket ticket = assigned(vehicle, "BRAKES", true, CARLOS);
        service.changeStatus(ticket.id(), CARLOS, "IN_PROGRESS", ticket.version());

        StatusChange again =
                service.changeStatus(ticket.id(), CARLOS, "IN_PROGRESS", ticket.version());

        assertThat(again.release()).isNull();
    }

    @Test
    void reviewM2ARepeatedResolveSeesAFaultThatArrivedAfterTheReleaseAndPutsTheVehicleBack() {
        UUID vehicle = fleet.add("MAINTENANCE", null);
        Ticket ticket = inProgress(vehicle, "BRAKES", true);
        service.changeStatus(ticket.id(), CARLOS, "RESOLVED", ticket.version());
        assertThat(fleet.state(vehicle)).isEqualTo("AVAILABLE");
        reports(vehicle, Duration.ofSeconds(1), "E10"); // a brake fault after the release

        StatusChange again =
                service.changeStatus(ticket.id(), CARLOS, "RESOLVED", ticket.version());

        assertThat(again.release()).isEqualTo(VehicleRelease.KEPT_BY_FAULT);
        assertThat(fleet.state(vehicle)).isEqualTo("MAINTENANCE");
        assertThat(fleet.maintenanceCalls()).containsExactly(vehicle);
    }

    @Test
    void reviewM2AFailureAfterTheCommitDoesNotHideTheSavedResolutionItIsReportedAsUncertain() {
        UUID vehicle = fleet.add("MAINTENANCE", null);
        Ticket ticket = inProgress(vehicle, "BRAKES", true);
        reports(vehicle, Duration.ofSeconds(5)); // inside the lock: no fault
        reports(vehicle, Duration.ofSeconds(1), "E10"); // after the commit: a brake fault
        fleet.failNextMarks(1); // and putting the vehicle back fails

        StatusChange result =
                service.changeStatus(ticket.id(), CARLOS, "RESOLVED", ticket.version());

        assertThat(result.ticket().status())
                .as("the resolution was committed, so the answer is a success")
                .isEqualTo(TicketStatus.RESOLVED);
        assertThat(result.recorded().type()).isEqualTo(TicketEventType.RESOLVED);
        assertThat(result.release()).isEqualTo(VehicleRelease.RELEASE_UNCERTAIN);
        assertThat(tickets.findById(ticket.id()).orElseThrow().status())
                .isEqualTo(TicketStatus.RESOLVED);
    }

    @Test
    void reviewM2ATelemetryFailureAfterTheCommitIsAlsoReportedAsUncertain() {
        UUID vehicle = fleet.add("MAINTENANCE", null);
        Ticket ticket = inProgress(vehicle, "BRAKES", true);
        int[] reads = {0};
        LatestTelemetryQuery failingAfterCommit =
                id -> {
                    if (++reads[0] > 1) {
                        throw new IllegalStateException("telemetry unavailable (test)");
                    }
                    return Optional.empty();
                };
        TicketWorkService withFailingTelemetry =
                new TicketWorkService(
                        tickets,
                        fleet,
                        failingAfterCommit,
                        Clock.fixed(NOW, ZoneOffset.UTC),
                        STALE_AFTER,
                        TicketKindEffects.NONE);

        StatusChange result =
                withFailingTelemetry.changeStatus(
                        ticket.id(), CARLOS, "RESOLVED", ticket.version());

        assertThat(result.ticket().status()).isEqualTo(TicketStatus.RESOLVED);
        assertThat(result.release()).isEqualTo(VehicleRelease.RELEASE_UNCERTAIN);
    }

    @Test
    void ac4ARequestThatLostTheVersionRaceToTheSameChangeIsARepeatNotAConflict() {
        UUID vehicle = fleet.add("MAINTENANCE", null);
        InMemoryTicketRepository racing =
                new InMemoryTicketRepository() {
                    private boolean first = true;

                    @Override
                    public synchronized Ticket update(Ticket ticket) {
                        if (first && ticket.status() == TicketStatus.IN_PROGRESS) {
                            first = false;
                            // The identical request committed first; this one sees the conflict.
                            committedByAnotherTransaction(() -> super.update(ticket));
                            throw new TicketVersionConflictException(ticket.version() + 1);
                        }
                        return super.update(ticket);
                    }
                };
        Ticket open =
                racing.insert(
                        Ticket.open(
                                vehicle,
                                null,
                                "REPAIR",
                                "P2",
                                true,
                                "BRAKES",
                                "d",
                                "ines.duarte",
                                NOW,
                                SlaPolicy.defaults()));
        Ticket ticket =
                racing.update(
                        open.assignTo(CARLOS),
                        new TicketChange(
                                TicketEventType.ASSIGNED, TicketStatus.OPEN, "ines.duarte", NOW));
        TicketWorkService racingService =
                new TicketWorkService(
                        racing,
                        fleet,
                        telemetry,
                        Clock.fixed(NOW, ZoneOffset.UTC),
                        STALE_AFTER,
                        TicketKindEffects.NONE);

        StatusChange answer =
                racingService.changeStatus(ticket.id(), CARLOS, "IN_PROGRESS", ticket.version());

        assertThat(answer.ticket().status()).isEqualTo(TicketStatus.IN_PROGRESS);
        assertThat(answer.recorded()).isNull();
    }

    // --- AC5: history ---

    @Test
    void ac5TheHistoryListsEveryChangeOldestFirstWithTimeAndUser() {
        UUID vehicle = fleet.add("MAINTENANCE", null);
        Ticket ticket = inProgress(vehicle, "BRAKES", true);
        service.changeStatus(ticket.id(), CARLOS, "RESOLVED", ticket.version());

        List<TicketEvent> history = service.historyFor(ticket.id(), CARLOS);

        assertThat(history)
                .extracting(TicketEvent::type)
                .containsExactly(
                        TicketEventType.OPENED,
                        TicketEventType.ASSIGNED,
                        TicketEventType.IN_PROGRESS,
                        TicketEventType.RESOLVED);
        assertThat(history)
                .extracting(TicketEvent::actor)
                .containsExactly("ines.duarte", "ines.duarte", CARLOS, CARLOS);
        assertThat(history)
                .extracting(TicketEvent::occurredAt)
                .containsExactly(
                        NOW.minus(Duration.ofHours(2)), NOW.minus(Duration.ofHours(1)), NOW, NOW);
        assertThat(history)
                .extracting(TicketEvent::ticketVersion)
                .as("one row per version, in order")
                .containsExactly(0L, 1L, 2L, 3L);
        assertThat(service.history(ticket.id())).isEqualTo(history);
        assertThat(historyTypes(ticket)).hasSize(4);
    }

    @Test
    void ac5TheOperatorReadsAnyTicketsHistoryButAnUnknownIdIsNotFound() {
        Ticket brunos = assigned(fleet.add("MAINTENANCE", null), "BRAKES", true, BRUNO);

        assertThat(service.history(brunos.id()))
                .extracting(TicketEvent::type)
                .containsExactly(TicketEventType.OPENED, TicketEventType.ASSIGNED);
        assertThatThrownBy(() -> service.history(UUID.randomUUID()))
                .isInstanceOf(TicketNotFoundException.class);
    }

    // --- W35-D6 (PO, 2026-12-14): a telemetry fault needs a fresh, clean reading to release ---

    /** A blocking ticket opened by telemetry (WW-28), assigned to carlos and started. */
    private Ticket telemetryTicketInProgress(UUID vehicle, String category) {
        Ticket open =
                tickets.insert(
                        Ticket.open(
                                vehicle,
                                null,
                                "REPAIR",
                                "P1",
                                true,
                                category,
                                "Telemetry reported a fault",
                                BlockingSpan.TELEMETRY_ACTOR,
                                NOW.minus(Duration.ofHours(2)),
                                SlaPolicy.defaults()));
        Ticket assigned =
                tickets.update(
                        open.assignTo(CARLOS),
                        new TicketChange(
                                TicketEventType.ASSIGNED,
                                TicketStatus.OPEN,
                                "ines.duarte",
                                NOW.minus(Duration.ofHours(1))));
        return service.changeStatus(assigned.id(), CARLOS, "IN_PROGRESS", assigned.version())
                .ticket();
    }

    @Test
    void w35D6ATelemetryFaultWithoutAnyReadingKeepsTheVehicleAwaitingAReading() {
        UUID vehicle = fleet.add("MAINTENANCE", null);
        Ticket ticket = telemetryTicketInProgress(vehicle, "BRAKES");

        StatusChange result =
                service.changeStatus(ticket.id(), CARLOS, "RESOLVED", ticket.version());

        assertThat(result.release()).isEqualTo(VehicleRelease.KEPT_AWAITING_READING);
        assertThat(fleet.releaseCalls()).isEmpty();
        assertThat(tickets.findById(ticket.id()).orElseThrow().status())
                .as("the resolution itself is saved")
                .isEqualTo(TicketStatus.RESOLVED);
    }

    @Test
    void w35D6ATelemetryFaultWithACleanButStaleReadingKeepsTheVehicle() {
        UUID vehicle = fleet.add("MAINTENANCE", null);
        Ticket ticket = telemetryTicketInProgress(vehicle, "BRAKES");
        reports(vehicle, STALE_AFTER.plusSeconds(1));

        StatusChange result =
                service.changeStatus(ticket.id(), CARLOS, "RESOLVED", ticket.version());

        assertThat(result.release()).isEqualTo(VehicleRelease.KEPT_AWAITING_READING);
        assertThat(fleet.releaseCalls()).isEmpty();
    }

    @Test
    void w35D6ATelemetryFaultWithAFreshCleanReadingReleasesAtTheLimitToo() {
        UUID vehicle = fleet.add("MAINTENANCE", null);
        Ticket ticket = telemetryTicketInProgress(vehicle, "BRAKES");
        reports(vehicle, STALE_AFTER); // equal to the limit is still fresh (BR5)

        StatusChange result =
                service.changeStatus(ticket.id(), CARLOS, "RESOLVED", ticket.version());

        assertThat(result.release()).isEqualTo(VehicleRelease.RELEASED);
        assertThat(fleet.releaseCalls()).containsExactly(vehicle);
    }

    @Test
    void w35D6AFreshReadingThatStillReportsTheFaultKeepsTheVehicleByTheFault() {
        UUID vehicle = fleet.add("MAINTENANCE", null);
        Ticket ticket = telemetryTicketInProgress(vehicle, "BRAKES");
        reports(vehicle, Duration.ofSeconds(5), "E10"); // a brake fault

        StatusChange result =
                service.changeStatus(ticket.id(), CARLOS, "RESOLVED", ticket.version());

        assertThat(result.release()).isEqualTo(VehicleRelease.KEPT_BY_FAULT);
    }

    @Test
    void w35D6AnOperatorsTicketNeedsNoReadingWhenTelemetryHadNoPartInIt() {
        UUID vehicle = fleet.add("MAINTENANCE", null);
        Ticket ticket = inProgress(vehicle, "BRAKES", true);

        StatusChange result =
                service.changeStatus(ticket.id(), CARLOS, "RESOLVED", ticket.version());

        assertThat(result.release()).isEqualTo(VehicleRelease.RELEASED);
    }

    @Test
    void w35D6ATelemetryTicketResolvedEarlierInTheSameMaintenanceStillNeedsTheReading() {
        UUID vehicle = fleet.add("MAINTENANCE", null);
        Ticket fromTelemetry = telemetryTicketInProgress(vehicle, "BRAKES");
        Ticket fromOperator = inProgress(vehicle, "MOTOR", true);
        assertThat(
                        service.changeStatus(
                                        fromTelemetry.id(),
                                        CARLOS,
                                        "RESOLVED",
                                        fromTelemetry.version())
                                .release())
                .isEqualTo(VehicleRelease.KEPT_BY_TICKET);

        StatusChange last =
                service.changeStatus(fromOperator.id(), CARLOS, "RESOLVED", fromOperator.version());

        assertThat(last.release()).isEqualTo(VehicleRelease.KEPT_AWAITING_READING);
        assertThat(fleet.releaseCalls()).isEmpty();
    }

    @Test
    void w35D6ARepeatedResolveSaysTheVehicleIsAwaitingAReading() {
        UUID vehicle = fleet.add("MAINTENANCE", null);
        Ticket ticket = telemetryTicketInProgress(vehicle, "BRAKES");
        StatusChange first =
                service.changeStatus(ticket.id(), CARLOS, "RESOLVED", ticket.version());

        StatusChange again =
                service.changeStatus(ticket.id(), CARLOS, "RESOLVED", first.ticket().version());

        assertThat(again.release()).isEqualTo(VehicleRelease.KEPT_AWAITING_READING);
    }

    // The current maintenance as a run of overlapping blocking tickets (pure function).

    private static BlockingSpan span(int openedHour, Integer resolvedHour, boolean telemetry) {
        Instant day = Instant.parse("2026-12-14T00:00:00Z");
        return new BlockingSpan(
                day.plus(Duration.ofHours(openedHour)),
                resolvedHour == null ? null : day.plus(Duration.ofHours(resolvedHour)),
                telemetry);
    }

    @Test
    void w35D6ATelemetryTicketOfAnEarlierMaintenanceDoesNotCount() {
        // Telemetry 1h-2h (released then), operator 5h-6h.
        assertThat(
                        BlockingSpan.telemetryInCurrentMaintenance(
                                List.of(span(1, 2, true), span(5, 6, false))))
                .isFalse();
    }

    @Test
    void w35D6AChainOfOverlappingTicketsIsOneMaintenance() {
        // Telemetry 1h-4h resolved while 3h-7h was open, which was resolved while 6h-9h was open.
        assertThat(
                        BlockingSpan.telemetryInCurrentMaintenance(
                                List.of(span(1, 4, true), span(3, 7, false), span(6, 9, false))))
                .isTrue();
    }

    @Test
    void w35D6AnUnresolvedTelemetryTicketCounts() {
        assertThat(
                        BlockingSpan.telemetryInCurrentMaintenance(
                                List.of(span(1, null, true), span(3, 4, false))))
                .isTrue();
        assertThat(BlockingSpan.telemetryInCurrentMaintenance(List.of())).isFalse();
    }
}
