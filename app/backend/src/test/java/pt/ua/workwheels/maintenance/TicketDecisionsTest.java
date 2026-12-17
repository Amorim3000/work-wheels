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
import pt.ua.workwheels.maintenance.support.FakeVehicles;
import pt.ua.workwheels.maintenance.support.InMemoryTicketRepository;
import pt.ua.workwheels.organization.api.Membership;
import pt.ua.workwheels.organization.api.MembershipService;
import pt.ua.workwheels.organization.api.Role;

/**
 * The Product Owner's decisions on WW-116 (PR #84, 2026-12-07 and 2026-12-09) are fixed behaviour,
 * not settings: D2 follows WW-107 D-04 (a trip is not interrupted), D8 escalates a stricter repeat,
 * and W116-F-23 leaves the blocking flag to the operator (the server never derives it from the
 * category).
 */
class TicketDecisionsTest {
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

                @Override
                public boolean isDeactivated(String subject) {
                    return false;
                }
            };

    private final TicketService service =
            new TicketService(
                    tickets,
                    fleet,
                    memberships,
                    Clock.fixed(NOW, ZoneOffset.UTC),
                    SlaPolicy.defaults(),
                    0.25);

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

    // --- D2: a blocking ticket on a vehicle in use ---

    @Test
    void d2ABlockingTicketLeavesAVehicleInUseAloneAndAsksTheGuardedMove() {
        UUID vehicle = fleet.add("IN_USE", null);

        service.open(repair(vehicle, "P1", true, "BRAKES"));

        assertThat(fleet.unlessInUseCalls()).containsExactly(vehicle);
        assertThat(fleet.maintenanceCalls()).isEmpty();
    }

    @Test
    void d2ANonBlockingTicketLeavesAVehicleInUseAlone() {
        UUID vehicle = fleet.add("IN_USE", null);

        service.open(repair(vehicle, "P3", false, "COSMETIC_BODY"));

        assertThat(fleet.maintenanceCalls()).isEmpty();
        assertThat(fleet.unlessInUseCalls()).isEmpty();
    }

    // --- D8: a stricter repeat request ---

    @Test
    void d8EscalateRaisesTheExistingTicketAndBlocksTheVehicle() {
        UUID vehicle = fleet.add("AVAILABLE", null);
        service.open(repair(vehicle, "P3", false, "BRAKES"));

        OpenResult again = service.open(repair(vehicle, "P1", true, "BRAKES"));

        assertThat(again.escalated()).isTrue();
        assertThat(again.ticket().priority()).isEqualTo(Priority.P1);
        assertThat(again.ticket().blocking()).isTrue();
        assertThat(fleet.unlessInUseCalls()).containsExactly(vehicle);
    }

    @Test
    void d8AnIdenticalRepeatReappliesTheBlockOfABlockingTicket() {
        UUID vehicle = fleet.add("AVAILABLE", null);
        service.open(repair(vehicle, "P2", true, "MOTOR"));
        fleet.unlessInUseCalls().clear();

        service.open(repair(vehicle, "P2", true, "MOTOR"));

        assertThat(fleet.unlessInUseCalls())
                .as("a retry repairs a lost vehicle update")
                .containsExactly(vehicle);
    }

    // --- W116-F-23: the severity of the category ---

    @Test
    void theOperatorMayOpenANonBlockingBrakesTicket() {
        UUID vehicle = fleet.add("AVAILABLE", null);

        OpenResult result = service.open(repair(vehicle, "P2", false, "BRAKES"));

        assertThat(result.ticket().blocking()).isFalse();
        assertThat(fleet.unlessInUseCalls()).isEmpty();
    }

    @Test
    void theServerDoesNotDeriveBlockingFromAnUnknownCategory() {
        UUID vehicle = fleet.add("AVAILABLE", null);

        OpenResult result = service.open(repair(vehicle, "P2", false, "UNKNOWN"));

        assertThat(result.ticket().blocking()).isFalse();
        assertThat(fleet.unlessInUseCalls()).isEmpty();
    }

    @Test
    void aRelocationIsNeverMadeBlockingByTheServer() {
        UUID vehicle = fleet.add("AVAILABLE", null);

        OpenResult result =
                service.open(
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
