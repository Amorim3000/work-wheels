package pt.ua.workwheels.maintenance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;
import pt.ua.workwheels.fleet.adapter.persistence.VehicleEntity;
import pt.ua.workwheels.fleet.adapter.persistence.VehicleJpaRepository;
import pt.ua.workwheels.maintenance.adapter.persistence.TicketEntity;
import pt.ua.workwheels.maintenance.adapter.persistence.TicketEventEntity;
import pt.ua.workwheels.maintenance.adapter.persistence.TicketEventJpaRepository;
import pt.ua.workwheels.maintenance.adapter.persistence.TicketJpaRepository;
import pt.ua.workwheels.maintenance.domain.TicketEvent;
import pt.ua.workwheels.maintenance.domain.TicketRepository;
import pt.ua.workwheels.organization.api.TenantContext;
import pt.ua.workwheels.organization.api.TenantContext.Scope;
import pt.ua.workwheels.support.PostgresTestConfiguration;
import pt.ua.workwheels.support.TestJwtConfiguration;

/**
 * WW-35, BR17 and ADR 0016 for the history table, against PostgreSQL as an ordinary role: a history
 * row follows its ticket's organization with no filter in the query, the table is append-only, and
 * one version of a ticket has at most one row (AC4).
 */
@SpringBootTest
@Import({PostgresTestConfiguration.class, TestJwtConfiguration.class})
class TicketEventTenantIsolationIT {
    private static final UUID ORG_A = UUID.randomUUID();
    private static final UUID ORG_B = UUID.randomUUID();

    @Autowired private TicketJpaRepository tickets;
    @Autowired private TicketEventJpaRepository events;
    @Autowired private VehicleJpaRepository vehicles;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private TransactionTemplate transaction;
    @Autowired private TicketRepository ticketRepository;

    private UUID vehicle() {
        VehicleEntity v = new VehicleEntity();
        v.setId(UUID.randomUUID());
        v.setIdentifier("TEV-" + UUID.randomUUID().toString().substring(0, 8));
        v.setType("ELECTRIC_BIKE");
        v.setState("AVAILABLE");
        v.getAttributes().put("model", "m");
        TenantContext.system(() -> vehicles.saveAndFlush(v));
        return v.getId();
    }

    private TicketEntity ticket(UUID organizationId) {
        TicketEntity t = new TicketEntity();
        t.setId(UUID.randomUUID());
        t.setVehicleId(vehicle());
        t.setOrganizationId(organizationId);
        t.setKind("REPAIR");
        t.setPriority("P2");
        t.setBlocking(false);
        t.setFaultCategory("COSMETIC_BODY");
        t.setDescription("d");
        t.setStatus("OPEN");
        t.setCreatedAt(Instant.parse("2026-12-07T09:00:00Z"));
        t.setDeadline(Instant.parse("2026-12-08T09:00:00Z"));
        t.setCreatedBy("ines.duarte");
        return t;
    }

    private static TicketEventEntity opened(TicketEntity ticket) {
        TicketEventEntity e = new TicketEventEntity();
        e.setId(UUID.randomUUID());
        e.setTicketId(ticket.getId());
        e.setTicketVersion(0);
        e.setEventType("OPENED");
        e.setToStatus("OPEN");
        e.setActorSubject("ines.duarte");
        e.setOccurredAt(ticket.getCreatedAt());
        e.setPriority("P2");
        e.setBlocking(false);
        return e;
    }

    /** One ticket (and its OPENED row) per organization, under the explicit system scope. */
    private List<TicketEventEntity> seed() {
        return TenantContext.system(() -> {
            List<TicketEntity> saved =
                    tickets.saveAllAndFlush(List.of(ticket(ORG_A), ticket(ORG_B)));
            return events.saveAllAndFlush(saved.stream().map(t -> opened(t)).toList());
        });
    }

    private static <T> T as(UUID organizationId, Supplier<T> work) {
        return TenantContext.call(Scope.of(organizationId), work);
    }

    @Test
    void theHistoryTableHasRowLevelSecurityEnabledAndForced() {
        Boolean enabled =
                jdbc.queryForObject(
                        "SELECT relrowsecurity AND relforcerowsecurity FROM pg_class WHERE relname = 'ticket_event'",
                        Boolean.class);
        assertThat(enabled).isTrue();
    }

    @Test
    void br17AnUnfilteredReadUnderAnOrganizationScopeSeesOnlyTheHistoryOfItsOwnTickets() {
        List<TicketEventEntity> seeded = seed();

        List<TicketEventEntity> visible = as(ORG_A, events::findAll);
        List<TicketEventEntity> direct =
                as(
                        ORG_A,
                        () ->
                                events.findByTicketIdOrderByTicketVersionAsc(
                                        seeded.get(1).getTicketId()));

        assertThat(visible)
                .extracting(TicketEventEntity::getId)
                .contains(seeded.get(0).getId())
                .doesNotContain(seeded.get(1).getId());
        assertThat(direct).as("another organization's history, asked for by id").isEmpty();
        List<TicketEventEntity> all = TenantContext.system(() -> events.findAll());
        assertThat(all)
                .extracting(TicketEventEntity::getId)
                .contains(seeded.get(0).getId(), seeded.get(1).getId());
    }

    @Test
    void br17NoScopeSeesNoHistoryAndCannotWriteIntoAnotherOrganizationsTicket() {
        List<TicketEventEntity> seeded = seed();

        assertThat(events.findAll())
                .extracting(TicketEventEntity::getId)
                .doesNotContain(seeded.get(0).getId(), seeded.get(1).getId());

        TicketEventEntity forged = opened(new TicketEntity());
        forged.setTicketId(seeded.get(1).getTicketId());
        forged.setTicketVersion(9);
        forged.setOccurredAt(Instant.parse("2026-12-07T10:00:00Z"));
        assertThatThrownBy(() -> as(ORG_A, () -> events.saveAndFlush(forged)))
                .as("WITH CHECK: the ticket is not visible to organization A")
                .hasStackTraceContaining("row-level security");
    }

    @Test
    void ac5TheHistoryIsAppendOnlyEvenForTheOperatorScope() {
        TicketEventEntity row = seed().get(0);

        assertThatThrownBy(() ->
                        TenantContext.system(() ->
                                transaction.execute(s ->
                                        jdbc.update(
                                                "UPDATE ticket_event SET actor_subject = 'someone.else' WHERE id = ?",
                                                row.getId()))))
                .hasMessageContaining("append-only");
        assertThatThrownBy(() ->
                        TenantContext.system(() ->
                                transaction.execute(s ->
                                        jdbc.update(
                                                "DELETE FROM ticket_event WHERE id = ?",
                                                row.getId()))))
                .hasMessageContaining("append-only");
        assertThat(
                        TenantContext.system(
                                () -> events.findById(row.getId()).orElseThrow().getActorSubject()))
                .isEqualTo("ines.duarte");
    }

    @Test
    void ac4ASecondRowForTheSameTicketVersionIsRefusedByTheDatabase() {
        TicketEventEntity row = seed().get(0);
        TicketEventEntity duplicate = opened(new TicketEntity());
        duplicate.setTicketId(row.getTicketId());
        duplicate.setOccurredAt(row.getOccurredAt());

        assertThatThrownBy(() -> TenantContext.system(() -> events.saveAndFlush(duplicate)))
                .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
    }

    /**
     * Review finding L4: the order of the history is the order of the ticket's versions, which the
     * database serialises; a clock that went back between two changes does not reorder it.
     */
    @Test
    void ac5TheHistoryFollowsTheTicketVersionEvenWhenTheRecordedTimesDisagree() {
        TicketEventEntity opening = seed().get(0);
        TicketEventEntity assigned = opened(new TicketEntity());
        assigned.setTicketId(opening.getTicketId());
        assigned.setTicketVersion(1);
        assigned.setEventType("ASSIGNED");
        assigned.setFromStatus("OPEN");
        assigned.setToStatus("ASSIGNED");
        assigned.setAssigneeSubject("carlos.mendes");
        assigned.setOccurredAt(opening.getOccurredAt().minusSeconds(3600)); // clock went back
        TicketEventEntity started = opened(new TicketEntity());
        started.setTicketId(opening.getTicketId());
        started.setTicketVersion(2);
        started.setEventType("IN_PROGRESS");
        started.setFromStatus("ASSIGNED");
        started.setToStatus("IN_PROGRESS");
        started.setActorSubject("carlos.mendes");
        started.setOccurredAt(opening.getOccurredAt().minusSeconds(1800));
        TenantContext.system(() -> events.saveAllAndFlush(List.of(started, assigned)));

        List<TicketEvent> history =
                TenantContext.system(() -> ticketRepository.history(opening.getTicketId()));

        assertThat(history).extracting(TicketEvent::ticketVersion).containsExactly(0L, 1L, 2L);
    }
}
