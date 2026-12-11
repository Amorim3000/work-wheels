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
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;
import pt.ua.workwheels.fleet.adapter.persistence.VehicleEntity;
import pt.ua.workwheels.fleet.adapter.persistence.VehicleJpaRepository;
import pt.ua.workwheels.maintenance.adapter.persistence.TicketEntity;
import pt.ua.workwheels.maintenance.adapter.persistence.TicketJpaRepository;
import pt.ua.workwheels.organization.api.TenantContext;
import pt.ua.workwheels.organization.api.TenantContext.Scope;
import pt.ua.workwheels.support.PostgresTestConfiguration;
import pt.ua.workwheels.support.TestJwtConfiguration;

/**
 * BR17 and ADR 0016 for the ticket table, against PostgreSQL as an ordinary (non-superuser,
 * non-bypass) role: the repository is called with NO organization filter, so only row-level
 * security stands between the caller and another tenant's tickets.
 */
@SpringBootTest
@Import({PostgresTestConfiguration.class, TestJwtConfiguration.class})
class TicketTenantIsolationIT {
    private static final UUID ORG_A = UUID.randomUUID();
    private static final UUID ORG_B = UUID.randomUUID();

    @Autowired private TicketJpaRepository tickets;
    @Autowired private VehicleJpaRepository vehicles;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private TransactionTemplate transaction;

    private UUID vehicle() {
        VehicleEntity v = new VehicleEntity();
        v.setId(UUID.randomUUID());
        v.setIdentifier("TRLS-" + UUID.randomUUID().toString().substring(0, 8));
        v.setType("ELECTRIC_BIKE");
        v.setState("AVAILABLE");
        v.getAttributes().put("model", "m");
        TenantContext.system(() -> vehicles.saveAndFlush(v));
        return v.getId();
    }

    private TicketEntity entity(UUID organizationId) {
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

    /**
     * One ticket per organization and one without organization, under the explicit system scope.
     */
    private List<TicketEntity> seed() {
        return TenantContext.system(
                () -> tickets.saveAllAndFlush(List.of(entity(ORG_A), entity(ORG_B), entity(null))));
    }

    private static <T> T as(UUID organizationId, Supplier<T> work) {
        return TenantContext.call(Scope.of(organizationId), work);
    }

    @Test
    void applicationRoleIsSubjectToRowLevelSecurity() {
        // If this fails the other tests prove nothing: a superuser or BYPASSRLS role ignores every
        // policy.
        Boolean exempt =
                jdbc.queryForObject(
                        "SELECT rolsuper OR rolbypassrls FROM pg_roles WHERE rolname = current_user",
                        Boolean.class);
        assertThat(exempt).isFalse();
    }

    @Test
    void theTicketTableHasRowLevelSecurityEnabledAndForced() {
        Boolean enabled =
                jdbc.queryForObject(
                        "SELECT relrowsecurity AND relforcerowsecurity FROM pg_class WHERE relname = 'maintenance_ticket'",
                        Boolean.class);
        assertThat(enabled)
                .as("ENABLE and FORCE row level security on maintenance_ticket")
                .isTrue();
    }

    @Test
    void br17AnUnfilteredQueryUnderAnOrganizationScopeSeesOnlyOwnTickets() {
        List<TicketEntity> seeded = seed();

        List<TicketEntity> visible = as(ORG_A, tickets::findAll);

        assertThat(visible).isNotEmpty().allMatch(t -> ORG_A.equals(t.getOrganizationId()));
        assertThat(visible)
                .extracting(TicketEntity::getId)
                .contains(seeded.get(0).getId())
                .doesNotContain(seeded.get(1).getId(), seeded.get(2).getId());
    }

    @Test
    void br17ADirectReadOfAnotherOrganizationsTicketFindsNothingAndNativeSqlIsFilteredToo() {
        List<TicketEntity> seeded = seed();

        assertThat(as(ORG_A, () -> tickets.findById(seeded.get(1).getId()))).isEmpty();
        assertThat(as(ORG_A, () -> tickets.findById(seeded.get(0).getId()))).isPresent();
        Integer foreign =
                as(
                        ORG_A,
                        () ->
                                transaction.execute(status ->
                                        jdbc.queryForObject(
                                                "SELECT count(*) FROM maintenance_ticket WHERE organization_id = ?",
                                                Integer.class,
                                                ORG_B)));
        assertThat(foreign).isZero();
    }

    @Test
    void withoutAnyContextNothingIsVisibleAndNothingCanBeWritten() {
        List<TicketEntity> seeded = seed();

        assertThat(tickets.findAll()).isEmpty();
        assertThat(tickets.findById(seeded.get(0).getId())).isEmpty();
        assertThatThrownBy(() -> tickets.saveAndFlush(entity(ORG_A)))
                .hasMessageContaining("row-level security");
    }

    @Test
    void anOperatorScopeSeesEveryOrganizationIncludingTicketsOfUnallocatedVehicles() {
        List<TicketEntity> seeded = seed();

        List<TicketEntity> visible = TenantContext.system(tickets::findAll);

        assertThat(visible)
                .extracting(TicketEntity::getId)
                .contains(seeded.get(0).getId(), seeded.get(1).getId(), seeded.get(2).getId());
    }

    @Test
    void anOrganizationScopeCannotWriteIntoAnotherOrganizationOrSeeTicketsWithoutOrganization() {
        List<TicketEntity> seeded = seed();

        List<TicketEntity> visible = as(ORG_A, tickets::findAll);
        assertThat(visible).extracting(TicketEntity::getId).doesNotContain(seeded.get(2).getId());
        assertThatThrownBy(() -> as(ORG_A, () -> tickets.saveAndFlush(entity(ORG_B))))
                .hasMessageContaining("row-level security");
    }

    @Test
    void aFinishedTransactionLeavesNoScopeOnThePooledConnection() {
        seed();
        as(ORG_A, tickets::findAll);

        assertThat(tickets.findAll()).isEmpty();
        assertThat(TenantContext.current()).isNull();
    }

    // BR6: the partial unique index is the authority for "one unresolved ticket per vehicle and
    // fault category", independent of any application check.

    @Test
    void br6TheDatabaseRefusesASecondUnresolvedTicketForTheSameVehicleAndCategory() {
        TicketEntity first = entity(ORG_A);
        TenantContext.system(() -> tickets.saveAndFlush(first));
        TicketEntity duplicate = entity(ORG_A);
        duplicate.setVehicleId(first.getVehicleId());
        duplicate.setFaultCategory(first.getFaultCategory());

        assertThatThrownBy(() -> TenantContext.system(() -> tickets.saveAndFlush(duplicate)))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void br6OnceTheFirstIsResolvedANewUnresolvedTicketIsAllowed() {
        TicketEntity first = entity(ORG_A);
        TenantContext.system(() -> tickets.saveAndFlush(first));
        first.setStatus("RESOLVED");
        TenantContext.system(() -> tickets.saveAndFlush(first));
        TicketEntity again = entity(ORG_A);
        again.setVehicleId(first.getVehicleId());
        again.setFaultCategory(first.getFaultCategory());

        TicketEntity saved = TenantContext.system(() -> tickets.saveAndFlush(again));

        assertThat(saved.getId()).isNotNull();
    }
}
