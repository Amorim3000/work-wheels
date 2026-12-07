package pt.ua.workwheels.maintenance;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import pt.ua.workwheels.maintenance.application.OpenResult;
import pt.ua.workwheels.maintenance.application.OpenTicketCommand;
import pt.ua.workwheels.maintenance.application.TicketService;
import pt.ua.workwheels.maintenance.domain.Priority;
import pt.ua.workwheels.maintenance.domain.SlaPolicy;
import pt.ua.workwheels.maintenance.domain.TicketPolicy;
import pt.ua.workwheels.maintenance.domain.TicketPolicy.InUseVehicle;
import pt.ua.workwheels.maintenance.domain.TicketPolicy.StricterRepeat;
import pt.ua.workwheels.maintenance.support.FakeVehicles;
import pt.ua.workwheels.maintenance.support.InMemoryTicketRepository;
import pt.ua.workwheels.organization.api.Membership;
import pt.ua.workwheels.organization.api.MembershipService;
import pt.ua.workwheels.organization.api.Role;

/**
 * The open product decisions of WW-116 are settings, not code: each alternative is pinned here, so
 * flipping a setting (work-wheels.maintenance.in-use-vehicle, stricter-repeat,
 * enforce-category-severity) is a safe, tested change and the defaults are the documented choices
 * (D2, D8, W116-F-23).
 */
class TicketPolicyTest {
    private static final Instant NOW = Instant.parse("2026-12-07T09:00:00Z");

    private final InMemoryTicketRepository tickets = new InMemoryTicketRepository();
    private final FakeVehicles fleet = new FakeVehicles();
    private final MembershipService memberships =
            new MembershipService() {
                @Override
                public List<Membership> findBySubject(String subject) {
                    return List.of();
                }

                @Override
                public List<Membership> findOperatorMembersByRole(Role role) {
                    return List.of();
                }

                @Override
                public Membership requireMembership(String subject, UUID organizationId) {
                    throw new UnsupportedOperationException();
                }
            };

    private TicketService with(TicketPolicy policy) {
        return new TicketService(
                tickets,
                fleet,
                memberships,
                Clock.fixed(NOW, ZoneOffset.UTC),
                SlaPolicy.defaults(),
                0.25,
                policy);
    }

    private static OpenTicketCommand repair(
            UUID vehicle, String priority, boolean blocking, String category) {
        return new OpenTicketCommand(
                vehicle,
                "REPAIR",
                priority,
                blocking,
                category,
                "Something is wrong",
                "ines.duarte");
    }

    // --- the documented defaults ---

    @Test
    void theDefaultsAreTheDocumentedDecisions() {
        TicketPolicy defaults = TicketPolicy.defaults();

        assertThat(defaults.inUseVehicle()).as("D2").isEqualTo(InUseVehicle.KEEP_TRIP);
        assertThat(defaults.stricterRepeat()).as("D8").isEqualTo(StricterRepeat.ESCALATE);
        assertThat(defaults.enforceCategorySeverity())
                .as("W116-F-23: the operator chooses")
                .isFalse();
    }

    // --- D2: a blocking ticket on a vehicle in use ---

    @Test
    void d2KeepTripLeavesAVehicleInUseAloneAndAsksTheGuardedMove() {
        UUID vehicle = fleet.add("IN_USE", null);

        with(TicketPolicy.defaults()).open(repair(vehicle, "P1", true, "BRAKES"));

        assertThat(fleet.unlessInUseCalls()).containsExactly(vehicle);
        assertThat(fleet.maintenanceCalls()).isEmpty();
    }

    @Test
    void d2MoveNowTakesAVehicleInUseOutOfServiceAtOnce() {
        UUID vehicle = fleet.add("IN_USE", null);

        with(new TicketPolicy(InUseVehicle.MOVE_NOW, StricterRepeat.ESCALATE, false))
                .open(repair(vehicle, "P1", true, "BRAKES"));

        assertThat(fleet.maintenanceCalls()).containsExactly(vehicle);
        assertThat(fleet.unlessInUseCalls()).isEmpty();
    }

    @Test
    void d2MoveNowStillLeavesANonBlockingTicketAlone() {
        UUID vehicle = fleet.add("IN_USE", null);

        with(new TicketPolicy(InUseVehicle.MOVE_NOW, StricterRepeat.ESCALATE, false))
                .open(repair(vehicle, "P3", false, "COSMETIC_BODY"));

        assertThat(fleet.maintenanceCalls()).isEmpty();
        assertThat(fleet.unlessInUseCalls()).isEmpty();
    }

    // --- D8: a stricter repeat request ---

    @Test
    void d8EscalateRaisesTheExistingTicketAndBlocksTheVehicle() {
        UUID vehicle = fleet.add("AVAILABLE", null);
        TicketService service = with(TicketPolicy.defaults());
        service.open(repair(vehicle, "P3", false, "BRAKES"));

        OpenResult again = service.open(repair(vehicle, "P1", true, "BRAKES"));

        assertThat(again.escalated()).isTrue();
        assertThat(again.ticket().priority()).isEqualTo(Priority.P1);
        assertThat(again.ticket().blocking()).isTrue();
        assertThat(fleet.unlessInUseCalls()).containsExactly(vehicle);
    }

    @Test
    void d8KeepExistingReturnsTheStoredTicketUnchangedAndDoesNotBlockTheVehicle() {
        UUID vehicle = fleet.add("AVAILABLE", null);
        TicketService service =
                with(new TicketPolicy(InUseVehicle.KEEP_TRIP, StricterRepeat.KEEP_EXISTING, false));
        OpenResult first = service.open(repair(vehicle, "P3", false, "BRAKES"));

        OpenResult again = service.open(repair(vehicle, "P1", true, "BRAKES"));

        assertThat(again.created()).isFalse();
        assertThat(again.escalated()).isFalse();
        assertThat(again.ticket()).isEqualTo(first.ticket());
        assertThat(tickets.findUnresolved(vehicle, "BRAKES").orElseThrow().priority())
                .isEqualTo(Priority.P3);
        assertThat(fleet.unlessInUseCalls()).isEmpty();
        assertThat(tickets.size()).isEqualTo(1);
    }

    @Test
    void d8KeepExistingStillReappliesTheBlockOfAnAlreadyBlockingTicket() {
        UUID vehicle = fleet.add("AVAILABLE", null);
        TicketService service =
                with(new TicketPolicy(InUseVehicle.KEEP_TRIP, StricterRepeat.KEEP_EXISTING, false));
        service.open(repair(vehicle, "P2", true, "MOTOR"));
        fleet.unlessInUseCalls().clear();

        service.open(repair(vehicle, "P2", true, "MOTOR"));

        assertThat(fleet.unlessInUseCalls())
                .as("a retry repairs a lost vehicle update")
                .containsExactly(vehicle);
    }

    // --- W116-F-23: the severity of the category ---

    @Test
    void byDefaultTheOperatorMayOpenANonBlockingBrakesTicket() {
        UUID vehicle = fleet.add("AVAILABLE", null);

        OpenResult result =
                with(TicketPolicy.defaults()).open(repair(vehicle, "P2", false, "BRAKES"));

        assertThat(result.ticket().blocking()).isFalse();
        assertThat(fleet.unlessInUseCalls()).isEmpty();
    }

    @Test
    void enforcingTheCategorySeverityMakesABlockingCategoryBlockWhateverTheFlagSays() {
        UUID vehicle = fleet.add("AVAILABLE", null);

        OpenResult result =
                with(new TicketPolicy(InUseVehicle.KEEP_TRIP, StricterRepeat.ESCALATE, true))
                        .open(repair(vehicle, "P2", false, "BRAKES"));

        assertThat(result.ticket().blocking()).isTrue();
        assertThat(fleet.unlessInUseCalls()).containsExactly(vehicle);
    }

    @Test
    void enforcingTheCategorySeverityTreatsUnknownAsBlockingButNotACosmeticCategory() {
        UUID unknown = fleet.add("AVAILABLE", null);
        UUID cosmetic = fleet.add("AVAILABLE", null);
        TicketService service =
                with(new TicketPolicy(InUseVehicle.KEEP_TRIP, StricterRepeat.ESCALATE, true));

        assertThat(service.open(repair(unknown, "P2", false, "UNKNOWN")).ticket().blocking())
                .isTrue();
        assertThat(service.open(repair(cosmetic, "P3", false, "COSMETIC_BODY")).ticket().blocking())
                .isFalse();
    }

    @Test
    void enforcingTheCategorySeverityDoesNotTouchARelocation() {
        UUID vehicle = fleet.add("AVAILABLE", null);

        OpenResult result =
                with(new TicketPolicy(InUseVehicle.KEEP_TRIP, StricterRepeat.ESCALATE, true))
                        .open(
                                new OpenTicketCommand(
                                        vehicle,
                                        "RELOCATION",
                                        "P3",
                                        false,
                                        "RELOCATION",
                                        "Move it",
                                        "ines.duarte"));

        assertThat(result.ticket().blocking()).isFalse();
    }
}
