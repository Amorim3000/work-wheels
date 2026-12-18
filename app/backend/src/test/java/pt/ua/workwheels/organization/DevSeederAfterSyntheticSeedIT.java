package pt.ua.workwheels.organization;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import pt.ua.workwheels.seed.SyntheticDataLoader;
import pt.ua.workwheels.support.PostgresTestConfiguration;
import pt.ua.workwheels.support.TestJwtConfiguration;

/**
 * Both seeds use the same organization and department ids. This order made DevSeederIT fail
 * depending on which integration test class ran first, so it is pinned here instead of left to test
 * order. Lives in the organization package because DevSeeder is internal to it; the synthetic
 * loader moved to the seed composition package (WW-105, XD-16).
 */
@SpringBootTest(properties = "work-wheels.seed.synthetic.enabled=true")
@Import({PostgresTestConfiguration.class, TestJwtConfiguration.class})
class DevSeederAfterSyntheticSeedIT {
    @Autowired private SyntheticDataLoader loader;
    @Autowired private JdbcClient appJdbc;
    @Autowired private org.springframework.core.env.Environment environment;

    /**
     * Fixtures and checks on persisted rows go through a cross-organization verification
     * connection: the organization tables have row-level security (WW-22).
     */
    private JdbcClient jdbc;

    @org.junit.jupiter.api.BeforeEach
    void verificationConnection() {
        jdbc = pt.ua.workwheels.support.SystemJdbc.client(environment);
    }

    @Autowired private pt.ua.workwheels.organization.api.HubOccupancy occupancy;
    @Autowired private org.springframework.transaction.support.TransactionTemplate tx;
    @Autowired private pt.ua.workwheels.organization.api.UseRulesProvisioning useRules;
    @MockitoBean private AuthentikClient authentik;
    @MockitoBean private InvitationMailer mailer;

    private UUID defaultDepartmentOf(UUID organization) {
        // single() fails unless there is exactly one: the V8 rule, asked of the database.
        return jdbc.sql("SELECT id FROM department WHERE organization_id = ? AND is_default")
                .param(organization)
                .query(UUID.class)
                .single();
    }

    @Test
    void theDevelopmentSeedRunAfterTheLoaderKeepsTheLoadedDefaults() {
        loader.load();
        new DevSeeder(appJdbc, authentik, occupancy, tx, useRules).run(null);

        assertThat(defaultDepartmentOf(DevSeeder.HOSPITAL)).isEqualTo(DevSeeder.FACILITIES);
        assertThat(defaultDepartmentOf(DevSeeder.UNIVERSITY)).isEqualTo(DevSeeder.CAMPUS);
        assertThat(defaultDepartmentOf(DevSeeder.WORK_WHEELS)).isEqualTo(DevSeeder.OPERATIONS);
    }
}
