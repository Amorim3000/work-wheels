package pt.ua.workwheels.maintenance;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import pt.ua.workwheels.maintenance.application.TelemetryFaultTickets;
import pt.ua.workwheels.maintenance.application.TicketService;
import pt.ua.workwheels.maintenance.domain.Priority;
import pt.ua.workwheels.maintenance.domain.SlaPolicy;
import pt.ua.workwheels.maintenance.domain.Ticket;
import pt.ua.workwheels.maintenance.domain.TicketKind;
import pt.ua.workwheels.maintenance.domain.TicketStatus;
import pt.ua.workwheels.maintenance.support.FakeVehicles;
import pt.ua.workwheels.maintenance.support.InMemoryTicketRepository;
import pt.ua.workwheels.organization.api.Membership;
import pt.ua.workwheels.organization.api.MembershipService;
import pt.ua.workwheels.organization.api.Role;
import pt.ua.workwheels.telemetry.api.PendingFault;
import pt.ua.workwheels.telemetry.api.PendingFaults;

/**
 * WW-28, decision E2: the faults telemetry recorded become tickets through the same open rules as
 * an operator's ticket. In-memory ports and a fixed clock; the outbox SQL and the end-to-end path
 * are in {@code TelemetryFaultTicketIT}.
 */
class TelemetryFaultTicketsTest {
    private static final Instant NOW = Instant.parse("2026-12-11T10:00:00Z");
    private static final Instant READING = NOW.minusSeconds(3);
    private static final UUID ORGANIZATION = UUID.randomUUID();

    private final InMemoryTicketRepository tickets = new InMemoryTicketRepository();
    private final FakeVehicles fleet = new FakeVehicles(tickets::inTransaction);
    private final FakePending pending = new FakePending();
    private final TelemetryFaultTickets job = new TelemetryFaultTickets(pending, service(), 50);

    private TicketService service() {
        MembershipService noMembers =
                new MembershipService() {
                    public List<Membership> findBySubject(String subject) {
                        return List.of();
                    }

                    public List<Membership> findOperatorMembersByRole(Role role) {
                        return List.of();
                    }

                    public Membership requireMembership(String subject, UUID organizationId) {
                        throw new UnsupportedOperationException();
                    }

                    @Override
                    public boolean isDeactivated(String subject) {
                        return false;
                    }
                };
        return new TicketService(
                tickets,
                fleet,
                noMembers,
                Clock.fixed(NOW, ZoneOffset.UTC),
                SlaPolicy.defaults(),
                0.25);
    }

    private static PendingFault fault(UUID vehicle, String category, String code, boolean blocks) {
        return new PendingFault(vehicle, category, code, blocks, "HUB-AVEIRO", READING, 0);
    }

    @Test
    void ac2ABlockingFaultOpensABlockingRepairTicketWithItsSlaAndTakesTheVehicleOutOfService() {
        UUID vehicle = fleet.add("AVAILABLE", ORGANIZATION);
        pending.add(fault(vehicle, "BRAKES", "E10", true));

        assertThat(job.processPending()).isEqualTo(1);

        Ticket ticket = tickets.findUnresolved(vehicle, "BRAKES").orElseThrow();
        assertThat(ticket.kind()).isEqualTo(TicketKind.REPAIR);
        assertThat(ticket.blocking()).isTrue();
        assertThat(ticket.status()).isEqualTo(TicketStatus.OPEN);
        assertThat(ticket.priority()).isEqualTo(Priority.P1);
        assertThat(ticket.deadline()).isEqualTo(NOW.plus(Duration.ofHours(4)));
        assertThat(ticket.organizationId()).isEqualTo(ORGANIZATION);
        assertThat(ticket.createdBy()).isEqualTo(TelemetryFaultTickets.CREATED_BY);
        assertThat(fleet.state(vehicle)).isEqualTo("MAINTENANCE");
        assertThat(pending.waiting()).isEmpty();
    }

    @Test
    void ac2TheTicketRecordsTheFaultAndWhereTheVehicleWas() {
        UUID vehicle = fleet.add("AVAILABLE", ORGANIZATION);
        pending.add(fault(vehicle, "MOTOR", "E30", true));

        job.processPending();

        assertThat(tickets.findUnresolved(vehicle, "MOTOR").orElseThrow().description())
                .contains("E30", "MOTOR", "HUB-AVEIRO", READING.toString());
    }

    @Test
    void ac2ACosmeticFaultOpensANonBlockingTicketAndTheVehicleStaysAvailable() {
        UUID vehicle = fleet.add("AVAILABLE", ORGANIZATION);
        pending.add(fault(vehicle, "COSMETIC_BODY", "C01", false));

        job.processPending();

        Ticket ticket = tickets.findUnresolved(vehicle, "COSMETIC_BODY").orElseThrow();
        assertThat(ticket.blocking()).isFalse();
        assertThat(fleet.state(vehicle)).isEqualTo("AVAILABLE");
    }

    /** Owner's proposal of 2026-12-11, pending the Product Owner (spec decision W28-D1). */
    @ParameterizedTest
    @CsvSource({
        "BRAKES, E10, true, P1, 4",
        "SAFETY, E42, true, P1, 4",
        "UNKNOWN, Z99, true, P1, 4",
        "BATTERY, E20, true, P2, 24",
        "MOTOR, E30, true, P2, 24",
        "COSMETIC_BODY, C01, false, P3, 72",
        "COSMETIC_SADDLE, C02, false, P3, 72"
    })
    void w28d1PriorityAndBr16DeadlineFollowTheFaultCategory(
            String category, String code, boolean blocks, Priority priority, long hours) {
        UUID vehicle = fleet.add("AVAILABLE", ORGANIZATION);
        pending.add(fault(vehicle, category, code, blocks));

        job.processPending();

        Ticket ticket = tickets.findUnresolved(vehicle, category).orElseThrow();
        assertThat(ticket.priority()).isEqualTo(priority);
        assertThat(ticket.deadline()).isEqualTo(NOW.plus(Duration.ofHours(hours)));
    }

    @Test
    void ac3TheSameFaultReportedAgainKeepsOneTicket() {
        UUID vehicle = fleet.add("AVAILABLE", ORGANIZATION);
        pending.add(fault(vehicle, "BRAKES", "E10", true));
        job.processPending();
        pending.add(
                new PendingFault(
                        vehicle, "BRAKES", "E10", true, "HUB-AVEIRO", READING.plusSeconds(10), 0));

        job.processPending();

        assertThat(tickets.findAllUnresolved()).hasSize(1);
        assertThat(pending.waiting()).isEmpty();
    }

    @Test
    void br6ATelemetryFaultRaisesAnOperatorTicketOfTheSameCategoryInsteadOfAddingOne() {
        UUID vehicle = fleet.add("AVAILABLE", ORGANIZATION);
        TicketService operator = service();
        operator.open(
                new pt.ua.workwheels.maintenance.application.OpenTicketCommand(
                        vehicle, "REPAIR", "P3", false, "BRAKES", "squeaky brakes", "ines"));
        pending.add(fault(vehicle, "BRAKES", "E10", true));

        job.processPending();

        assertThat(tickets.findAllUnresolved()).hasSize(1);
        Ticket raised = tickets.findUnresolved(vehicle, "BRAKES").orElseThrow();
        assertThat(raised.priority()).isEqualTo(Priority.P1);
        assertThat(raised.blocking()).isTrue();
        assertThat(fleet.state(vehicle)).isEqualTo("MAINTENANCE");
    }

    @Test
    void aFailedAttemptKeepsTheFaultAndTheNextRunOpensTheTicket() {
        UUID vehicle = fleet.add("AVAILABLE", ORGANIZATION);
        pending.add(fault(vehicle, "BRAKES", "E10", true));
        fleet.failNextMarks(1);

        job.processPending();

        assertThat(tickets.findAllUnresolved()).isEmpty();
        assertThat(pending.waiting())
                .singleElement()
                .extracting(PendingFault::attempts)
                .isEqualTo(1);

        job.processPending();

        assertThat(tickets.findAllUnresolved()).hasSize(1);
        assertThat(fleet.state(vehicle)).isEqualTo("MAINTENANCE");
        assertThat(pending.waiting()).isEmpty();
    }

    @Test
    void aFaultOfARetiredOrUnknownVehicleIsDroppedWithoutATicket() {
        UUID retired = fleet.add("RETIRED", ORGANIZATION);
        pending.add(fault(retired, "BRAKES", "E10", true));
        pending.add(fault(UUID.randomUUID(), "BRAKES", "E10", true));

        job.processPending();

        assertThat(tickets.findAllUnresolved()).isEmpty();
        assertThat(pending.waiting()).isEmpty();
    }

    @Test
    void oneFailingFaultDoesNotStopTheOthers() {
        UUID broken = fleet.add("AVAILABLE", ORGANIZATION);
        UUID fine = fleet.add("AVAILABLE", ORGANIZATION);
        pending.add(fault(broken, "BRAKES", "E10", true));
        pending.add(fault(fine, "COSMETIC_SADDLE", "C02", false));
        fleet.failNextMarks(1);

        job.processPending();

        assertThat(tickets.findUnresolved(fine, "COSMETIC_SADDLE")).isPresent();
        assertThat(pending.waiting()).extracting(PendingFault::vehicleId).containsExactly(broken);
    }

    @Test
    void aFaultReplacedByANewerReadingDuringTheRunIsKept() {
        UUID vehicle = fleet.add("AVAILABLE", ORGANIZATION);
        PendingFault first = fault(vehicle, "BRAKES", "E10", true);
        pending.add(first);
        PendingFault newer =
                new PendingFault(
                        vehicle, "BRAKES", "E10", true, "HUB-ILHAVO", READING.plusSeconds(10), 0);
        pending.replaceDuringNextRun(newer);

        job.processPending();

        assertThat(pending.waiting()).containsExactly(newer);
    }

    /** The outbox contract of {@code JdbcFaultOutbox}: one row per vehicle and category. */
    private static final class FakePending implements PendingFaults {
        private final Map<String, PendingFault> rows = new LinkedHashMap<>();
        private PendingFault replacement;

        void add(PendingFault fault) {
            rows.put(key(fault), fault);
        }

        void replaceDuringNextRun(PendingFault newer) {
            replacement = newer;
        }

        List<PendingFault> waiting() {
            return new ArrayList<>(rows.values());
        }

        @Override
        public List<PendingFault> oldest(int limit) {
            List<PendingFault> batch =
                    rows.values().stream()
                            .sorted(Comparator.comparingInt(PendingFault::attempts))
                            .limit(limit)
                            .toList();
            if (replacement != null) {
                add(replacement);
                replacement = null;
            }
            return batch;
        }

        @Override
        public void done(PendingFault fault) {
            rows.remove(key(fault), fault);
        }

        @Override
        public void failed(PendingFault fault, String reason) {
            PendingFault current = rows.get(key(fault));
            if (fault.equals(current)) {
                rows.put(
                        key(fault),
                        new PendingFault(
                                fault.vehicleId(),
                                fault.faultCategory(),
                                fault.faultCode(),
                                fault.blocking(),
                                fault.hubId(),
                                fault.observedAt(),
                                fault.attempts() + 1));
            }
        }

        private static String key(PendingFault fault) {
            return fault.vehicleId() + "/" + fault.faultCategory();
        }
    }
}
