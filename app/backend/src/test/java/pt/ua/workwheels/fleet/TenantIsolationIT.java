package pt.ua.workwheels.fleet;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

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
import pt.ua.workwheels.organization.api.TenantContext;
import pt.ua.workwheels.organization.api.TenantContext.Scope;
import pt.ua.workwheels.support.PostgresTestConfiguration;
import pt.ua.workwheels.support.TestJwtConfiguration;

/**
 * ADR 0016 safety net, against the real vehicle table as an ordinary (non-superuser, non-bypass)
 * database role: the repository is called with NO organization filter, so only PostgreSQL row-level
 * security stands between the caller and other tenants.
 */
@SpringBootTest
@Import({PostgresTestConfiguration.class, TestJwtConfiguration.class})
class TenantIsolationIT {
    private static final UUID ORG_A = UUID.randomUUID();
    private static final UUID ORG_B = UUID.randomUUID();

    @Autowired private VehicleJpaRepository vehicles;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private TransactionTemplate transaction;

    private VehicleEntity entity(UUID organizationId) {
        VehicleEntity v = new VehicleEntity();
        v.setId(UUID.randomUUID());
        v.setIdentifier("RLS-" + UUID.randomUUID().toString().substring(0, 8));
        v.setType("ELECTRIC_BIKE");
        v.setState("AVAILABLE");
        v.setOrganizationId(organizationId);
        v.getAttributes().put("model", "m");
        return v;
    }

    /**
     * Three rows: one per organization and one unallocated, created under the explicit system
     * context.
     */
    private List<VehicleEntity> seed() {
        return TenantContext.system(() ->
                vehicles.saveAllAndFlush(List.of(entity(ORG_A), entity(ORG_B), entity(null))));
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
    void unfilteredQueryUnderAClientManagerScopeSeesOnlyOwnRows() {
        List<VehicleEntity> seeded = seed();

        List<VehicleEntity> visible = as(ORG_A, vehicles::findAll);

        assertThat(visible).isNotEmpty().allMatch(v -> ORG_A.equals(v.getOrganizationId()));
        assertThat(visible)
                .extracting(VehicleEntity::getId)
                .contains(seeded.get(0).getId())
                .doesNotContain(seeded.get(1).getId(), seeded.get(2).getId());
    }

    @Test
    void findByIdAndNativeSqlAreFilteredToo() {
        List<VehicleEntity> seeded = seed();

        assertThat(as(ORG_A, () -> vehicles.findById(seeded.get(1).getId()))).isEmpty();
        assertThat(as(ORG_A, () -> vehicles.findById(seeded.get(0).getId()))).isPresent();
        // The weakness of a Hibernate filter: native SQL. Row-level security covers it (inside a
        // transaction, which binds the scope).
        Integer foreign =
                as(
                        ORG_A,
                        () ->
                                transaction.execute(status ->
                                        jdbc.queryForObject(
                                                "SELECT count(*) FROM vehicle WHERE organization_id = ?",
                                                Integer.class,
                                                ORG_B)));
        assertThat(foreign).isZero();
    }

    @Test
    void withoutAnyContextNothingIsVisibleAndNothingCanBeWritten() {
        List<VehicleEntity> seeded = seed();

        assertThat(vehicles.findAll()).isEmpty();
        assertThat(vehicles.findById(seeded.get(0).getId())).isEmpty();
        assertThatThrownBy(() -> vehicles.saveAndFlush(entity(ORG_A)))
                .hasMessageContaining("row-level security");
    }

    @Test
    void operatorScopeSeesEveryOrganizationIncludingUnallocatedVehicles() {
        List<VehicleEntity> seeded = seed();

        List<VehicleEntity> visible = TenantContext.system(vehicles::findAll);

        assertThat(visible)
                .extracting(VehicleEntity::getId)
                .contains(seeded.get(0).getId(), seeded.get(1).getId(), seeded.get(2).getId());
    }

    @Test
    void organizationScopeCannotWriteIntoAnotherOrganizationOrSeeUnallocatedVehicles() {
        List<VehicleEntity> seeded = seed();

        List<VehicleEntity> visible = as(ORG_A, vehicles::findAll);
        assertThat(visible).extracting(VehicleEntity::getId).doesNotContain(seeded.get(2).getId());
        assertThatThrownBy(() -> as(ORG_A, () -> vehicles.saveAndFlush(entity(ORG_B))))
                .hasMessageContaining("row-level security");
    }

    @Test
    void aFinishedTransactionLeavesNoScopeOnThePooledConnection() {
        seed();
        as(ORG_A, vehicles::findAll);

        // Same pool, next transaction, no context: the earlier scope must not survive.
        assertThat(vehicles.findAll()).isEmpty();
        assertThat(TenantContext.current()).isNull();
    }
}
