package pt.ua.workwheels.maintenance.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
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
}
