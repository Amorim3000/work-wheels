package pt.ua.workwheels.maintenance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import pt.ua.workwheels.fleet.api.VehicleBusyException;
import pt.ua.workwheels.maintenance.application.OpenResult;
import pt.ua.workwheels.maintenance.application.OpenTicketCommand;
import pt.ua.workwheels.maintenance.application.TicketService;
import pt.ua.workwheels.maintenance.application.TicketView;
import pt.ua.workwheels.maintenance.domain.NotATechnicianException;
import pt.ua.workwheels.maintenance.domain.Priority;
import pt.ua.workwheels.maintenance.domain.SlaPolicy;
import pt.ua.workwheels.maintenance.domain.Ticket;
import pt.ua.workwheels.maintenance.domain.TicketNotAssignableException;
import pt.ua.workwheels.maintenance.domain.TicketNotFoundException;
import pt.ua.workwheels.maintenance.domain.TicketStatus;
import pt.ua.workwheels.maintenance.domain.TicketValidationException;
import pt.ua.workwheels.maintenance.domain.TicketVehicleNotFoundException;
import pt.ua.workwheels.maintenance.domain.TicketVersionConflictException;
import pt.ua.workwheels.maintenance.domain.UnresolvedTicketExistsException;
import pt.ua.workwheels.maintenance.domain.VehicleRetiredException;
import pt.ua.workwheels.maintenance.support.FakeVehicles;
import pt.ua.workwheels.maintenance.support.InMemoryTicketRepository;
import pt.ua.workwheels.organization.api.Membership;
import pt.ua.workwheels.organization.api.MembershipService;
import pt.ua.workwheels.organization.api.Role;

/**
 * Rules of opening and assigning tickets against in-memory ports and a fixed clock. The SQL (unique
 * index, row-level security) is covered by the integration tests.
 */
class TicketServiceTest {
    private static final Instant NOW = Instant.parse("2026-12-07T09:00:00Z");
    private static final UUID ORGANIZATION = UUID.randomUUID();

    private final InMemoryTicketRepository tickets = new InMemoryTicketRepository();
    private final FakeVehicles fleet = new FakeVehicles(tickets::inTransaction);
    private final MembershipService memberships =
            new MembershipService() {
                @Override
                public List<Membership> findBySubject(String subject) {
                    return switch (subject) {
                        case "carlos.mendes", "other.tech", "client.tech" ->
                                List.of(
                                        new Membership(
                                                subject, Role.TECHNICIAN, null, null, null, null));
                        case "marta.oliveira" ->
                                List.of(
                                        new Membership(
                                                subject,
                                                Role.EMPLOYEE,
                                                ORGANIZATION,
                                                null,
                                                null,
                                                null));
                        default -> List.of();
                    };
                }

                @Override
                public List<Membership> findOperatorMembersByRole(Role role) {
                    return role == Role.TECHNICIAN
                            ? List.of(
                                    findBySubject("carlos.mendes").get(0),
                                    findBySubject("other.tech").get(0))
                            : List.of();
                }

                @Override
                public boolean isDeactivated(String subject) {
                    return false;
                }

                @Override
                public Membership requireMembership(String subject, UUID organizationId) {
                    throw new UnsupportedOperationException();
                }
            };

    private TicketService serviceAt(Instant now) {
        return new TicketService(
                tickets,
                fleet,
                memberships,
                Clock.fixed(now, ZoneOffset.UTC),
                SlaPolicy.defaults(),
                0.25);
    }

    private final TicketService service = serviceAt(NOW);

    private static OpenTicketCommand command(
            UUID vehicleId, String priority, boolean blocking, String category) {
        return new OpenTicketCommand(
                vehicleId,
                "REPAIR",
                priority,
                blocking,
                category,
                "Something is wrong",
                "ines.duarte");
    }

    // --- opening: AC1, AC2, AC3 ---

    @Test
    void anOpenedTicketIsOpenWithTheSlaDeadlineAndTheVehicleOrganization() {
        UUID vehicle = fleet.add("AVAILABLE", ORGANIZATION);

        OpenResult result = service.open(command(vehicle, "P2", true, "BRAKES"));

        assertThat(result.created()).isTrue();
        Ticket t = result.ticket();
        assertThat(t.status()).isEqualTo(TicketStatus.OPEN);
        assertThat(t.deadline()).isEqualTo(NOW.plus(Duration.ofHours(24)));
        assertThat(t.organizationId()).isEqualTo(ORGANIZATION);
        assertThat(t.createdBy()).isEqualTo("ines.duarte");
        assertThat(tickets.size()).isEqualTo(1);
    }

    @Test
    void br18ABlockingTicketPutsAnAvailableVehicleInMaintenance() {
        UUID vehicle = fleet.add("AVAILABLE", ORGANIZATION);

        service.open(command(vehicle, "P1", true, "BRAKES"));

        assertThat(fleet.maintenanceCalls()).containsExactly(vehicle);
    }

    @Test
    void aBlockingTicketAlsoBlocksAReservedVehicle() {
        UUID vehicle = fleet.add("RESERVED", ORGANIZATION);

        service.open(command(vehicle, "P1", true, "MOTOR"));

        assertThat(fleet.maintenanceCalls()).containsExactly(vehicle);
    }

    @Test
    void aCosmeticTicketNeverChangesTheVehicle() {
        UUID vehicle = fleet.add("AVAILABLE", ORGANIZATION);

        service.open(command(vehicle, "P3", false, "COSMETIC_BODY"));

        assertThat(fleet.maintenanceCalls()).isEmpty();
    }

    @Test
    void d2ABlockingTicketOnAVehicleInUseKeepsTheTripRunning() {
        UUID vehicle = fleet.add("IN_USE", ORGANIZATION);

        OpenResult result = service.open(command(vehicle, "P1", true, "BRAKES"));

        assertThat(result.created()).isTrue();
        assertThat(fleet.maintenanceCalls())
                .as(
                        "WW-107 D-04: the trip is not interrupted, the block is applied after the return")
                .isEmpty();
        assertThat(service.hasUnresolvedBlockingTicket(vehicle))
                .as("the trip-end story asks this to move the vehicle afterwards")
                .isTrue();
    }

    @Test
    void d4ATicketOnARetiredVehicleIsRefusedAndNothingIsStored() {
        UUID vehicle = fleet.add("RETIRED", ORGANIZATION);

        assertThatThrownBy(() -> service.open(command(vehicle, "P1", true, "BRAKES")))
                .isInstanceOf(VehicleRetiredException.class);
        assertThat(tickets.size()).isZero();
        assertThat(fleet.maintenanceCalls()).isEmpty();
    }

    @Test
    void aTicketForAnUnknownVehicleIsRefused() {
        assertThatThrownBy(() -> service.open(command(UUID.randomUUID(), "P1", true, "BRAKES")))
                .isInstanceOf(TicketVehicleNotFoundException.class);
        assertThat(tickets.size()).isZero();
    }

    @Test
    void anInvalidCommandIsRefusedBeforeAnythingIsStoredOrChanged() {
        UUID vehicle = fleet.add("AVAILABLE", ORGANIZATION);

        assertThatThrownBy(() -> service.open(command(vehicle, "P9", true, "BRAKES")))
                .isInstanceOf(TicketValidationException.class);
        assertThat(tickets.size()).isZero();
        assertThat(fleet.maintenanceCalls()).isEmpty();
    }

    // --- duplicates: AC4 (BR6) ---

    @Test
    void br6ASecondRequestForTheSameVehicleAndCategoryReturnsTheExistingTicket() {
        UUID vehicle = fleet.add("AVAILABLE", ORGANIZATION);
        Ticket first = service.open(command(vehicle, "P1", true, "BRAKES")).ticket();

        OpenResult second = service.open(command(vehicle, "P3", false, "BRAKES"));

        assertThat(second.created()).isFalse();
        assertThat(second.ticket().id()).isEqualTo(first.id());
        assertThat(second.ticket().priority())
                .as("the stored ticket is not changed")
                .isEqualTo(first.priority());
        assertThat(tickets.size()).isEqualTo(1);
    }

    @Test
    void br6ADifferentCategoryOrADifferentVehicleIsADifferentTicket() {
        UUID a = fleet.add("AVAILABLE", ORGANIZATION);
        UUID b = fleet.add("AVAILABLE", ORGANIZATION);

        service.open(command(a, "P1", true, "BRAKES"));
        service.open(command(a, "P1", true, "MOTOR"));
        service.open(command(b, "P1", true, "BRAKES"));

        assertThat(tickets.size()).isEqualTo(3);
    }

    @Test
    void aRepeatedRequestRepairsAMissedBlockBecauseOpeningIsIdempotent() {
        // The ticket exists but the vehicle update was lost (separate transactions): a retry must
        // re-apply the block and still return the same ticket.
        UUID vehicle = fleet.add("AVAILABLE", ORGANIZATION);
        service.open(command(vehicle, "P1", true, "BRAKES"));
        fleet.maintenanceCalls().clear();

        OpenResult retry = service.open(command(vehicle, "P1", true, "BRAKES"));

        assertThat(retry.created()).isFalse();
        assertThat(fleet.maintenanceCalls()).containsExactly(vehicle);
    }

    @Test
    void aResolvedTicketDoesNotPreventANewOneForTheSameCategory() {
        UUID vehicle = fleet.add("AVAILABLE", ORGANIZATION);
        Ticket first = service.open(command(vehicle, "P1", true, "BRAKES")).ticket();
        tickets.update(resolved(first));

        OpenResult again = service.open(command(vehicle, "P1", true, "BRAKES"));

        assertThat(again.created()).isTrue();
        assertThat(again.ticket().id()).isNotEqualTo(first.id());
    }

    private static Ticket resolved(Ticket t) {
        return new Ticket(
                t.id(),
                t.vehicleId(),
                t.organizationId(),
                t.kind(),
                t.priority(),
                t.blocking(),
                t.faultCategory(),
                t.description(),
                TicketStatus.RESOLVED,
                t.assigneeSubject(),
                t.createdAt(),
                t.deadline(),
                t.createdBy(),
                t.version());
    }

    // --- assignment: US2 ---

    @Test
    void assigningToATechnicianMakesTheTicketAssignedAndBumpsItsVersion() {
        UUID vehicle = fleet.add("AVAILABLE", ORGANIZATION);
        Ticket open = service.open(command(vehicle, "P1", true, "BRAKES")).ticket();

        Ticket assigned = service.assign(open.id(), "carlos.mendes", open.version(), "ines.duarte");

        assertThat(assigned.status()).isEqualTo(TicketStatus.ASSIGNED);
        assertThat(assigned.assigneeSubject()).isEqualTo("carlos.mendes");
        assertThat(assigned.version()).isEqualTo(open.version() + 1);
    }

    @Test
    void aSubjectWithoutATechnicianMembershipIsRefusedAndTheTicketIsUnchanged() {
        UUID vehicle = fleet.add("AVAILABLE", ORGANIZATION);
        Ticket open = service.open(command(vehicle, "P1", true, "BRAKES")).ticket();

        assertThatThrownBy(() ->
                        service.assign(open.id(), "marta.oliveira", open.version(), "ines.duarte"))
                .isInstanceOf(NotATechnicianException.class);
        assertThatThrownBy(() -> service.assign(open.id(), "nobody", open.version(), "ines.duarte"))
                .isInstanceOf(NotATechnicianException.class);
        assertThat(tickets.findById(open.id()).orElseThrow().status()).isEqualTo(TicketStatus.OPEN);
    }

    @Test
    void aRetriedAssignmentToTheSameTechnicianIsIdempotent() {
        UUID vehicle = fleet.add("AVAILABLE", ORGANIZATION);
        Ticket open = service.open(command(vehicle, "P1", true, "BRAKES")).ticket();
        Ticket first = service.assign(open.id(), "carlos.mendes", open.version(), "ines.duarte");

        Ticket retry = service.assign(open.id(), "carlos.mendes", open.version(), "ines.duarte");

        assertThat(retry.id()).isEqualTo(first.id());
        assertThat(retry.assigneeSubject()).isEqualTo("carlos.mendes");
        assertThat(retry.version()).as("no duplicate history entry").isEqualTo(first.version());
    }

    @Test
    void aStaleVersionOnAnotherTechnicianIsAConflict() {
        UUID vehicle = fleet.add("AVAILABLE", ORGANIZATION);
        Ticket open = service.open(command(vehicle, "P1", true, "BRAKES")).ticket();
        service.assign(open.id(), "carlos.mendes", open.version(), "ines.duarte");

        assertThatThrownBy(() ->
                        service.assign(open.id(), "other.tech", open.version(), "ines.duarte"))
                .isInstanceOf(TicketVersionConflictException.class);
    }

    @Test
    void d5AnAssignedTicketCanBeReassignedWithTheCurrentVersion() {
        UUID vehicle = fleet.add("AVAILABLE", ORGANIZATION);
        Ticket open = service.open(command(vehicle, "P1", true, "BRAKES")).ticket();
        Ticket first = service.assign(open.id(), "carlos.mendes", open.version(), "ines.duarte");

        Ticket second = service.assign(open.id(), "other.tech", first.version(), "ines.duarte");

        assertThat(second.assigneeSubject()).isEqualTo("other.tech");
    }

    @Test
    void d5AnInProgressTicketCannotBeReassigned() {
        UUID vehicle = fleet.add("AVAILABLE", ORGANIZATION);
        Ticket open = service.open(command(vehicle, "P1", true, "BRAKES")).ticket();
        Ticket assigned = service.assign(open.id(), "carlos.mendes", open.version(), "ines.duarte");
        tickets.update(inProgress(assigned));
        long current = tickets.findById(open.id()).orElseThrow().version();

        assertThatThrownBy(() -> service.assign(open.id(), "other.tech", current, "ines.duarte"))
                .isInstanceOf(TicketNotAssignableException.class);
    }

    private static Ticket inProgress(Ticket t) {
        return new Ticket(
                t.id(),
                t.vehicleId(),
                t.organizationId(),
                t.kind(),
                t.priority(),
                t.blocking(),
                t.faultCategory(),
                t.description(),
                TicketStatus.IN_PROGRESS,
                t.assigneeSubject(),
                t.createdAt(),
                t.deadline(),
                t.createdBy(),
                t.version());
    }

    @Test
    void assigningAnUnknownTicketIsNotFound() {
        assertThatThrownBy(
                        () -> service.assign(UUID.randomUUID(), "carlos.mendes", 0, "ines.duarte"))
                .isInstanceOf(TicketNotFoundException.class);
    }

    // --- operator list: US3 ---

    @Test
    void theListIsOrderedByPriorityThenDeadlineThenIdAndOmitsResolvedTickets() {
        UUID v1 = fleet.add("AVAILABLE", ORGANIZATION);
        UUID v2 = fleet.add("AVAILABLE", ORGANIZATION);
        UUID v3 = fleet.add("AVAILABLE", ORGANIZATION);
        UUID v4 = fleet.add("AVAILABLE", ORGANIZATION);
        Ticket p3 = serviceAt(NOW).open(command(v1, "P3", false, "COSMETIC_BODY")).ticket();
        Ticket p2 = serviceAt(NOW).open(command(v2, "P2", true, "MOTOR")).ticket();
        Ticket p1Later =
                serviceAt(NOW.plusSeconds(60)).open(command(v3, "P1", true, "BRAKES")).ticket();
        Ticket p1Earlier = serviceAt(NOW).open(command(v4, "P1", true, "BATTERY")).ticket();
        Ticket done = serviceAt(NOW).open(command(v1, "P1", true, "SAFETY")).ticket();
        tickets.update(resolved(done));

        List<UUID> order = service.listUnresolved().stream().map(v -> v.ticket().id()).toList();

        assertThat(order).containsExactly(p1Earlier.id(), p1Later.id(), p2.id(), p3.id());
    }

    @Test
    void theListShowsTimeLeftFromTheServerClock() {
        UUID vehicle = fleet.add("AVAILABLE", ORGANIZATION);
        service.open(command(vehicle, "P1", true, "BRAKES"));

        TicketView view = serviceAt(NOW.plus(Duration.ofHours(1))).listUnresolved().get(0);

        assertThat(view.timeLeft()).isEqualTo(Duration.ofHours(3));
    }

    @Test
    void d1AnUnassignedTicketAtTheThresholdIsFlaggedAndAnAssignedOneIsNot() {
        UUID unassignedVehicle = fleet.add("AVAILABLE", ORGANIZATION);
        UUID assignedVehicle = fleet.add("AVAILABLE", ORGANIZATION);
        Ticket unassigned = service.open(command(unassignedVehicle, "P1", true, "BRAKES")).ticket();
        Ticket other = service.open(command(assignedVehicle, "P1", true, "MOTOR")).ticket();
        service.assign(other.id(), "carlos.mendes", other.version(), "ines.duarte");

        // Exactly one hour before both 4 h deadlines: 25% of the window.
        List<TicketView> views = serviceAt(NOW.plus(Duration.ofHours(3))).listUnresolved();

        assertThat(views).hasSize(2);
        assertThat(views)
                .filteredOn(v -> v.ticket().id().equals(unassigned.id()))
                .singleElement()
                .satisfies(v -> assertThat(v.nearDeadline()).isTrue());
        assertThat(views)
                .filteredOn(v -> v.ticket().id().equals(other.id()))
                .singleElement()
                .satisfies(v -> assertThat(v.nearDeadline()).as("already assigned").isFalse());
    }

    @Test
    void d1ATicketBeforeTheThresholdIsNotFlagged() {
        UUID vehicle = fleet.add("AVAILABLE", ORGANIZATION);
        service.open(command(vehicle, "P1", true, "BRAKES"));

        TicketView view = serviceAt(NOW.plus(Duration.ofHours(2))).listUnresolved().get(0);

        assertThat(view.nearDeadline()).isFalse();
    }

    // --- helper for WW-35 / WW-88 ---

    @Test
    void hasUnresolvedBlockingTicketIsFalseForCosmeticOnlyAndTrueForBlocking() {
        UUID cosmetic = fleet.add("AVAILABLE", ORGANIZATION);
        UUID blocking = fleet.add("AVAILABLE", ORGANIZATION);
        service.open(command(cosmetic, "P3", false, "COSMETIC_BODY"));
        service.open(command(blocking, "P1", true, "BRAKES"));

        assertThat(service.hasUnresolvedBlockingTicket(cosmetic)).isFalse();
        assertThat(service.hasUnresolvedBlockingTicket(blocking)).isTrue();
        assertThat(service.hasUnresolvedBlockingTicket(UUID.randomUUID())).isFalse();
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(doubles = {-0.1, 1.5, 25.0, Double.NaN})
    void aNearDeadlineFractionOutsideZeroToOneFailsAtStartupNotOnEveryList(double fraction) {
        assertThatThrownBy(() ->
                        new TicketService(
                                tickets,
                                fleet,
                                memberships,
                                Clock.fixed(NOW, ZoneOffset.UTC),
                                SlaPolicy.defaults(),
                                fraction))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void d2ABlockingTicketAsksFleetToMoveOnlyAVehicleThatIsNotInUse() {
        UUID free = fleet.add("AVAILABLE", ORGANIZATION);

        service.open(command(free, "P1", true, "BRAKES"));

        assertThat(fleet.unlessInUseCalls()).containsExactly(free);
        assertThat(fleet.maintenanceCalls()).containsExactly(free);
    }

    // --- escalation by a repeated request (D8) ---

    @Test
    void d8ABlockingRepeatOfANonBlockingTicketEscalatesItAndTakesTheVehicleOutOfService() {
        UUID vehicle = fleet.add("AVAILABLE", ORGANIZATION);
        Ticket first = service.open(command(vehicle, "P3", false, "BRAKES")).ticket();
        assertThat(fleet.maintenanceCalls()).isEmpty();

        OpenResult second = service.open(command(vehicle, "P1", true, "BRAKES"));

        assertThat(second.created()).isFalse();
        assertThat(second.escalated()).isTrue();
        assertThat(second.ticket().id()).isEqualTo(first.id());
        assertThat(second.ticket().priority()).isEqualTo(Priority.P1);
        assertThat(second.ticket().blocking()).isTrue();
        assertThat(second.ticket().deadline()).isEqualTo(NOW.plus(Duration.ofHours(4)));
        assertThat(second.ticket().version()).isEqualTo(first.version() + 1);
        assertThat(tickets.size()).isEqualTo(1);
        assertThat(tickets.findById(first.id()).orElseThrow().priority()).isEqualTo(Priority.P1);
        assertThat(fleet.maintenanceCalls()).containsExactly(vehicle);
    }

    @Test
    void d8AWeakerRepeatIsNotEscalationAndWritesNothing() {
        UUID vehicle = fleet.add("AVAILABLE", ORGANIZATION);
        Ticket first = service.open(command(vehicle, "P1", true, "BRAKES")).ticket();

        OpenResult second = service.open(command(vehicle, "P3", false, "BRAKES"));

        assertThat(second.escalated()).isFalse();
        assertThat(second.ticket()).isEqualTo(first);
        assertThat(second.ticket().version()).isEqualTo(first.version());
    }

    @Test
    void d8AnEscalatedAssignedTicketKeepsItsTechnician() {
        UUID vehicle = fleet.add("AVAILABLE", ORGANIZATION);
        Ticket first = service.open(command(vehicle, "P3", false, "MOTOR")).ticket();
        service.assign(first.id(), "carlos.mendes", first.version(), "ines.duarte");

        OpenResult again = service.open(command(vehicle, "P2", true, "MOTOR"));

        assertThat(again.escalated()).isTrue();
        assertThat(again.ticket().status()).isEqualTo(TicketStatus.ASSIGNED);
        assertThat(again.ticket().assigneeSubject()).isEqualTo("carlos.mendes");
    }

    @Test
    void d8AnEscalationOnAVehicleInUseStillLeavesTheTripAlone() {
        UUID vehicle = fleet.add("IN_USE", ORGANIZATION);
        service.open(command(vehicle, "P3", false, "BRAKES"));

        OpenResult again = service.open(command(vehicle, "P1", true, "BRAKES"));

        assertThat(again.escalated()).isTrue();
        assertThat(fleet.maintenanceCalls()).isEmpty();
    }

    @Test
    void d8AnEscalatedTicketIsNearItsDeadlineByTheWindowOfItsNewPriority() {
        UUID vehicle = fleet.add("AVAILABLE", ORGANIZATION);
        service.open(command(vehicle, "P3", false, "BRAKES"));
        TicketService later = serviceAt(NOW.plus(Duration.ofHours(30)));

        later.open(command(vehicle, "P1", true, "BRAKES"));

        // 4 h are left of a 4 h window: not near. Measured from the original creation it would be 4
        // of 34 h.
        assertThat(later.listUnresolved().get(0).nearDeadline()).isFalse();
    }

    // --- technician scope ---

    @Test
    void aTechnicianOutsideTheOperatorOrganizationCannotBeAssigned() {
        UUID vehicle = fleet.add("AVAILABLE", ORGANIZATION);
        Ticket ticket = service.open(command(vehicle, "P2", false, "BRAKES")).ticket();

        assertThatThrownBy(() ->
                        service.assign(ticket.id(), "client.tech", ticket.version(), "ines.duarte"))
                .isInstanceOf(NotATechnicianException.class);
        assertThat(tickets.findById(ticket.id()).orElseThrow().assigneeSubject()).isNull();
    }

    // --- the vehicle is busy: nothing is saved, the request fails retryably (W116-F-10, F-26/E6)
    // ---

    @Test
    void whenTheVehicleCannotBeBlockedNoTicketIsSavedAndARepeatOpensAndBlocks() {
        UUID vehicle = fleet.add("AVAILABLE", ORGANIZATION);
        fleet.failNextGuardedMoves(1);

        assertThatThrownBy(() -> service.open(command(vehicle, "P1", true, "BRAKES")))
                .isInstanceOf(VehicleBusyException.class);
        assertThat(tickets.size())
                .as(
                        "ticket and block are one transaction: no blocking ticket on an available vehicle")
                .isZero();
        assertThat(fleet.maintenanceCalls()).isEmpty();

        OpenResult retry = service.open(command(vehicle, "P1", true, "BRAKES"));

        assertThat(retry.created()).isTrue();
        assertThat(tickets.size()).isEqualTo(1);
        assertThat(fleet.maintenanceCalls()).containsExactly(vehicle);
    }

    @Test
    void anEscalationWhoseBlockFailsLeavesTheTicketAsItWas() {
        UUID vehicle = fleet.add("AVAILABLE", ORGANIZATION);
        Ticket first = service.open(command(vehicle, "P3", false, "BRAKES")).ticket();
        fleet.failNextGuardedMoves(1);

        assertThatThrownBy(() -> service.open(command(vehicle, "P1", true, "BRAKES")))
                .isInstanceOf(VehicleBusyException.class);

        Ticket stored = tickets.findById(first.id()).orElseThrow();
        assertThat(stored.priority()).isEqualTo(first.priority());
        assertThat(stored.blocking()).isFalse();
        assertThat(stored.version()).isEqualTo(first.version());
    }

    @Test
    void openingReadsTheVehicleWithItsRowLockedInsideTheTicketTransaction() {
        UUID vehicle = fleet.add("AVAILABLE", ORGANIZATION);

        service.open(command(vehicle, "P1", true, "BRAKES"));

        assertThat(fleet.lockedReads()).containsExactly(vehicle);
        assertThat(fleet.lockedReadsInsideTransaction())
                .as("the organization and RETIRED are read after the maintenance lock, not before")
                .isEqualTo(1);
    }

    // --- a lost race on the service path ---

    @Test
    void aLostRaceWhoseWinnerIsGoneIsReportedAsTheConflictNotAsAnotherTicket() {
        UUID vehicle = fleet.add("AVAILABLE", ORGANIZATION);
        InMemoryTicketRepository racing =
                new InMemoryTicketRepository() {
                    @Override
                    public synchronized Ticket insert(Ticket ticket) {
                        // The winner committed and was resolved before this request re-read it.
                        throw new UnresolvedTicketExistsException();
                    }
                };
        TicketService racingService =
                new TicketService(
                        racing,
                        fleet,
                        memberships,
                        Clock.fixed(NOW, ZoneOffset.UTC),
                        SlaPolicy.defaults(),
                        0.25);

        assertThatThrownBy(() -> racingService.open(command(vehicle, "P1", true, "BRAKES")))
                .isInstanceOf(UnresolvedTicketExistsException.class);
        assertThat(racing.size()).isZero();
        assertThat(fleet.maintenanceCalls()).isEmpty();
    }

    // --- an escalation that cannot be stored must not look like a success ---

    @Test
    void anEscalationThatKeepsLosingTheVersionRaceIsAConflictNotASilentSuccess() {
        UUID vehicle = fleet.add("AVAILABLE", ORGANIZATION);
        service.open(command(vehicle, "P3", false, "BRAKES"));
        InMemoryTicketRepository contended =
                new InMemoryTicketRepository() {
                    @Override
                    public synchronized Ticket update(Ticket ticket) {
                        throw new TicketVersionConflictException(ticket.version() + 1);
                    }
                };
        Ticket stored = tickets.findUnresolved(vehicle, "BRAKES").orElseThrow();
        contended.insert(stored);
        TicketService contendedService =
                new TicketService(
                        contended,
                        fleet,
                        memberships,
                        Clock.fixed(NOW, ZoneOffset.UTC),
                        SlaPolicy.defaults(),
                        0.25);

        assertThatThrownBy(() -> contendedService.open(command(vehicle, "P1", true, "BRAKES")))
                .isInstanceOf(TicketVersionConflictException.class);
        assertThat(fleet.maintenanceCalls()).as("the vehicle was not blocked").isEmpty();
    }

    @Test
    void anEscalationWhoseTicketWasResolvedMeanwhileIsARetryableConflict() {
        UUID vehicle = fleet.add("AVAILABLE", ORGANIZATION);
        service.open(command(vehicle, "P3", false, "BRAKES"));
        InMemoryTicketRepository resolving =
                new InMemoryTicketRepository() {
                    @Override
                    public synchronized Ticket update(Ticket ticket) {
                        super.update(resolved(ticket));
                        throw new TicketVersionConflictException(ticket.version() + 1);
                    }
                };
        resolving.insert(tickets.findUnresolved(vehicle, "BRAKES").orElseThrow());
        TicketService racing =
                new TicketService(
                        resolving,
                        fleet,
                        memberships,
                        Clock.fixed(NOW, ZoneOffset.UTC),
                        SlaPolicy.defaults(),
                        0.25);

        assertThatThrownBy(() -> racing.open(command(vehicle, "P1", true, "BRAKES")))
                .isInstanceOf(UnresolvedTicketExistsException.class);
    }

    // --- the snapshot can be stale in both directions ---

    @Test
    void aSnapshotThatSaysInUseDoesNotSkipTheBlockWhenTheTripHasEndedMeanwhile() {
        UUID vehicle = fleet.add("AVAILABLE", ORGANIZATION);
        fleet.staleOnce(vehicle, "IN_USE"); // read as in use, the trip ends before the block

        service.open(command(vehicle, "P1", true, "BRAKES"));

        assertThat(fleet.unlessInUseCalls())
                .as("the guarded move decides, not the old snapshot")
                .containsExactly(vehicle);
        assertThat(fleet.maintenanceCalls()).containsExactly(vehicle);
    }

    @Test
    void anAssignmentThatLostTheVersionRaceToTheSameAssignmentIsAnsweredWithTheCurrentTicket() {
        UUID vehicle = fleet.add("AVAILABLE", ORGANIZATION);
        Ticket first = service.open(command(vehicle, "P2", false, "MOTOR")).ticket();
        InMemoryTicketRepository racing =
                new InMemoryTicketRepository() {
                    @Override
                    public synchronized Ticket update(Ticket ticket) {
                        // The identical request committed first; this one then sees the conflict.
                        super.update(ticket);
                        throw new TicketVersionConflictException(ticket.version() + 1);
                    }
                };
        racing.insert(first);
        TicketService racingService =
                new TicketService(
                        racing,
                        fleet,
                        memberships,
                        Clock.fixed(NOW, ZoneOffset.UTC),
                        SlaPolicy.defaults(),
                        0.25);

        Ticket answered =
                racingService.assign(first.id(), "carlos.mendes", first.version(), "ines.duarte");

        assertThat(answered.status()).isEqualTo(TicketStatus.ASSIGNED);
        assertThat(answered.assigneeSubject()).isEqualTo("carlos.mendes");
    }

    @Test
    void anAssignmentThatLostTheVersionRaceToADifferentAssignmentIsStillAConflict() {
        UUID vehicle = fleet.add("AVAILABLE", ORGANIZATION);
        Ticket first = service.open(command(vehicle, "P2", false, "MOTOR")).ticket();
        InMemoryTicketRepository racing =
                new InMemoryTicketRepository() {
                    @Override
                    public synchronized Ticket update(Ticket ticket) {
                        super.update(findById(ticket.id()).orElseThrow().assignTo("other.tech"));
                        throw new TicketVersionConflictException(ticket.version() + 1);
                    }
                };
        racing.insert(first);
        TicketService racingService =
                new TicketService(
                        racing,
                        fleet,
                        memberships,
                        Clock.fixed(NOW, ZoneOffset.UTC),
                        SlaPolicy.defaults(),
                        0.25);

        assertThatThrownBy(() ->
                        racingService.assign(
                                first.id(), "carlos.mendes", first.version(), "ines.duarte"))
                .isInstanceOf(TicketVersionConflictException.class);
    }
}
