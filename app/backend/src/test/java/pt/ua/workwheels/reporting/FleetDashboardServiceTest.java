package pt.ua.workwheels.reporting;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionOperations;
import pt.ua.workwheels.fleet.api.FleetInventory;
import pt.ua.workwheels.fleet.api.FleetInventoryQuery;
import pt.ua.workwheels.fleet.api.InventoryVehicle;
import pt.ua.workwheels.maintenance.api.TicketSummary;
import pt.ua.workwheels.maintenance.api.TicketSummaryQuery;
import pt.ua.workwheels.organization.api.ClientDirectory;
import pt.ua.workwheels.organization.api.ClientOrganization;
import pt.ua.workwheels.reporting.application.FleetDashboard;
import pt.ua.workwheels.reporting.application.FleetDashboardService;
import pt.ua.workwheels.reporting.application.TicketPanel;
import pt.ua.workwheels.reporting.domain.DashboardValidationException;
import pt.ua.workwheels.reporting.domain.ShortagePolicy;
import pt.ua.workwheels.reporting.domain.UnknownClientException;

/** The dashboard service against fakes of the three read interfaces and a fixed clock. */
class FleetDashboardServiceTest {
    private static final Instant NOW = Instant.parse("2026-12-07T10:00:00Z");
    private static final UUID HOSPITAL = UUID.randomUUID();
    private static final UUID UNIVERSITY = UUID.randomUUID();

    private final AtomicInteger inventoryReads = new AtomicInteger();
    private final AtomicInteger transactions = new AtomicInteger();
    private final AtomicBoolean inTransaction = new AtomicBoolean();

    /** Records that the work runs inside it, so the reads can check they share it. */
    private final TransactionOperations transaction =
            new TransactionOperations() {
                @Override
                public <T> T execute(TransactionCallback<T> action) {
                    transactions.incrementAndGet();
                    inTransaction.set(true);
                    try {
                        return action.doInTransaction(null);
                    } finally {
                        inTransaction.set(false);
                    }
                }
            };

    private final java.util.List<Boolean> readsInTransaction =
            new java.util.concurrent.CopyOnWriteArrayList<>();
    private final FleetInventoryQuery inventory =
            () -> {
                readsInTransaction.add(inTransaction.get());
                inventoryReads.incrementAndGet();
                return new FleetInventory(
                        List.of("AVAILABLE", "RESERVED", "IN_USE", "MAINTENANCE", "RETIRED"),
                        List.of("ELECTRIC_BIKE", "CARGO_BIKE"),
                        List.of(
                                new InventoryVehicle(
                                        UUID.randomUUID(),
                                        "ELECTRIC_BIKE",
                                        "AVAILABLE",
                                        false,
                                        HOSPITAL),
                                new InventoryVehicle(
                                        UUID.randomUUID(),
                                        "CARGO_BIKE",
                                        "MAINTENANCE",
                                        true,
                                        UNIVERSITY),
                                new InventoryVehicle(
                                        UUID.randomUUID(), "CARGO_BIKE", "AVAILABLE", true, null)));
            };
    private final ClientDirectory clients =
            () -> {
                readsInTransaction.add(inTransaction.get());
                return List.of(
                        new ClientOrganization(HOSPITAL, "Hospital da Ria"),
                        new ClientOrganization(UNIVERSITY, "Universidade de Aveiro"));
            };
    private final TicketSummaryQuery tickets = () -> new TicketSummary(7, 3, 2);

    private FleetDashboardService service(ShortagePolicy policy) {
        return new FleetDashboardService(
                inventory, clients, tickets, policy, Clock.fixed(NOW, ZoneOffset.UTC), transaction);
    }

    private final FleetDashboardService service = service(ShortagePolicy.defaults());

    @Test
    void theOverviewCarriesTheReadTimeTheOptionsAndTheCounts() {
        FleetDashboard dashboard = service.overview(null, null);

        assertThat(dashboard.generatedAt()).isEqualTo(NOW);
        assertThat(dashboard.typeOptions()).containsExactly("ELECTRIC_BIKE", "CARGO_BIKE");
        assertThat(dashboard.clientOptions())
                .extracting(c -> c.name())
                .containsExactly("Hospital da Ria", "Universidade de Aveiro");
        assertThat(dashboard.overview().total()).isEqualTo(3);
        assertThat(dashboard.overview().unallocated()).isEqualTo(1);
        assertThat(dashboard.overview().shortages()).isEqualTo(1);
    }

    @Test
    void ac5TheVehiclesAreReadOnceSoEveryCountComesFromOneSnapshot() {
        service.overview(HOSPITAL, "ELECTRIC_BIKE");

        assertThat(inventoryReads).hasValue(1);
    }

    @Test
    void ac5TheClientsAndTheVehiclesAreReadInOneTransactionSoOneAnswerIsOneSnapshot() {
        service.overview(HOSPITAL, null);

        assertThat(transactions).hasValue(1);
        assertThat(readsInTransaction).hasSize(2).containsOnly(true);
    }

    @Test
    void w26D3TheAnswerCarriesTheConfiguredThresholdSoTheScreenCanWordIt() {
        assertThat(service.overview(null, null).shortageThreshold()).isZero();
        assertThat(service(new ShortagePolicy(2, false)).overview(null, null).shortageThreshold())
                .isEqualTo(2);
    }

    @Test
    void ac2AClientFilterIsApplied() {
        FleetDashboard dashboard = service.overview(HOSPITAL, null);

        assertThat(dashboard.overview().total()).isEqualTo(1);
        assertThat(dashboard.overview().unallocated()).isNull();
        assertThat(dashboard.overview().filter().clientId()).isEqualTo(HOSPITAL);
    }

    @Test
    void w26D11AnUnknownTypeIsAValidationErrorOnTheTypeField() {
        assertThatThrownBy(() -> service.overview(null, "SCOOTER"))
                .isInstanceOfSatisfying(
                        DashboardValidationException.class,
                        e -> assertThat(e.field()).isEqualTo("type"));
    }

    @Test
    void w26D11AnOrganizationThatIsNotAClientIsNotFound() {
        assertThatThrownBy(() -> service.overview(UUID.randomUUID(), null))
                .isInstanceOf(UnknownClientException.class);
    }

    @Test
    void aBlankTypeMeansNoTypeFilter() {
        assertThat(service.overview(null, "  ").overview().filter().type()).isNull();
        assertThat(service.overview(null, "").overview().total()).isEqualTo(3);
    }

    @Test
    void w26D4ThePolicyIsTheConfiguredOne() {
        // Hospital's only available vehicle is inactive.
        assertThat(service(new ShortagePolicy(0, true)).overview(null, null).overview().shortages())
                .isEqualTo(2);
    }

    @Test
    void ac4TheTicketPanelPassesTheMaintenanceCountsThroughWithTheReadTime() {
        TicketPanel panel = service.tickets();

        assertThat(panel.generatedAt()).isEqualTo(NOW);
        assertThat(panel.open()).isEqualTo(7);
        assertThat(panel.unassigned()).isEqualTo(3);
        assertThat(panel.nearDeadline()).isEqualTo(2);
    }
}
