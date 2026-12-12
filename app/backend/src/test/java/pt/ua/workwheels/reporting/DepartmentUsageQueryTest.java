package pt.ua.workwheels.reporting;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.SimpleTransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;
import pt.ua.workwheels.organization.api.DepartmentQuery;
import pt.ua.workwheels.organization.api.DepartmentQuota;
import pt.ua.workwheels.organization.api.DepartmentRef;
import pt.ua.workwheels.reporting.application.DepartmentUsageQuery;
import pt.ua.workwheels.reporting.domain.CompletedTrip;
import pt.ua.workwheels.reporting.domain.CompletedTripSource;
import pt.ua.workwheels.reporting.domain.CurrentDepartmentUsage;
import pt.ua.workwheels.reporting.domain.DepartmentUsageReport;
import pt.ua.workwheels.reporting.domain.QuotaUsageSource;

/** The composition with fake sources: booking does not exist, so these are test doubles only. */
class DepartmentUsageQueryTest {
    private static final Instant NOW = Instant.parse("2026-12-07T10:00:00Z");
    private final UUID organization = UUID.randomUUID();
    private final DepartmentRef general =
            new DepartmentRef(UUID.randomUUID(), organization, "General", true);
    private final DepartmentRef radiology =
            new DepartmentRef(UUID.randomUUID(), organization, "Radiology", false);
    private final AtomicInteger transactions = new AtomicInteger();

    private DepartmentUsageQuery query(QuotaUsageSource usage, CompletedTripSource trips) {
        DepartmentQuery departments =
                new DepartmentQuery() {
                    @Override
                    public List<DepartmentRef> departmentsOf(UUID id) {
                        return id.equals(organization) ? List.of(general, radiology) : List.of();
                    }

                    @Override
                    public Optional<DepartmentRef> find(UUID id) {
                        return Optional.empty();
                    }
                };
        TransactionTemplate tx =
                new TransactionTemplate(
                        new org.springframework.transaction.PlatformTransactionManager() {
                            @Override
                            public SimpleTransactionStatus getTransaction(TransactionDefinition d) {
                                transactions.incrementAndGet();
                                return new SimpleTransactionStatus();
                            }

                            @Override
                            public void commit(
                                    org.springframework.transaction.TransactionStatus status) {}

                            @Override
                            public void rollback(
                                    org.springframework.transaction.TransactionStatus status) {}
                        });
        return new DepartmentUsageQuery(
                departments,
                id ->
                        Optional.of(
                                new DepartmentQuota(
                                        id, organization, 5, 4, id.equals(radiology.id()) ? 4 : 0)),
                Optional.ofNullable(usage),
                Optional.ofNullable(trips),
                Clock.fixed(NOW, ZoneOffset.UTC),
                tx);
    }

    private static final CompletedTripSource NO_TRIPS = (organization, from, to) -> List.of();

    @Test
    void everyDepartmentAppearsAndZeroMeansTheSourceFoundNothing() {
        DepartmentUsageReport report =
                query((org, asOf) -> Map.of(radiology.id(), 4), NO_TRIPS)
                        .report(organization, null, null);

        assertThat(report.current().orElseThrow())
                .extracting(
                        CurrentDepartmentUsage::departmentName,
                        CurrentDepartmentUsage::usage,
                        CurrentDepartmentUsage::effectiveQuota,
                        CurrentDepartmentUsage::configuredQuota)
                .containsExactly(
                        org.assertj.core.groups.Tuple.tuple("General", 0, 0, 5),
                        org.assertj.core.groups.Tuple.tuple("Radiology", 4, 4, 5));
        assertThat(report.historical().orElseThrow()).hasSize(2);
        assertThat(report.asOf()).isEqualTo(NOW);
        assertThat(transactions).hasValue(2);
    }

    @Test
    void withoutABookingSourceBothSectionsAreUnavailableNeverZero() {
        DepartmentUsageReport report = query(null, null).report(organization, null, null);

        assertThat(report.current()).isEmpty();
        assertThat(report.historical()).isEmpty();
    }

    @Test
    void aFailingSourceOnlyTakesDownItsOwnSection() {
        DepartmentUsageReport noUsage =
                query(
                                (org, asOf) -> {
                                    throw new IllegalStateException("usage down");
                                },
                                NO_TRIPS)
                        .report(organization, null, null);
        DepartmentUsageReport noTrips =
                query(
                                (org, asOf) -> Map.of(),
                                (org, from, to) -> {
                                    throw new IllegalStateException("trips down");
                                })
                        .report(organization, null, null);

        assertThat(noUsage.current()).isEmpty();
        assertThat(noUsage.historical()).isPresent();
        assertThat(noTrips.current()).isPresent();
        assertThat(noTrips.historical()).isEmpty();
    }

    @Test
    void theSourcesAreAskedForTheCallersOrganizationAndTheRequestedPeriod() {
        Object[] asked = new Object[3];
        query(
                        (org, asOf) -> Map.of(),
                        (org, from, to) -> {
                            asked[0] = org;
                            asked[1] = from;
                            asked[2] = to;
                            return List.<CompletedTrip>of();
                        })
                .report(organization, "2026-10-25", "2026-10-26");

        assertThat(asked)
                .containsExactly(
                        organization,
                        Instant.parse("2026-10-24T23:00:00Z"),
                        Instant.parse("2026-10-26T00:00:00Z"));
    }
}
