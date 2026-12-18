package pt.ua.workwheels.organization;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;
import pt.ua.workwheels.organization.api.Role;
import pt.ua.workwheels.organization.api.TenantContext;
import pt.ua.workwheels.organization.domain.MembershipRefusal;
import pt.ua.workwheels.organization.domain.MembershipRefusal.Code;
import pt.ua.workwheels.support.OrganizationFixtures;
import pt.ua.workwheels.support.OrganizationFixtures.Org;
import pt.ua.workwheels.support.PostgresTestConfiguration;
import pt.ua.workwheels.support.TestJwtConfiguration;

/**
 * DEC-08 (Pending PO approval) through the shared role-change service, as WW-86 calls it (an ADMIN
 * removing CLIENT_MANAGER): no WW-22 route can remove that role. Sequential and concurrent
 * (C-22-05).
 */
@SpringBootTest
@Import({PostgresTestConfiguration.class, TestJwtConfiguration.class})
class LastClientManagerIT {
    private static final Set<Role> ADMIN = EnumSet.of(Role.ADMIN);

    @Autowired private MembershipAdministration administration;
    @Autowired private JdbcClient jdbc;
    @Autowired private TransactionTemplate tx;

    private OrganizationFixtures db;
    private Org org;

    @BeforeEach
    void organization() {
        db = new OrganizationFixtures(jdbc, tx);
        org = db.client("Last CM");
    }

    /** The scope WW-86 binds: the target's organization (plan.md, role change). */
    private MembershipAdministration.Member removeClientManager(String subject, Set<Role> keep) {
        return TenantContext.call(
                TenantContext.Scope.of(org.id()),
                () -> administration.apply("admin", ADMIN, org.id(), subject, null, keep));
    }

    @Test
    void theOnlyActiveClientManagerKeepsTheRole() {
        String only =
                db.member(org.id(), org.defaultDepartment(), Role.CLIENT_MANAGER, Role.EMPLOYEE);
        assertThatThrownBy(() -> removeClientManager(only, Set.of()))
                .isInstanceOfSatisfying(
                        MembershipRefusal.class,
                        e -> assertThat(e.code()).isEqualTo(Code.LAST_CLIENT_MANAGER));
        assertThat(db.rows(only)).hasSize(2);
    }

    @Test
    void lastClientManagerTakesPrecedenceOverLastRole() {
        String only = db.member(org.id(), org.defaultDepartment(), Role.CLIENT_MANAGER);
        assertThatThrownBy(() -> removeClientManager(only, Set.of()))
                .isInstanceOfSatisfying(
                        MembershipRefusal.class,
                        e -> assertThat(e.code()).isEqualTo(Code.LAST_CLIENT_MANAGER));
    }

    @Test
    void aDeactivatedClientManagerDoesNotCountAsAnother() {
        String active =
                db.member(org.id(), org.defaultDepartment(), Role.CLIENT_MANAGER, Role.EMPLOYEE);
        String inactive = db.member(org.id(), org.defaultDepartment(), Role.CLIENT_MANAGER);
        db.deactivate(inactive);
        assertThatThrownBy(() -> removeClientManager(active, Set.of()))
                .isInstanceOfSatisfying(
                        MembershipRefusal.class,
                        e -> assertThat(e.code()).isEqualTo(Code.LAST_CLIENT_MANAGER));
    }

    @Test
    void withAnotherActiveClientManagerTheRoleIsRemovedAndOtherRolesStay() {
        String leaving =
                db.member(org.id(), org.defaultDepartment(), Role.CLIENT_MANAGER, Role.EMPLOYEE);
        db.member(org.id(), org.defaultDepartment(), Role.CLIENT_MANAGER);
        var member = removeClientManager(leaving, Set.of());
        assertThat(member.roles()).containsExactly(Role.EMPLOYEE);
        assertThat(db.rows(leaving)).containsExactly("EMPLOYEE:" + org.defaultDepartment());
    }

    @Test
    void twoConcurrentRemovalsOfTheLastTwoLeaveOneClientManager() throws Exception {
        // C-22-05: the organization row FOR UPDATE serializes the two counts; exactly one wins.
        String one =
                db.member(org.id(), org.defaultDepartment(), Role.CLIENT_MANAGER, Role.EMPLOYEE);
        String two =
                db.member(org.id(), org.defaultDepartment(), Role.CLIENT_MANAGER, Role.EMPLOYEE);
        for (int round = 0; round < 5; round++) {
            CountDownLatch start = new CountDownLatch(1);
            List<Code> codes = new ArrayList<>();
            try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
                List<Future<Code>> results = new ArrayList<>();
                for (String subject : List.of(one, two)) {
                    results.add(
                            pool.submit(() -> {
                                start.await();
                                try {
                                    removeClientManager(subject, Set.of());
                                    return null;
                                } catch (MembershipRefusal e) {
                                    return e.code();
                                }
                            }));
                }
                start.countDown();
                for (Future<Code> f : results) {
                    codes.add(f.get());
                }
            }
            assertThat(codes).containsExactlyInAnyOrder(null, Code.LAST_CLIENT_MANAGER);
            assertThat(activeClientManagers()).isEqualTo(1);
            // Restore both for the next round.
            String removed = codes.get(0) == null ? one : two;
            db.system(() ->
                    jdbc.sql(
                                    "INSERT INTO membership (subject, role, organization_id, department_id) VALUES (?, 'CLIENT_MANAGER', ?, ?)")
                            .params(removed, org.id(), org.defaultDepartment())
                            .update());
        }
    }

    private long activeClientManagers() {
        return db.system(() ->
                jdbc.sql(
                                "SELECT count(*) FROM membership WHERE organization_id = ? AND role = 'CLIENT_MANAGER'")
                        .param(org.id())
                        .query(Long.class)
                        .single());
    }
}
