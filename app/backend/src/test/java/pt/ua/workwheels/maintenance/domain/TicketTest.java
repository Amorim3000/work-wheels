package pt.ua.workwheels.maintenance.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

/** Pure domain rules of a ticket (no Spring). Expected values are written from the spec. */
class TicketTest {
    private static final Instant NOW = Instant.parse("2026-12-07T09:00:00Z");
    private static final UUID VEHICLE = UUID.randomUUID();
    private static final UUID ORGANIZATION = UUID.randomUUID();

    private static Ticket open(String kind, String priority, boolean blocking) {
        return Ticket.open(
                VEHICLE,
                ORGANIZATION,
                kind,
                priority,
                blocking,
                "BRAKES",
                "Rear brake squeals",
                "ines.duarte",
                NOW,
                SlaPolicy.defaults());
    }

    private static Ticket inState(TicketStatus status, String assignee) {
        return new Ticket(
                UUID.randomUUID(),
                VEHICLE,
                ORGANIZATION,
                TicketKind.REPAIR,
                Priority.P2,
                true,
                "BRAKES",
                "d",
                status,
                assignee,
                NOW,
                NOW.plus(Duration.ofHours(24)),
                "ines.duarte",
                4L);
    }

    private static List<String> fieldsOf(Throwable t) {
        return ((TicketValidationException) t).fields().stream().map(FieldError::field).toList();
    }

    @Test
    void aNewTicketIsOpenUnassignedAndCarriesTheGivenData() {
        Ticket t = open("REPAIR", "P1", true);

        assertThat(t.id()).isNotNull();
        assertThat(t.status()).isEqualTo(TicketStatus.OPEN);
        assertThat(t.assigneeSubject()).isNull();
        assertThat(t.vehicleId()).isEqualTo(VEHICLE);
        assertThat(t.organizationId()).isEqualTo(ORGANIZATION);
        assertThat(t.kind()).isEqualTo(TicketKind.REPAIR);
        assertThat(t.priority()).isEqualTo(Priority.P1);
        assertThat(t.blocking()).isTrue();
        assertThat(t.faultCategory()).isEqualTo("BRAKES");
        assertThat(t.description()).isEqualTo("Rear brake squeals");
        assertThat(t.createdBy()).isEqualTo("ines.duarte");
        assertThat(t.createdAt()).isEqualTo(NOW);
        assertThat(t.version()).isZero();
    }

    @Test
    void br16TheDeadlineIsCreationTimePlusTheSlaOfThePriority() {
        assertThat(open("REPAIR", "P1", true).deadline()).isEqualTo(NOW.plus(Duration.ofHours(4)));
        assertThat(open("REPAIR", "P2", true).deadline()).isEqualTo(NOW.plus(Duration.ofHours(24)));
        assertThat(open("REPAIR", "P3", false).deadline())
                .isEqualTo(NOW.plus(Duration.ofHours(72)));
    }

    @ParameterizedTest
    @EnumSource(TicketKind.class)
    void everyKindOfTheSpecificationIsAccepted(TicketKind kind) {
        assertThat(open(kind.name(), "P2", false).kind()).isEqualTo(kind);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"repair", "FIX", "REPAIR "})
    void anInvalidKindIsRejectedOnItsField(String kind) {
        assertThatThrownBy(() -> open(kind, "P1", true))
                .isInstanceOf(TicketValidationException.class)
                .satisfies(e -> assertThat(fieldsOf(e)).containsExactly("kind"));
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"P0", "P4", "p1", "HIGH"})
    void aPriorityOutsideP1ToP3IsRejectedOnItsField(String priority) {
        assertThatThrownBy(() -> open("REPAIR", priority, true))
                .isInstanceOf(TicketValidationException.class)
                .satisfies(e -> assertThat(fieldsOf(e)).containsExactly("priority"));
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"   ", "\t"})
    void aBlankDescriptionIsRejectedOnItsField(String description) {
        assertThatThrownBy(() ->
                        Ticket.open(
                                VEHICLE,
                                ORGANIZATION,
                                "REPAIR",
                                "P1",
                                true,
                                "BRAKES",
                                description,
                                "ines.duarte",
                                NOW,
                                SlaPolicy.defaults()))
                .isInstanceOf(TicketValidationException.class)
                .satisfies(e -> assertThat(fieldsOf(e)).containsExactly("description"));
    }

    @Test
    void aBlankFaultCategoryIsRejectedOnItsField() {
        assertThatThrownBy(() ->
                        Ticket.open(
                                VEHICLE,
                                ORGANIZATION,
                                "REPAIR",
                                "P1",
                                true,
                                " ",
                                "d",
                                "ines.duarte",
                                NOW,
                                SlaPolicy.defaults()))
                .isInstanceOf(TicketValidationException.class)
                .satisfies(e -> assertThat(fieldsOf(e)).containsExactly("faultCategory"));
    }

    @Test
    void everyInvalidFieldIsReportedTogether() {
        assertThatThrownBy(() ->
                        Ticket.open(
                                VEHICLE,
                                ORGANIZATION,
                                "nope",
                                "P9",
                                true,
                                "",
                                "",
                                "ines.duarte",
                                NOW,
                                SlaPolicy.defaults()))
                .isInstanceOf(TicketValidationException.class)
                .satisfies(e ->
                        assertThat(fieldsOf(e))
                                .containsExactlyInAnyOrder(
                                        "kind", "priority", "faultCategory", "description"));
    }

    @Test
    void aTicketOfAnUnallocatedVehicleHasNoOrganization() {
        Ticket t =
                Ticket.open(
                        VEHICLE,
                        null,
                        "RELOCATION",
                        "P3",
                        false,
                        "RELOCATION",
                        "Move to hub 2",
                        "ines.duarte",
                        NOW,
                        SlaPolicy.defaults());

        assertThat(t.organizationId()).isNull();
    }

    // --- assignment (US2, D5) ---

    @Test
    void assigningAnOpenTicketMakesItAssignedToThatTechnician() {
        Ticket assigned = open("REPAIR", "P1", true).assignTo("carlos.mendes");

        assertThat(assigned.status()).isEqualTo(TicketStatus.ASSIGNED);
        assertThat(assigned.assigneeSubject()).isEqualTo("carlos.mendes");
    }

    @Test
    void assigningTheSameTechnicianAgainChangesNothing() {
        Ticket once = open("REPAIR", "P1", true).assignTo("carlos.mendes");

        assertThat(once.assignTo("carlos.mendes")).isEqualTo(once);
    }

    @Test
    void d5AnAssignedTicketCanBeReassignedWhileItIsNotInProgress() {
        Ticket again = open("REPAIR", "P1", true).assignTo("carlos.mendes").assignTo("other.tech");

        assertThat(again.status()).isEqualTo(TicketStatus.ASSIGNED);
        assertThat(again.assigneeSubject()).isEqualTo("other.tech");
    }

    @ParameterizedTest
    @EnumSource(
            value = TicketStatus.class,
            names = {"IN_PROGRESS", "RESOLVED"})
    void d5ATicketInProgressOrResolvedCannotBeAssigned(TicketStatus status) {
        Ticket t = inState(status, "carlos.mendes");

        assertThatThrownBy(() -> t.assignTo("other.tech"))
                .isInstanceOf(TicketNotAssignableException.class);
        assertThat(t.assigneeSubject()).isEqualTo("carlos.mendes");
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"  "})
    void aBlankAssigneeIsRejectedOnItsField(String technician) {
        assertThatThrownBy(() -> open("REPAIR", "P1", true).assignTo(technician))
                .isInstanceOf(TicketValidationException.class)
                .satisfies(e -> assertThat(fieldsOf(e)).containsExactly("technician"));
    }

    @Test
    void assignmentKeepsEveryOtherFieldAndTheVersion() {
        Ticket before = open("REPAIR", "P2", true);
        Ticket after = before.assignTo("carlos.mendes");

        assertThat(after.id()).isEqualTo(before.id());
        assertThat(after.deadline()).isEqualTo(before.deadline());
        assertThat(after.priority()).isEqualTo(before.priority());
        assertThat(after.description()).isEqualTo(before.description());
        assertThat(after.version()).isEqualTo(before.version());
    }

    // --- unresolved / blocking (BR6, BR18 helpers used by WW-35 and WW-88) ---

    @ParameterizedTest
    @EnumSource(TicketStatus.class)
    void onlyAResolvedTicketIsNotUnresolved(TicketStatus status) {
        assertThat(inState(status, null).isUnresolved()).isEqualTo(status != TicketStatus.RESOLVED);
    }

    @Test
    void aBlockingTicketIsBlockingOnlyWhileUnresolved() {
        assertThat(inState(TicketStatus.OPEN, null).isUnresolvedBlocking()).isTrue();
        assertThat(inState(TicketStatus.RESOLVED, null).isUnresolvedBlocking()).isFalse();
        assertThat(open("REPAIR", "P3", false).isUnresolvedBlocking()).isFalse();
    }

    // --- escalation by a repeated request (D8) ---

    private static final Instant LATER = NOW.plus(Duration.ofHours(2));

    @Test
    void d8AStricterPriorityRaisesTheTicketAndRestartsTheWindowOfTheNewPriority() {
        Ticket p3 = open("REPAIR", "P3", false); // deadline NOW + 72 h

        Ticket escalated = p3.escalate(Priority.P1, false, LATER, SlaPolicy.defaults());

        assertThat(escalated.priority()).isEqualTo(Priority.P1);
        assertThat(escalated.deadline()).isEqualTo(LATER.plus(Duration.ofHours(4)));
        assertThat(escalated.blocking()).isFalse();
    }

    @Test
    void d8ABlockingRequestMakesANonBlockingTicketBlockingAndKeepsItsDeadline() {
        Ticket cosmetic = open("REPAIR", "P2", false);

        Ticket escalated = cosmetic.escalate(Priority.P2, true, LATER, SlaPolicy.defaults());

        assertThat(escalated.blocking()).isTrue();
        assertThat(escalated.priority()).isEqualTo(Priority.P2);
        assertThat(escalated.deadline()).isEqualTo(cosmetic.deadline());
    }

    @Test
    void d8BothAtOnceRaisesPriorityAndBlocking() {
        Ticket escalated =
                open("REPAIR", "P3", false)
                        .escalate(Priority.P1, true, LATER, SlaPolicy.defaults());

        assertThat(escalated.priority()).isEqualTo(Priority.P1);
        assertThat(escalated.blocking()).isTrue();
    }

    @ParameterizedTest
    @CsvSource({
        "P1,true,P1,true",
        "P1,true,P2,false",
        "P1,true,P3,true",
        "P2,false,P2,false",
        "P2,true,P3,false"
    })
    void d8ARequestThatIsNotStricterChangesNothingAndNeverLowersAnything(
            String have, boolean haveBlocking, String ask, boolean askBlocking) {
        Ticket ticket = open("REPAIR", have, haveBlocking);

        Ticket result =
                ticket.escalate(Priority.valueOf(ask), askBlocking, LATER, SlaPolicy.defaults());

        assertThat(result).isEqualTo(ticket);
    }

    @Test
    void d8EscalationNeverMovesADeadlineLater() {
        // A P2 ticket created 23 h ago is due in 1 h; a new P1 window of 4 h would be later.
        Instant now = NOW.plus(Duration.ofHours(23));
        Ticket p2 = open("REPAIR", "P2", true);

        Ticket escalated = p2.escalate(Priority.P1, true, now, SlaPolicy.defaults());

        assertThat(escalated.priority()).isEqualTo(Priority.P1);
        assertThat(escalated.deadline()).isEqualTo(p2.deadline());
    }

    @Test
    void d8EscalationKeepsIdentityStatusAssigneeAndVersion() {
        Ticket assigned = open("REPAIR", "P3", false).assignTo("carlos.mendes");

        Ticket escalated = assigned.escalate(Priority.P1, true, LATER, SlaPolicy.defaults());

        assertThat(escalated.id()).isEqualTo(assigned.id());
        assertThat(escalated.status()).isEqualTo(TicketStatus.ASSIGNED);
        assertThat(escalated.assigneeSubject()).isEqualTo("carlos.mendes");
        assertThat(escalated.version()).isEqualTo(assigned.version());
        assertThat(escalated.description()).isEqualTo(assigned.description());
    }
}
