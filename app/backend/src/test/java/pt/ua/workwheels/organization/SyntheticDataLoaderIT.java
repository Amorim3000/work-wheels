package pt.ua.workwheels.organization;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.UUID;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.support.TransactionTemplate;
import pt.ua.workwheels.organization.api.TenantContext;
import pt.ua.workwheels.support.PostgresTestConfiguration;
import pt.ua.workwheels.support.TestJwtConfiguration;

/**
 * Loading twice against real PostgreSQL leaves the same rows (idempotency), and the loader runs on
 * startup when enabled.
 */
@SpringBootTest(properties = "work-wheels.seed.synthetic.enabled=true")
@Import({PostgresTestConfiguration.class, TestJwtConfiguration.class})
class SyntheticDataLoaderIT {
    @Autowired private SyntheticDataLoader loader;
    @Autowired private JdbcClient jdbc;
    @Autowired private TransactionTemplate tx;
    @MockitoBean private AuthentikClient authentik;
    @MockitoBean private InvitationMailer mailer;

    /**
     * The vehicle table is under row-level security (ADR 0016): direct SQL needs the explicit
     * system scope inside a transaction.
     */
    private <T> T system(Supplier<T> work) {
        return TenantContext.system(() -> tx.execute(status -> work.get()));
    }

    private long count(String sql) {
        return system(() -> jdbc.sql(sql).query(Long.class).single());
    }

    @Test
    void runningTwiceKeepsTheSameRowCounts() {
        loader.load();
        long orgs = count("SELECT count(*) FROM organization");
        long depts = count("SELECT count(*) FROM department");
        long vehicles = count("SELECT count(*) FROM vehicle");
        long attributes = count("SELECT count(*) FROM vehicle_attribute");

        loader.load();

        assertThat(count("SELECT count(*) FROM organization")).isEqualTo(orgs);
        assertThat(count("SELECT count(*) FROM department")).isEqualTo(depts);
        assertThat(count("SELECT count(*) FROM vehicle")).isEqualTo(vehicles);
        assertThat(count("SELECT count(*) FROM vehicle_attribute")).isEqualTo(attributes);
        assertThat(count("SELECT count(*) FROM vehicle WHERE identifier LIKE 'bike-%'"))
                .isGreaterThanOrEqualTo(SyntheticDataset.VEHICLE_COUNT);
        assertThat(
                        count(
                                "SELECT count(*) FROM organization WHERE id IN ('bf1e5b18-4b4e-42df-874e-899838608531','c5a995de-49f9-4541-9e48-57186f68e851','7d2f4c9e-5b1a-4f6e-9c3d-1e8a0b7c4d22')"))
                .isEqualTo(3);
        assertThat(
                        count(
                                "SELECT count(*) FROM department WHERE organization_id IN (SELECT id FROM organization WHERE name IN ('Work Wheels','Hospital da Ria','Universidade de Aveiro'))"))
                .isEqualTo(6);
    }

    @Test
    void refusesToAdoptAVehicleOwnedByAnotherOrganization() {
        loader.load();
        UUID owner =
                system(() ->
                        jdbc.sql(
                                        "SELECT organization_id FROM vehicle WHERE identifier = 'bike-001'")
                                .query(UUID.class)
                                .single());
        UUID other =
                system(() ->
                        jdbc.sql("SELECT id FROM organization WHERE id <> ? LIMIT 1")
                                .param(owner)
                                .query(UUID.class)
                                .single());
        system(() ->
                jdbc.sql("UPDATE vehicle SET organization_id = ? WHERE identifier = 'bike-001'")
                        .param(other)
                        .update());
        try {
            assertThatThrownBy(loader::load)
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("bike-001");
        } finally {
            system(() ->
                    jdbc.sql("UPDATE vehicle SET organization_id = ? WHERE identifier = 'bike-001'")
                            .param(owner)
                            .update());
        }
    }

    @Test
    void refusesToAdoptADepartmentWhoseIdHoldsOtherContent() {
        loader.load();
        UUID id = SyntheticDataset.RESEARCH_LOGISTICS;
        system(() ->
                jdbc.sql("UPDATE department SET name = 'Edited by a user' WHERE id = ?")
                        .param(id)
                        .update());
        try {
            assertThatThrownBy(loader::load)
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining(id.toString());
        } finally {
            system(() ->
                    jdbc.sql("UPDATE department SET name = 'Research Logistics' WHERE id = ?")
                            .param(id)
                            .update());
        }
    }

    private UUID defaultDepartmentOf(UUID organization) {
        // single() fails unless there is exactly one: the V8 rule, asked of the database.
        return system(() ->
                jdbc.sql("SELECT id FROM department WHERE organization_id = ? AND is_default")
                        .param(organization)
                        .query(UUID.class)
                        .single());
    }

    @Test
    void everyLoadedOrganizationEndsWithExactlyOneDefaultDepartment() {
        loader.load();
        String loaded = "('Work Wheels','Hospital da Ria','Universidade de Aveiro')";
        assertThat(count("SELECT count(*) FROM organization WHERE name IN " + loaded)).isEqualTo(3);
        assertThat(
                        count(
                                "SELECT count(*) FROM organization o WHERE o.name IN "
                                        + loaded
                                        + " AND (SELECT count(*) FROM department d"
                                        + " WHERE d.organization_id = o.id AND d.is_default) <> 1"))
                .isZero();
    }

    @Test
    void theDevelopmentSeedRunAfterTheLoaderKeepsTheLoadedDefaults() {
        // Both seeds use the same ids. This order made DevSeederIT fail depending on which
        // integration test class ran first, so it is pinned here instead of left to test order.
        loader.load();
        new DevSeeder(jdbc, authentik).run(null);

        assertThat(defaultDepartmentOf(DevSeeder.HOSPITAL)).isEqualTo(DevSeeder.FACILITIES);
        assertThat(defaultDepartmentOf(DevSeeder.UNIVERSITY)).isEqualTo(DevSeeder.CAMPUS);
        assertThat(defaultDepartmentOf(DevSeeder.WORK_WHEELS)).isEqualTo(DevSeeder.OPERATIONS);
    }

    @Test
    void refusesToAdoptADepartmentWhoseDefaultFlagDiffers() {
        loader.load();
        UUID id = DevSeeder.FACILITIES;
        system(() ->
                jdbc.sql("UPDATE department SET is_default = false WHERE id = ?")
                        .param(id)
                        .update());
        try {
            assertThatThrownBy(loader::load)
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining(id.toString());
        } finally {
            system(() ->
                    jdbc.sql("UPDATE department SET is_default = true WHERE id = ?")
                            .param(id)
                            .update());
        }
    }

    @Test
    void refusesToAcceptAVehicleWhoseAttributesWereEdited() {
        loader.load();
        String where =
                " WHERE attribute_name = 'model' AND vehicle_id = (SELECT id FROM vehicle WHERE identifier = 'bike-002')";
        String original =
                system(() ->
                        jdbc.sql("SELECT attribute_value FROM vehicle_attribute" + where)
                                .query(String.class)
                                .single());
        system(() ->
                jdbc.sql("UPDATE vehicle_attribute SET attribute_value = 'edited'" + where)
                        .update());
        try {
            assertThatThrownBy(loader::load)
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("bike-002");
        } finally {
            system(() ->
                    jdbc.sql("UPDATE vehicle_attribute SET attribute_value = ?" + where)
                            .param(original)
                            .update());
        }
    }
}
