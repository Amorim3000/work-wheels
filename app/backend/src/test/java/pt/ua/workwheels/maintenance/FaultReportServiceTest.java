package pt.ua.workwheels.maintenance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import pt.ua.workwheels.maintenance.application.FaultReportCommand;
import pt.ua.workwheels.maintenance.application.FaultReportResult;
import pt.ua.workwheels.maintenance.application.FaultReportService;
import pt.ua.workwheels.maintenance.application.TicketService;
import pt.ua.workwheels.maintenance.domain.FieldError;
import pt.ua.workwheels.maintenance.domain.SlaPolicy;
import pt.ua.workwheels.maintenance.domain.Ticket;
import pt.ua.workwheels.maintenance.domain.TicketStatus;
import pt.ua.workwheels.maintenance.domain.TicketValidationException;
import pt.ua.workwheels.maintenance.domain.TicketVehicleNotFoundException;
import pt.ua.workwheels.maintenance.support.FakeVehicles;
import pt.ua.workwheels.maintenance.support.InMemoryTicketRepository;
import pt.ua.workwheels.organization.api.Membership;
import pt.ua.workwheels.organization.api.MembershipService;
import pt.ua.workwheels.organization.api.TenantContext;
import pt.ua.workwheels.organization.api.TenantContext.Scope;

/**
 * WW-32 rules against in-memory ports and a fixed clock. Expected priorities and deadlines are
 * written out from W28-D1 and the SLA table, not read from the code under test. Row-level security
 * and the real routes are covered by {@code FaultReportApiIT}.
 */
class FaultReportServiceTest {
    private static final Instant NOW = Instant.parse("2026-12-13T09:00:00Z");
    private static final UUID MINE = UUID.randomUUID();
    private static final UUID OTHER = UUID.randomUUID();

    private final InMemoryTicketRepository tickets = new InMemoryTicketRepository();
    private final FakeVehicles fleet = new FakeVehicles(tickets::inTransaction);
    private final MembershipService memberships =
            new MembershipService() {
                @Override
                public List<Membership> findBySubject(String subject) {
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
    private final FaultReportService reports =
            new FaultReportService(
                    fleet,
                    new TicketService(
                            tickets,
                            fleet,
                            memberships,
                            Clock.fixed(NOW, ZoneOffset.UTC),
                            SlaPolicy.defaults(),
                            0.25));

    private static <T> T asEmployeeOf(UUID organization, Supplier<T> work) {
        return TenantContext.call(Scope.of(organization), work);
    }

    private FaultReportResult report(UUID vehicle, String category, String note) {
        return asEmployeeOf(
                MINE,
                () ->
                        reports.report(
                                new FaultReportCommand(
                                        identifier(vehicle), category, note, "marta.oliveira")));
    }

    private String identifier(UUID vehicle) {
        return fleet.findById(vehicle).orElseThrow().identifier();
    }

    // --- AC1: a report opens a ticket and returns its reference and the vehicle identifier ---

    @Test
    void ac1AReportOpensARepairTicketByTheEmployeeAndReturnsItsReferenceAndTheVehicle() {
        UUID bike = fleet.add("AVAILABLE", MINE);

        FaultReportResult result = report(bike, "BRAKES", "  The front brake does not grip.  ");

        assertThat(result.created()).isTrue();
        assertThat(result.vehicleIdentifier()).isEqualTo(identifier(bike));
        Ticket ticket = tickets.findById(result.ticket().id()).orElseThrow();
        assertThat(ticket.vehicleId()).isEqualTo(bike);
        assertThat(ticket.kind().name()).isEqualTo("REPAIR");
        assertThat(ticket.faultCategory()).isEqualTo("BRAKES");
        assertThat(ticket.createdBy()).isEqualTo("marta.oliveira");
        assertThat(ticket.status()).isEqualTo(TicketStatus.OPEN);
        assertThat(ticket.description())
                .isEqualTo("Reported by an employee: The front brake does not grip.");
    }

    @Test
    void ac1TheNoteIsOptional() {
        UUID bike = fleet.add("AVAILABLE", MINE);

        FaultReportResult result = report(bike, "COSMETIC_BODY", null);

        assertThat(result.ticket().description())
                .isEqualTo("Reported by an employee, with no note.");
    }

    // --- AC2: severity from the catalogue, priority from W28-D1; the employee chooses neither ---

    @ParameterizedTest
    @CsvSource({
        "BRAKES,true,P1,4,MAINTENANCE",
        "SAFETY,true,P1,4,MAINTENANCE",
        "UNKNOWN,true,P1,4,MAINTENANCE",
        "BATTERY,true,P2,24,MAINTENANCE",
        "MOTOR,true,P2,24,MAINTENANCE",
        "COSMETIC_BODY,false,P3,72,AVAILABLE",
        "COSMETIC_SADDLE,false,P3,72,AVAILABLE"
    })
    void ac2ABlockingCategoryTakesTheVehicleOutOfServiceAndACosmeticOneOnlyOpensATicket(
            String category, boolean blocking, String priority, long hours, String state) {
        UUID bike = fleet.add("AVAILABLE", MINE);

        Ticket ticket = report(bike, category, "note").ticket();

        assertThat(ticket.blocking()).isEqualTo(blocking);
        assertThat(ticket.priority().name()).isEqualTo(priority);
        assertThat(ticket.deadline()).isEqualTo(NOW.plus(Duration.ofHours(hours)));
        assertThat(fleet.state(bike)).isEqualTo(state);
    }

    // --- AC3: a blocking fault during a trip does not interrupt it (D-04) ---

    @Test
    void ac3ABlockingFaultOnAVehicleInUseOpensTheTicketButLeavesTheTripRunning() {
        UUID bike = fleet.add("IN_USE", MINE);

        Ticket ticket = report(bike, "BRAKES", "Brakes are soft").ticket();

        assertThat(ticket.blocking()).isTrue();
        assertThat(fleet.state(bike)).isEqualTo("IN_USE");
    }

    // --- AC5: the same unresolved fault again does not open a second ticket ---

    @Test
    void ac5ReportingTheSameUnresolvedFaultAgainReturnsTheExistingTicket() {
        UUID bike = fleet.add("AVAILABLE", MINE);
        FaultReportResult first = report(bike, "BATTERY", "Does not charge");

        FaultReportResult again = report(bike, "BATTERY", "Still does not charge");

        assertThat(again.created()).isFalse();
        assertThat(again.escalated()).isFalse();
        assertThat(again.ticket().id()).isEqualTo(first.ticket().id());
        assertThat(tickets.findUnresolved(bike, "BATTERY")).isPresent();
        assertThat(asEmployeeOf(MINE, () -> tickets.findAllUnresolved())).hasSize(1);
    }

    @Test
    void ac5ADifferentCategoryOnTheSameVehicleIsADifferentFault() {
        UUID bike = fleet.add("AVAILABLE", MINE);
        FaultReportResult brakes = report(bike, "BRAKES", null);

        FaultReportResult body = report(bike, "COSMETIC_BODY", null);

        assertThat(body.created()).isTrue();
        assertThat(body.ticket().id()).isNotEqualTo(brakes.ticket().id());
    }

    // --- AC6: vehicles of another organization cannot be reported ---

    @Test
    void ac6AVehicleOfAnotherOrganizationIsAnsweredAsNotFoundAndNothingIsOpened() {
        UUID theirs = fleet.add("AVAILABLE", OTHER);

        assertThatThrownBy(() -> report(theirs, "BRAKES", null))
                .isInstanceOf(TicketVehicleNotFoundException.class);
        assertThat(tickets.findUnresolved(theirs, "BRAKES")).isEmpty();
        assertThat(fleet.state(theirs)).isEqualTo("AVAILABLE");
    }

    @Test
    void ac6AnUnallocatedVehicleIsNotTheEmployeesEither() {
        UUID unallocated = fleet.add("AVAILABLE", (UUID) null);

        assertThatThrownBy(() -> report(unallocated, "BRAKES", null))
                .isInstanceOf(TicketVehicleNotFoundException.class);
        assertThat(tickets.findUnresolved(unallocated, "BRAKES")).isEmpty();
    }

    @Test
    void ac6WithNoTenantScopeNothingCanBeReported() {
        UUID bike = fleet.add("AVAILABLE", MINE);

        assertThatThrownBy(() ->
                        reports.report(
                                new FaultReportCommand(identifier(bike), "BRAKES", null, "nobody")))
                .isInstanceOf(TicketVehicleNotFoundException.class);
        assertThat(tickets.findUnresolved(bike, "BRAKES")).isEmpty();
    }

    @Test
    void anUnknownIdentifierIsNotFound() {
        assertThatThrownBy(() ->
                        asEmployeeOf(
                                MINE,
                                () ->
                                        reports.report(
                                                new FaultReportCommand(
                                                        "NO-SUCH-BIKE",
                                                        "BRAKES",
                                                        null,
                                                        "marta.oliveira"))))
                .isInstanceOf(TicketVehicleNotFoundException.class);
    }

    // --- input validation ---

    @Test
    void missingVehicleUnknownCategoryAndATooLongNoteAreReportedTogether() {
        String tooLong = "x".repeat(FaultReportService.MAX_NOTE + 1);

        assertThatThrownBy(() ->
                        asEmployeeOf(
                                MINE,
                                () ->
                                        reports.report(
                                                new FaultReportCommand(
                                                        " ", "LOOSE_BELL", tooLong, "m"))))
                .isInstanceOfSatisfying(
                        TicketValidationException.class,
                        e ->
                                assertThat(e.fields().stream().map(FieldError::field))
                                        .containsExactlyInAnyOrder(
                                                "vehicleIdentifier", "faultCategory", "note"));
    }

    @Test
    void aNoteOfExactlyTheLimitIsAccepted() {
        UUID bike = fleet.add("AVAILABLE", MINE);

        FaultReportResult result = report(bike, "MOTOR", "y".repeat(FaultReportService.MAX_NOTE));

        assertThat(result.created()).isTrue();
    }
}
