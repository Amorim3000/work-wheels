package pt.ua.workwheels.maintenance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import pt.ua.workwheels.maintenance.application.TechnicianTicketDetail;
import pt.ua.workwheels.maintenance.application.TechnicianTicketService;
import pt.ua.workwheels.maintenance.application.TechnicianTicketView;
import pt.ua.workwheels.maintenance.domain.Priority;
import pt.ua.workwheels.maintenance.domain.SlaPolicy;
import pt.ua.workwheels.maintenance.domain.Ticket;
import pt.ua.workwheels.maintenance.domain.TicketNotFoundException;
import pt.ua.workwheels.maintenance.domain.TicketStatus;
import pt.ua.workwheels.maintenance.support.FakeVehicles;
import pt.ua.workwheels.maintenance.support.InMemoryTicketRepository;
import pt.ua.workwheels.telemetry.api.LatestTelemetry;
import pt.ua.workwheels.telemetry.api.LatestTelemetryQuery;

/**
 * WW-34: a technician's own tickets, in order, with the vehicle, hub, fault and battery freshness
 * (BR5, BR16, BR17), against in-memory ports and a fixed clock.
 */
class TechnicianTicketServiceTest {
    private static final Instant NOW = Instant.parse("2026-12-07T09:00:00Z");
    private static final Duration STALE_AFTER = Duration.ofSeconds(50);
    private static final String CARLOS = "carlos.mendes";
    private static final String BRUNO = "bruno.sousa";

    private final InMemoryTicketRepository tickets = new InMemoryTicketRepository();
    private final FakeVehicles fleet = new FakeVehicles();
    private final Map<UUID, LatestTelemetry> telemetry = new HashMap<>();
    private final LatestTelemetryQuery latest = id -> Optional.ofNullable(telemetry.get(id));
    private final TechnicianTicketService service =
            new TechnicianTicketService(
                    tickets, fleet, latest, Clock.fixed(NOW, ZoneOffset.UTC), STALE_AFTER);

    private Ticket assigned(UUID vehicle, String priority, Instant created, String technician) {
        Ticket ticket =
                Ticket.open(
                                vehicle,
                                null,
                                "REPAIR",
                                priority,
                                true,
                                "BRAKES",
                                "Brakes feel soft",
                                "ines.duarte",
                                created,
                                SlaPolicy.defaults())
                        .assignTo(technician);
        return tickets.insert(ticket);
    }

    private void reports(
            UUID vehicle, int battery, String hub, Instant observedAt, String... faults) {
        telemetry.put(
                vehicle,
                new LatestTelemetry(
                        vehicle,
                        battery,
                        battery < 20,
                        hub,
                        false,
                        List.of(faults),
                        observedAt,
                        observedAt));
    }

    // --- US1.1 / BR17: only my tickets ---

    @Test
    void br17OnlyTheTicketsAssignedToTheCallerAreListed() {
        UUID vehicle = fleet.add("MAINTENANCE", null);
        Ticket mine = assigned(vehicle, "P1", NOW, CARLOS);
        assigned(fleet.add("MAINTENANCE", null), "P1", NOW, BRUNO);
        tickets.insert(
                Ticket.open(
                        fleet.add("AVAILABLE", null),
                        null,
                        "REPAIR",
                        "P1",
                        false,
                        "MOTOR",
                        "Not assigned",
                        "ines.duarte",
                        NOW,
                        SlaPolicy.defaults()));

        List<TechnicianTicketView> list = service.list(CARLOS);

        assertThat(list).extracting(v -> v.ticket().id()).containsExactly(mine.id());
    }

    @Test
    void aResolvedTicketIsNotListed() {
        Ticket resolved = assigned(fleet.add("AVAILABLE", null), "P2", NOW, CARLOS);
        tickets.update(
                new Ticket(
                        resolved.id(),
                        resolved.vehicleId(),
                        resolved.organizationId(),
                        resolved.kind(),
                        resolved.priority(),
                        resolved.blocking(),
                        resolved.faultCategory(),
                        resolved.description(),
                        TicketStatus.RESOLVED,
                        resolved.assigneeSubject(),
                        resolved.createdAt(),
                        resolved.deadline(),
                        resolved.createdBy(),
                        resolved.version()));

        assertThat(service.list(CARLOS)).isEmpty();
    }

    @Test
    void aTechnicianWithoutTicketsGetsAnEmptyList() {
        assertThat(service.list(CARLOS)).isEmpty();
    }

    // --- US1.2 / BR16: order ---

    @Test
    void br16TheListIsOrderedByPriorityThenDeadlineAndTheSameForAnyStorageOrder() {
        Ticket p3 = assigned(fleet.add("MAINTENANCE", null), "P3", NOW, CARLOS);
        Ticket p2late =
                assigned(fleet.add("MAINTENANCE", null), "P2", NOW.plusSeconds(600), CARLOS);
        Ticket p2early = assigned(fleet.add("MAINTENANCE", null), "P2", NOW, CARLOS);
        Ticket p1 = assigned(fleet.add("MAINTENANCE", null), "P1", NOW.plusSeconds(60), CARLOS);

        List<UUID> expected = List.of(p1.id(), p2early.id(), p2late.id(), p3.id());

        assertThat(service.list(CARLOS)).extracting(v -> v.ticket().id()).isEqualTo(expected);
        assertThat(service.list(CARLOS)).extracting(v -> v.ticket().id()).isEqualTo(expected);
        assertThat(service.list(CARLOS).get(0).ticket().priority()).isEqualTo(Priority.P1);
    }

    // --- US1.3: hub and time left ---

    @Test
    void eachTicketCarriesTheHubOfItsVehicleLatestTelemetryOrNullWhenItNeverReported() {
        UUID atHub = fleet.add("MAINTENANCE", null);
        UUID silent = fleet.add("MAINTENANCE", null);
        reports(atHub, 80, "HUB-AVEIRO", NOW.minusSeconds(5));
        Ticket a = assigned(atHub, "P1", NOW, CARLOS);
        Ticket b = assigned(silent, "P2", NOW, CARLOS);

        Map<UUID, String> hubs = new HashMap<>();
        for (TechnicianTicketView v : service.list(CARLOS)) {
            hubs.put(v.ticket().id(), v.hubId());
        }

        assertThat(hubs.get(a.id())).isEqualTo("HUB-AVEIRO");
        assertThat(hubs).containsKey(b.id());
        assertThat(hubs.get(b.id())).isNull();
    }

    @Test
    void theTimeLeftIsMeasuredFromTheInjectedClockAndIsNegativeWhenOverdue() {
        Ticket ticket =
                assigned(
                        fleet.add("MAINTENANCE", null),
                        "P1",
                        NOW.minus(Duration.ofHours(5)),
                        CARLOS);

        TechnicianTicketView view = service.list(CARLOS).get(0);

        assertThat(view.timeLeft()).isEqualTo(Duration.between(NOW, ticket.deadline()));
        assertThat(view.timeLeft().isNegative()).isTrue();
    }

    @Test
    void theListShowsTheVehicleIdentifier() {
        UUID vehicle = fleet.add("MAINTENANCE", null);
        assigned(vehicle, "P1", NOW, CARLOS);

        assertThat(service.list(CARLOS).get(0).vehicleIdentifier())
                .isEqualTo(fleet.findById(vehicle).orElseThrow().identifier());
    }

    // --- US2: detail ---

    @Test
    void theDetailShowsVehicleHubFaultsAndAFreshBatteryReading() {
        UUID vehicle = fleet.add("MAINTENANCE", null);
        reports(vehicle, 64, "HUB-AVEIRO", NOW.minusSeconds(12), "E10", "C01");
        Ticket ticket = assigned(vehicle, "P1", NOW, CARLOS);

        TechnicianTicketDetail detail = service.detail(ticket.id(), CARLOS);

        assertThat(detail.vehicleIdentifier())
                .isEqualTo(fleet.findById(vehicle).orElseThrow().identifier());
        assertThat(detail.hubId()).isEqualTo("HUB-AVEIRO");
        assertThat(detail.ticket().faultCategory()).isEqualTo("BRAKES");
        assertThat(detail.faults())
                .extracting(f -> f.code() + ":" + f.category() + ":" + f.blocking())
                .containsExactly("E10:BRAKES:true", "C01:COSMETIC_BODY:false");
        assertThat(detail.battery().percent()).isEqualTo(64);
        assertThat(detail.battery().observedAt()).isEqualTo(NOW.minusSeconds(12));
        assertThat(detail.battery().age()).isEqualTo(Duration.ofSeconds(12));
        assertThat(detail.battery().stale()).isFalse();
        assertThat(detail.timeLeft()).isEqualTo(Duration.between(NOW, ticket.deadline()));
    }

    @Test
    void br5AReadingOlderThanTheLimitIsFlaggedStaleWithItsAgeAndNeverShownAsFresh() {
        UUID vehicle = fleet.add("MAINTENANCE", null);
        reports(vehicle, 31, "HUB-AVEIRO", NOW.minus(Duration.ofMinutes(12)));
        Ticket ticket = assigned(vehicle, "P1", NOW, CARLOS);

        TechnicianTicketDetail detail = service.detail(ticket.id(), CARLOS);

        assertThat(detail.battery().stale()).isTrue();
        assertThat(detail.battery().age()).isEqualTo(Duration.ofMinutes(12));
        assertThat(detail.battery().observedAt()).isEqualTo(NOW.minus(Duration.ofMinutes(12)));
        assertThat(detail.battery().percent()).as("the last known value, flagged").isEqualTo(31);
    }

    @Test
    void br5TheLimitItselfIsStillFreshAndOneSecondOverIsStale() {
        UUID atLimit = fleet.add("MAINTENANCE", null);
        UUID over = fleet.add("MAINTENANCE", null);
        reports(atLimit, 50, "H", NOW.minus(STALE_AFTER));
        reports(over, 50, "H", NOW.minus(STALE_AFTER).minusSeconds(1));
        Ticket a = assigned(atLimit, "P1", NOW, CARLOS);
        Ticket b = assigned(over, "P2", NOW, CARLOS);

        assertThat(service.detail(a.id(), CARLOS).battery().stale()).isFalse();
        assertThat(service.detail(b.id(), CARLOS).battery().stale()).isTrue();
    }

    @Test
    void aVehicleThatNeverReportedHasUnknownBatteryHubAndNoFaultCodes() {
        Ticket ticket = assigned(fleet.add("MAINTENANCE", null), "P2", NOW, CARLOS);

        TechnicianTicketDetail detail = service.detail(ticket.id(), CARLOS);

        assertThat(detail.battery()).isNull();
        assertThat(detail.hubId()).isNull();
        assertThat(detail.faults()).isEmpty();
    }

    @Test
    void anUnlistedFaultCodeIsShownAsUnknownAndBlocking() {
        UUID vehicle = fleet.add("MAINTENANCE", null);
        reports(vehicle, 70, "H", NOW.minusSeconds(1), "ZZ99");
        Ticket ticket = assigned(vehicle, "P1", NOW, CARLOS);

        assertThat(service.detail(ticket.id(), CARLOS).faults())
                .extracting(f -> f.category() + ":" + f.blocking())
                .containsExactly("UNKNOWN:true");
    }

    // --- US3 / BR17: access ---

    @Test
    void br17AnotherTechniciansTicketAnUnassignedOneAndAnUnknownIdAreIndistinguishable() {
        Ticket brunos = assigned(fleet.add("MAINTENANCE", null), "P1", NOW, BRUNO);
        Ticket unassigned =
                tickets.insert(
                        Ticket.open(
                                fleet.add("AVAILABLE", null),
                                null,
                                "REPAIR",
                                "P1",
                                false,
                                "MOTOR",
                                "d",
                                "ines.duarte",
                                NOW,
                                SlaPolicy.defaults()));

        for (UUID id : List.of(brunos.id(), unassigned.id(), UUID.randomUUID())) {
            assertThatThrownBy(() -> service.detail(id, CARLOS))
                    .isInstanceOf(TicketNotFoundException.class);
        }
    }

    @Test
    void theSameTicketIsReadableByItsOwnerAfterAnotherTechnicianWasRefused() {
        Ticket mine = assigned(fleet.add("MAINTENANCE", null), "P1", NOW, CARLOS);

        assertThatThrownBy(() -> service.detail(mine.id(), BRUNO))
                .isInstanceOf(TicketNotFoundException.class);
        assertThat(service.detail(mine.id(), CARLOS).ticket().id()).isEqualTo(mine.id());
        assertThat(Collections.unmodifiableList(service.list(BRUNO))).isEmpty();
    }
}
