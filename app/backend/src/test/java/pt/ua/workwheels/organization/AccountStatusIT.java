package pt.ua.workwheels.organization;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;
import pt.ua.workwheels.organization.api.MembershipService;
import pt.ua.workwheels.organization.api.Role;
import pt.ua.workwheels.support.OrganizationFixtures;
import pt.ua.workwheels.support.PostgresTestConfiguration;
import pt.ua.workwheels.support.TestJwtConfiguration;

/** WW-85 T014: contract of {@link MembershipService#isDeactivated} on PostgreSQL. */
@SpringBootTest
@Import({PostgresTestConfiguration.class, TestJwtConfiguration.class})
class AccountStatusIT {
    @Autowired private MembershipService memberships;
    @Autowired private JdbcClient jdbc;
    @Autowired private TransactionTemplate tx;

    private OrganizationFixtures db;
    private String person;

    /** The database is shared by the suite: a pending row would be retried by other tests. */
    @AfterEach
    void leaveNothingToSynchronize() {
        jdbc.sql("UPDATE account SET idp_sync = 'DONE' WHERE subject = ? AND idp_sync = 'PENDING'")
                .param(person)
                .update();
    }

    @BeforeEach
    void person() {
        db = new OrganizationFixtures(jdbc, tx);
        var org = db.client("Status");
        person =
                db.member(
                        "status-" + UUID.randomUUID(),
                        org.id(),
                        org.defaultDepartment(),
                        Role.EMPLOYEE);
    }

    @Test
    void anActiveAccountIsNotDeactivated() {
        assertThat(memberships.isDeactivated(person)).isFalse();
    }

    @Test
    void aSubjectWithoutAnAccountIsNotDeactivated() {
        assertThat(memberships.isDeactivated("unknown-" + UUID.randomUUID())).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {"NONE", "PENDING", "DONE"})
    void aDeactivatedAccountIsDeactivatedWhateverItsSynchronizationState(String sync) {
        db.deactivate(person);
        jdbc.sql("UPDATE account SET idp_sync = ? WHERE subject = ?").params(sync, person).update();

        assertThat(memberships.isDeactivated(person)).isTrue();
    }

    /** It reads in its own transaction: inside a running one the caller's scope would apply. */
    @Test
    void itRefusesToRunInsideARunningTransaction() {
        assertThatThrownBy(() -> tx.execute(status -> memberships.isDeactivated(person)))
                .isInstanceOf(IllegalStateException.class);
    }
}
