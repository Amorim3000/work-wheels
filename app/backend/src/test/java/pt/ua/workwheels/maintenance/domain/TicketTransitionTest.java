package pt.ua.workwheels.maintenance.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * WW-35 transitions as pure domain rules (no Spring, no clock: the time is a parameter). The
 * allowed path is ASSIGNED, IN_PROGRESS, RESOLVED (Specification §3.3.3, W35-D3); expected values
 * are written from the spec, not from the code.
 */
class TicketTransitionTest {
    private static final Instant CREATED = Instant.parse("2026-12-07T09:00:00Z");
    private static final Instant AT = Instant.parse("2026-12-07T10:15:00Z");
    private static final String CARLOS = "carlos.mendes";

    private static Ticket inState(TicketStatus status, String assignee) {
        return new Ticket(
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                TicketKind.REPAIR,
                Priority.P2,
                true,
                "BRAKES",
                "Rear brake squeals",
                status,
                assignee,
                CREATED,
                CREATED.plus(Duration.ofHours(24)),
                "ines.duarte",
                3L);
    }

    @Test
    void ac1StartingAnAssignedTicketRecordsTheTechnicianAndTheTime() {
        Ticket assigned = inState(TicketStatus.ASSIGNED, CARLOS);

        TicketTransition started = assigned.startWork(CARLOS, AT);

        assertThat(started.ticket().status()).isEqualTo(TicketStatus.IN_PROGRESS);
        assertThat(started.change())
                .isEqualTo(
                        new TicketChange(
                                TicketEventType.IN_PROGRESS, TicketStatus.ASSIGNED, CARLOS, AT));
        // Nothing else of the ticket changes; the repository, not the domain, advances the version.
        assertThat(started.ticket().assigneeSubject()).isEqualTo(CARLOS);
        assertThat(started.ticket().version()).isEqualTo(3L);
        assertThat(started.ticket().deadline()).isEqualTo(assigned.deadline());
    }

    @Test
    void ac2ResolvingATicketInProgressRecordsTheTechnicianAndTheTime() {
        TicketTransition resolved =
                inState(TicketStatus.IN_PROGRESS, CARLOS).resolve(CARLOS, AT, false);

        assertThat(resolved.ticket().status()).isEqualTo(TicketStatus.RESOLVED);
        assertThat(resolved.ticket().isUnresolved()).isFalse();
        assertThat(resolved.change())
                .isEqualTo(
                        new TicketChange(
                                TicketEventType.RESOLVED, TicketStatus.IN_PROGRESS, CARLOS, AT));
    }

    @ParameterizedTest
    @EnumSource(
            value = TicketStatus.class,
            names = {"OPEN", "IN_PROGRESS", "RESOLVED"})
    void ac3StartingIsRefusedUnlessTheTicketIsAssigned(TicketStatus status) {
        Ticket ticket = inState(status, status == TicketStatus.OPEN ? null : CARLOS);

        assertThatThrownBy(() -> ticket.startWork(CARLOS, AT))
                .isInstanceOfAny(TicketTransitionException.class, TicketNotFoundException.class);
    }

    @ParameterizedTest
    @EnumSource(
            value = TicketStatus.class,
            names = {"IN_PROGRESS", "RESOLVED"})
    void ac3StartingAgainIsAnInvalidTransitionThatNamesTheCurrentStatus(TicketStatus status) {
        Ticket ticket = inState(status, CARLOS);

        assertThatThrownBy(() -> ticket.startWork(CARLOS, AT))
                .isInstanceOfSatisfying(
                        TicketTransitionException.class,
                        e -> assertThat(e.currentStatus()).isEqualTo(status));
    }

    @ParameterizedTest
    @EnumSource(
            value = TicketStatus.class,
            names = {"ASSIGNED", "RESOLVED"})
    void ac3ResolvingIsRefusedUnlessTheTicketIsInProgressByDefault(TicketStatus status) {
        Ticket ticket = inState(status, CARLOS);

        assertThatThrownBy(() -> ticket.resolve(CARLOS, AT, false))
                .isInstanceOfSatisfying(
                        TicketTransitionException.class,
                        e -> assertThat(e.currentStatus()).isEqualTo(status));
    }

    @Test
    void w35D3WithResolveFromAssignedAnAssignedTicketCanBeResolvedDirectly() {
        TicketTransition resolved =
                inState(TicketStatus.ASSIGNED, CARLOS).resolve(CARLOS, AT, true);

        assertThat(resolved.ticket().status()).isEqualTo(TicketStatus.RESOLVED);
        assertThat(resolved.change().fromStatus()).isEqualTo(TicketStatus.ASSIGNED);
    }

    @Test
    void w35D3EvenWithResolveFromAssignedAnOpenOrResolvedTicketCannotBeResolved() {
        assertThatThrownBy(() -> inState(TicketStatus.RESOLVED, CARLOS).resolve(CARLOS, AT, true))
                .isInstanceOf(TicketTransitionException.class);
        assertThatThrownBy(() -> inState(TicketStatus.OPEN, null).resolve(CARLOS, AT, true))
                .isInstanceOf(TicketNotFoundException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"bruno.sousa", "", "CARLOS.MENDES"})
    void ac3AnotherTechniciansTicketIsNotFoundForEitherChange(String someoneElse) {
        Ticket assigned = inState(TicketStatus.ASSIGNED, CARLOS);
        Ticket inProgress = inState(TicketStatus.IN_PROGRESS, CARLOS);

        assertThatThrownBy(() -> assigned.startWork(someoneElse, AT))
                .isInstanceOf(TicketNotFoundException.class);
        assertThatThrownBy(() -> inProgress.resolve(someoneElse, AT, true))
                .isInstanceOf(TicketNotFoundException.class);
        assertThatThrownBy(() -> assigned.startWork(null, AT))
                .isInstanceOf(TicketNotFoundException.class);
    }

    @Test
    void ac5AHistoryRowDescribesTheVersionTheChangeProducedWithTheStateAfterIt() {
        Ticket saved = inState(TicketStatus.IN_PROGRESS, CARLOS);
        TicketChange change =
                new TicketChange(TicketEventType.IN_PROGRESS, TicketStatus.ASSIGNED, CARLOS, AT);

        TicketEvent event = TicketEvent.of(saved, change);

        assertThat(event.ticketId()).isEqualTo(saved.id());
        assertThat(event.ticketVersion()).isEqualTo(saved.version());
        assertThat(event.fromStatus()).isEqualTo(TicketStatus.ASSIGNED);
        assertThat(event.toStatus()).isEqualTo(TicketStatus.IN_PROGRESS);
        assertThat(event.actor()).isEqualTo(CARLOS);
        assertThat(event.occurredAt()).isEqualTo(AT);
        assertThat(event.assigneeSubject()).isEqualTo(CARLOS);
        assertThat(event.priority()).isEqualTo(Priority.P2);
        assertThat(event.blocking()).isTrue();
    }

    @Test
    void ac5TheOpeningIsByTheAuthorAtTheCreationTime() {
        TicketChange opening = TicketEvent.opening(inState(TicketStatus.OPEN, null));

        assertThat(opening)
                .isEqualTo(new TicketChange(TicketEventType.OPENED, null, "ines.duarte", CREATED));
    }

    @Test
    void aChangeWithoutAnActorOrAPreviousStatusIsRejected() {
        assertThatThrownBy(() ->
                        new TicketChange(
                                TicketEventType.RESOLVED, TicketStatus.IN_PROGRESS, " ", AT))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new TicketChange(TicketEventType.RESOLVED, null, CARLOS, AT))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() ->
                        new TicketChange(TicketEventType.OPENED, TicketStatus.OPEN, CARLOS, AT))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void theWorkPolicyDefaultsAreTheDocumentedChoices() {
        assertThat(TicketWorkPolicy.defaults())
                .isEqualTo(new TicketWorkPolicy(false, TicketWorkPolicy.FaultReading.ANY_AGE));
        assertThatThrownBy(() -> new TicketWorkPolicy(false, null))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
