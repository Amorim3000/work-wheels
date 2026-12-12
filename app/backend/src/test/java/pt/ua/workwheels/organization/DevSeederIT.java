package pt.ua.workwheels.organization;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;

import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import pt.ua.workwheels.organization.api.UseRulesProvisioning;
import pt.ua.workwheels.support.PostgresTestConfiguration;
import pt.ua.workwheels.support.TestJwtConfiguration;

/**
 * The development seed against real PostgreSQL: one default department per organization,
 * idempotent, and one bad persona cannot stop the rest.
 */
@SpringBootTest
@Import({PostgresTestConfiguration.class, TestJwtConfiguration.class})
class DevSeederIT {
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

    private long count(String sql, Object... params) {
        return jdbc.sql(sql).params(params).query(Long.class).single();
    }

    @Test
    void seedsOneDefaultDepartmentPerClientOrganizationAndTheRightMemberships() {
        given(authentik.userUuid(anyString()))
                .willAnswer(i -> Optional.of("uuid-of-" + i.getArgument(0)));

        new DevSeeder(appJdbc, authentik, occupancy, tx, useRules).run(null);

        assertThat(
                        count(
                                "SELECT count(*) FROM department WHERE organization_id = ? AND is_default",
                                DevSeeder.HOSPITAL))
                .isEqualTo(1);
        assertThat(
                        jdbc.sql(
                                        "SELECT id FROM department WHERE organization_id = ? AND is_default")
                                .param(DevSeeder.HOSPITAL)
                                .query(UUID.class)
                                .single())
                .as("the hospital's default is Mobility & Facilities, not Rehabilitation")
                .isEqualTo(DevSeeder.FACILITIES);
        assertThat(
                        jdbc.sql(
                                        "SELECT id FROM department WHERE organization_id = ? AND is_default")
                                .param(DevSeeder.UNIVERSITY)
                                .query(UUID.class)
                                .single())
                .isEqualTo(DevSeeder.CAMPUS);
        assertThat(
                        count(
                                "SELECT count(*) FROM membership WHERE subject = 'uuid-of-rui.tavares' AND role = 'CLIENT_MANAGER' AND organization_id = ?",
                                DevSeeder.HOSPITAL))
                .isEqualTo(1);
        assertThat(
                        count(
                                "SELECT count(*) FROM membership WHERE subject = 'uuid-of-platform.admin' AND role = 'ADMIN' AND organization_id IS NULL"))
                .isEqualTo(1);
    }

    @Test
    void runningTheSeedAgainChangesNothing() {
        given(authentik.userUuid(anyString()))
                .willAnswer(i -> Optional.of("uuid-of-" + i.getArgument(0)));
        new DevSeeder(appJdbc, authentik, occupancy, tx, useRules).run(null);
        long memberships = count("SELECT count(*) FROM membership");
        long departments = count("SELECT count(*) FROM department");

        new DevSeeder(appJdbc, authentik, occupancy, tx, useRules).run(null);

        assertThat(count("SELECT count(*) FROM membership")).isEqualTo(memberships);
        assertThat(count("SELECT count(*) FROM department")).isEqualTo(departments);
    }

    @Test
    void aMissingOrFailingPersonaIsSkippedAndTheOthersAreStillSeeded() {
        given(authentik.userUuid(anyString()))
                .willAnswer(i -> Optional.of("uuid2-of-" + i.getArgument(0)));
        given(authentik.userUuid("ines.duarte"))
                .willThrow(new IllegalStateException("Authentik unavailable"));
        given(authentik.userUuid("carlos.mendes")).willReturn(Optional.empty());

        new DevSeeder(appJdbc, authentik, occupancy, tx, useRules).run(null);

        assertThat(
                        count(
                                "SELECT count(*) FROM membership WHERE subject IN ('uuid2-of-ines.duarte', 'uuid2-of-carlos.mendes')"))
                .isZero();
        assertThat(count("SELECT count(*) FROM membership WHERE subject = 'uuid2-of-sofia.lima'"))
                .isEqualTo(1);
    }

    /** use_rules has row-level security: read and write it in the explicit system scope. */
    private <T> T system(java.util.function.Supplier<T> work) {
        return pt.ua.workwheels.organization.api.TenantContext.system(
                () -> tx.execute(status -> work.get()));
    }

    @Test
    void clientOrganizationsGetTheDefaultRulesAndARerunKeepsAChangedValue() {
        // WW-23: the seed initializes the rules but never overwrites a client manager's change.
        given(authentik.userUuid(anyString()))
                .willAnswer(i -> Optional.of("uuid3-of-" + i.getArgument(0)));
        new DevSeeder(appJdbc, authentik, occupancy, tx, useRules).run(null);
        long rows =
                system(() ->
                        count(
                                "SELECT count(*) FROM use_rules WHERE organization_id IN (?, ?)",
                                DevSeeder.HOSPITAL,
                                DevSeeder.UNIVERSITY));
        assertThat(rows).isEqualTo(2);
        system(() ->
                jdbc.sql(
                                "UPDATE use_rules SET turnaround_minutes = 25, version = version + 1 WHERE organization_id = ?")
                        .param(DevSeeder.HOSPITAL)
                        .update());
        try {
            new DevSeeder(appJdbc, authentik, occupancy, tx, useRules).run(null);
            long turnaround =
                    system(() ->
                            count(
                                    "SELECT turnaround_minutes FROM use_rules WHERE organization_id = ?",
                                    DevSeeder.HOSPITAL));
            assertThat(turnaround).isEqualTo(25);
        } finally {
            system(() ->
                    jdbc.sql(
                                    "UPDATE use_rules SET turnaround_minutes = 10 WHERE organization_id = ?")
                            .param(DevSeeder.HOSPITAL)
                            .update());
        }
    }

    @Test
    void aClientOrganizationIsNeverLeftWithoutItsRules() {
        // The organization and its default rules are one unit: if the rules cannot be written,
        // the organization is not created either, so a later run starts from a clean state.
        UUID organization = UUID.randomUUID();
        UseRulesProvisioning failing =
                id -> {
                    throw new IllegalStateException("rules unavailable");
                };
        DevSeeder seeder = new DevSeeder(appJdbc, authentik, occupancy, tx, failing);

        org.assertj.core.api.Assertions.assertThatThrownBy(
                        () -> seeder.org(organization, "Atomic seed test", "CLIENT"))
                .hasMessageContaining("rules unavailable");

        assertThat(
                        system(() ->
                                count(
                                        "SELECT count(*) FROM organization WHERE id = ?",
                                        organization)))
                .isZero();
    }
}
