package pt.ua.workwheels.organization;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.support.TransactionTemplate;
import pt.ua.workwheels.organization.AuthentikClient.DisableResult;
import pt.ua.workwheels.organization.api.MembershipService;
import pt.ua.workwheels.organization.api.PersonBookingsPort;
import pt.ua.workwheels.organization.api.Role;
import pt.ua.workwheels.organization.api.TenantContext;
import pt.ua.workwheels.organization.api.TenantContext.Scope;
import pt.ua.workwheels.organization.api.UseRulesApi;
import pt.ua.workwheels.organization.domain.MembershipRefusal;
import pt.ua.workwheels.organization.domain.MembershipRefusal.Code;
import pt.ua.workwheels.support.OrganizationFixtures;
import pt.ua.workwheels.support.OrganizationFixtures.Org;
import pt.ua.workwheels.support.PostgresTestConfiguration;
import pt.ua.workwheels.support.TestJwtConfiguration;

/**
 * WW-86 concurrency (test-design/concurrency-and-isolation.md) with independent transactions on
 * real PostgreSQL.
 *
 * <p><b>Booking and trip are fakes.</b> No booking module exists (WW-30, WW-31, WW-87). {@link
 * FakeBookings} implements {@link PersonBookingsPort} on two test-only tables and follows the
 * developer contract proposed to WW-30/WW-87: trip start and booking creation take the account row
 * {@code FOR SHARE} and refuse an inactive account. These tests prove WW-86's side of that contract
 * (lock order, refusal, cancellation once); they do not prove the real booking module, whose
 * integration scenarios stay pending in the test design (T045).
 */
@SpringBootTest
@Import({
    PostgresTestConfiguration.class,
    TestJwtConfiguration.class,
    AccountConcurrencyIT.Fakes.class
})
class AccountConcurrencyIT {
    private static final int ROUNDS = 10;
    private static final UUID OPERATOR = UUID.fromString("bf1e5b18-4b4e-42df-874e-899838608531");
    private static final UUID OPERATIONS = UUID.fromString("b9d0a4dd-3527-4fdd-88e9-9291c503a0f1");

    @TestConfiguration(proxyBeanMethods = false)
    static class Fakes {
        @Bean
        FakeBookings fakeBookings(JdbcClient jdbc) {
            return new FakeBookings(jdbc);
        }
    }

    /** Test-only fake of the booking contract. Not a production adapter. */
    static final class FakeBookings implements PersonBookingsPort {
        private final JdbcClient jdbc;

        FakeBookings(JdbcClient jdbc) {
            this.jdbc = jdbc;
        }

        @Override
        public boolean hasActiveTrip(String subject) {
            return jdbc.sql("SELECT count(*) FROM ww86_fake_trip WHERE subject = ? AND active")
                            .param(subject)
                            .query(Long.class)
                            .single()
                    > 0;
        }

        @Override
        public int cancelBookingsWithoutTrip(String subject) {
            return jdbc.sql(
                            "UPDATE ww86_fake_booking SET state = 'CANCELLED' WHERE subject = ? AND state = 'ACCEPTED'")
                    .param(subject)
                    .update();
        }
    }

    @Autowired private AccountAdministration accounts;
    @Autowired private MembershipAdministration administration;
    @Autowired private MembershipService memberships;
    @Autowired private UseRulesApi rules;
    @Autowired private AccountIdentitySync sync;
    @Autowired private JdbcClient jdbc;
    @Autowired private TransactionTemplate tx;
    @MockitoBean private AuthentikClient authentik;
    @MockitoBean private InvitationMailer mailer;

    private static JdbcClient owner;
    private OrganizationFixtures db;
    private Org org;
    private String admin;

    @BeforeAll
    static void fakeTables(@Autowired Environment environment) {
        owner =
                JdbcClient.create(
                        new DriverManagerDataSource(
                                environment.getRequiredProperty("spring.datasource.url"),
                                environment.getRequiredProperty("spring.flyway.user"),
                                environment.getRequiredProperty("spring.flyway.password")));
        owner.sql(
                        "CREATE TABLE IF NOT EXISTS ww86_fake_booking (id uuid PRIMARY KEY, subject varchar(64) NOT NULL, state varchar(16) NOT NULL)")
                .update();
        owner.sql(
                        "CREATE TABLE IF NOT EXISTS ww86_fake_trip (id uuid PRIMARY KEY, subject varchar(64) NOT NULL, active boolean NOT NULL)")
                .update();
        owner.sql(
                        "GRANT SELECT, INSERT, UPDATE, DELETE ON ww86_fake_booking, ww86_fake_trip TO ww_app")
                .update();
    }

    @BeforeEach
    void organization() {
        db = new OrganizationFixtures(jdbc, tx);
        org = db.client("Concurrency");
        admin = "adm-" + UUID.randomUUID();
        given(authentik.disableUser(anyString())).willReturn(DisableResult.DISABLED);
    }

    private String employee() {
        return db.member(org.id(), org.defaultDepartment(), Role.EMPLOYEE);
    }

    private String clientManager() {
        return db.member(org.id(), org.defaultDepartment(), Role.CLIENT_MANAGER);
    }

    private void booking(String subject) {
        owner.sql("INSERT INTO ww86_fake_booking VALUES (?, ?, 'ACCEPTED')")
                .params(UUID.randomUUID(), subject)
                .update();
    }

    private long bookings(String subject, String state) {
        return owner.sql("SELECT count(*) FROM ww86_fake_booking WHERE subject = ? AND state = ?")
                .params(subject, state)
                .query(Long.class)
                .single();
    }

    private boolean deactivated(String subject) {
        return "DEACTIVATED"
                .equals(
                        jdbc.sql("SELECT status FROM account WHERE subject = ?")
                                .param(subject)
                                .query(String.class)
                                .single());
    }

    /** WW-87 side of the contract, as a fake: account FOR SHARE, refuse an inactive account. */
    private boolean startTrip(String subject) {
        return Boolean.TRUE.equals(
                tx.execute(status -> {
                    String state =
                            jdbc.sql("SELECT status FROM account WHERE subject = ? FOR SHARE")
                                    .param(subject)
                                    .query(String.class)
                                    .single();
                    if (!"ACTIVE".equals(state)) {
                        return false;
                    }
                    pause();
                    jdbc.sql("INSERT INTO ww86_fake_trip VALUES (?, ?, true)")
                            .params(UUID.randomUUID(), subject)
                            .update();
                    return true;
                }));
    }

    /** WW-30 side of the contract, as a fake. */
    private boolean createBooking(String subject) {
        return Boolean.TRUE.equals(
                tx.execute(status -> {
                    String state =
                            jdbc.sql("SELECT status FROM account WHERE subject = ? FOR SHARE")
                                    .param(subject)
                                    .query(String.class)
                                    .single();
                    if (!"ACTIVE".equals(state)) {
                        return false;
                    }
                    pause();
                    jdbc.sql("INSERT INTO ww86_fake_booking VALUES (?, ?, 'ACCEPTED')")
                            .params(UUID.randomUUID(), subject)
                            .update();
                    return true;
                }));
    }

    private static void pause() {
        try {
            Thread.sleep(20);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /** Runs both together from a common start; returns each outcome or the exception it threw. */
    private static List<Object> race(Callable<?> one, Callable<?> two) throws Exception {
        try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
            CountDownLatch start = new CountDownLatch(1);
            List<Future<Object>> futures = new ArrayList<>();
            for (Callable<?> task : List.of(one, two)) {
                futures.add(
                        pool.submit(() -> {
                            start.await();
                            try {
                                return task.call();
                            } catch (RuntimeException e) {
                                return e;
                            }
                        }));
            }
            start.countDown();
            List<Object> results = new ArrayList<>();
            for (Future<Object> f : futures) {
                results.add(f.get(60, java.util.concurrent.TimeUnit.SECONDS));
            }
            return results;
        }
    }

    private static Code codeOf(Object outcome) {
        return outcome instanceof MembershipRefusal refusal ? refusal.code() : null;
    }

    // ---- with the booking contract (fake) ----

    @Test
    void deactivationCancelsBookingsWithoutTripOnceAndARepeatCancelsNothing() {
        String person = employee();
        booking(person);
        booking(person);

        var first = accounts.deactivate(admin, person);
        var again = accounts.deactivate(admin, person);

        assertThat(first.cancelledBookings()).isEqualTo(2);
        assertThat(again.cancelledBookings()).isZero();
        assertThat(bookings(person, "CANCELLED")).isEqualTo(2);
    }

    @Test
    void anActiveTripRefusesTheDeactivationAndNothingChanges() {
        String person = employee();
        booking(person);
        assertThat(startTrip(person)).isTrue();

        assertThatThrownBy(() -> accounts.deactivate(admin, person))
                .isInstanceOfSatisfying(
                        MembershipRefusal.class,
                        e -> assertThat(e.code()).isEqualTo(Code.ACTIVE_TRIP));
        assertThat(deactivated(person)).isFalse();
        assertThat(bookings(person, "ACCEPTED")).isEqualTo(1);
        verify(authentik, times(0)).disableUser(person);
    }

    @Test
    void tripStartAndDeactivationNeverBothWin() throws Exception {
        for (int i = 0; i < ROUNDS; i++) {
            String person = employee();
            List<Object> outcome =
                    race(() -> startTrip(person), () -> accounts.deactivate(admin, person));
            boolean started = Boolean.TRUE.equals(outcome.get(0));
            assertThat(started && deactivated(person)).as("round %d: %s", i, outcome).isFalse();
            assertThat(started || deactivated(person)).as("round %d: %s", i, outcome).isTrue();
            if (started) {
                assertThat(codeOf(outcome.get(1))).isEqualTo(Code.ACTIVE_TRIP);
            }
        }
    }

    @Test
    void bookingCreationAndDeactivationLeaveNoAcceptedBookingOnADeactivatedAccount()
            throws Exception {
        for (int i = 0; i < ROUNDS; i++) {
            String person = employee();
            List<Object> outcome =
                    race(() -> createBooking(person), () -> accounts.deactivate(admin, person));
            assertThat(deactivated(person)).as("round %d: %s", i, outcome).isTrue();
            assertThat(bookings(person, "ACCEPTED")).as("round %d: %s", i, outcome).isZero();
        }
    }

    // ---- last Client Manager (D-WW22-02, Pending PO approval) ----

    @Test
    void twoConcurrentDeactivationsOfTheLastTwoClientManagersLeaveOne() throws Exception {
        for (int i = 0; i < ROUNDS; i++) {
            Org own = db.client("Two CMs " + i);
            String one = db.member(own.id(), own.defaultDepartment(), Role.CLIENT_MANAGER);
            String two = db.member(own.id(), own.defaultDepartment(), Role.CLIENT_MANAGER);

            List<Object> outcome =
                    race(
                            () -> accounts.deactivate(admin, one),
                            () -> accounts.deactivate(admin, two));

            assertThat(deactivated(one) ^ deactivated(two)).as("round %d: %s", i, outcome).isTrue();
            assertThat(outcome.stream().filter(o -> codeOf(o) == Code.LAST_CLIENT_MANAGER))
                    .hasSize(1);
        }
    }

    @Test
    void deactivatingOneClientManagerWhileAnotherLosesTheRoleLeavesOne() throws Exception {
        Set<Role> adminRoles = EnumSet.of(Role.ADMIN);
        for (int i = 0; i < ROUNDS; i++) {
            Org own = db.client("CM vs role " + i);
            String one = db.member(own.id(), own.defaultDepartment(), Role.CLIENT_MANAGER);
            String two =
                    db.member(
                            own.id(), own.defaultDepartment(), Role.CLIENT_MANAGER, Role.EMPLOYEE);

            List<Object> outcome =
                    race(
                            () -> accounts.deactivate(admin, one),
                            () ->
                                    TenantContext.call(
                                            Scope.of(own.id()),
                                            () ->
                                                    administration.apply(
                                                            admin,
                                                            adminRoles,
                                                            own.id(),
                                                            two,
                                                            null,
                                                            Set.of())));

            long activeManagers =
                    db.system(() ->
                            jdbc.sql(
                                            """
                                            SELECT count(*) FROM membership m JOIN account a ON a.subject = m.subject
                                            WHERE m.organization_id = ? AND m.role = 'CLIENT_MANAGER' AND a.status = 'ACTIVE'\
                                            """)
                                    .param(own.id())
                                    .query(Long.class)
                                    .single());
            assertThat(activeManagers).as("round %d: %s", i, outcome).isEqualTo(1);
        }
    }

    // ---- role change, provisioning, quota ----

    @Test
    void aRoleChangeAndADeactivationOfTheSamePersonAreSerialized() throws Exception {
        // Serialization only (no deadlock, no error, one consistent end state). The refusal of a
        // change to a deactivated account is pinned deterministically by
        // AccountAdminApiIT.refusalsOfTheSharedServicePassThroughWithTheirCodes (409
        // ACCOUNT_DEACTIVATED); this race cannot tell the two orders apart on its own.
        Set<Role> adminRoles = EnumSet.of(Role.ADMIN);
        // Another active client manager, so that a person who became one first can still leave.
        clientManager();
        for (int i = 0; i < ROUNDS; i++) {
            String person = employee();
            List<Object> outcome =
                    race(
                            () -> accounts.deactivate(admin, person),
                            () ->
                                    TenantContext.call(
                                            Scope.of(org.id()),
                                            () ->
                                                    administration.apply(
                                                            admin,
                                                            adminRoles,
                                                            org.id(),
                                                            person,
                                                            null,
                                                            Set.of(Role.CLIENT_MANAGER))));
            assertThat(deactivated(person)).as("round %d: %s", i, outcome).isTrue();
            Object change = outcome.get(1);
            assertThat(
                            change instanceof MembershipAdministration.Member
                                    || codeOf(change) == Code.ACCOUNT_DEACTIVATED)
                    .as("round %d: %s", i, outcome)
                    .isTrue();
            assertThat(memberships.findBySubject(person)).isEmpty();
        }
    }

    @Test
    void adminProvisioningNeverGivesAdminToAClientAccountBeingDeactivated() throws Exception {
        // A client account: ADMIN is refused whatever the order (WW-22 invariant). The account
        // status check under the lock is exercised by the operator variant below.
        for (int i = 0; i < ROUNDS; i++) {
            String person = employee();
            List<Object> outcome =
                    race(
                            () -> accounts.deactivate(admin, person),
                            () -> memberships.provisionAdmin(person));
            assertThat(deactivated(person)).as("round %d: %s", i, outcome).isTrue();
            assertThat(db.rows(person)).as("round %d", i).doesNotContain("ADMIN:-");
            assertThat(memberships.findBySubject(person)).isEmpty();
        }
    }

    @Test
    void adminProvisioningAndDeactivationOfAnOperatorAccountNeverBothWin() throws Exception {
        // An operator account may receive ADMIN from the group (rule in force); a deactivation
        // refuses an ADMIN target. Whatever the order, never a deactivated account with ADMIN.
        for (int i = 0; i < ROUNDS; i++) {
            String person = db.member(OPERATOR, OPERATIONS, Role.TECHNICIAN);
            List<Object> outcome =
                    race(
                            () -> accounts.deactivate(admin, person),
                            () -> memberships.provisionAdmin(person));
            boolean adminAdded = db.rows(person).contains("ADMIN:-");
            assertThat(deactivated(person) ^ adminAdded).as("round %d: %s", i, outcome).isTrue();
            if (adminAdded) {
                assertThat(codeOf(outcome.get(0))).isEqualTo(Code.TARGET_NOT_ALLOWED);
            }
        }
    }

    @Test
    void anAccountThatJoinsAnOrganizationDuringItsDeactivationKeepsTheLastClientManagerGuard()
            throws Exception {
        // Review finding: the lookup saw no organization, the transaction ran with no scope, and
        // the guard could not see the client-manager row the binding had just committed.
        for (int i = 0; i < ROUNDS; i++) {
            Org own = db.client("Joining " + i);
            String person = "join-" + UUID.randomUUID();
            String email = person + "@example.test";
            UUID invitation = UUID.randomUUID();
            db.system(() -> {
                jdbc.sql("INSERT INTO account (subject) VALUES (?)").param(person).update();
                jdbc.sql(
                                """
                                INSERT INTO invitation (id, authentik_invitation, email, role, organization_id, department_id, invited_by, status, expires_at)
                                VALUES (?, ?, ?, 'CLIENT_MANAGER', ?, ?, 'test', 'PENDING', now() + interval '1 hour')\
                                """)
                        .params(invitation, invitation, email, own.id(), own.defaultDepartment())
                        .update();
                return null;
            });

            List<Object> outcome =
                    race(
                            () -> accounts.deactivate(admin, person),
                            () ->
                                    memberships.bindInvitation(
                                            person,
                                            invitation.toString(),
                                            "CLIENT_MANAGER",
                                            email));

            boolean bound = db.rows(person).stream().anyMatch(r -> r.startsWith("CLIENT_MANAGER:"));
            assertThat(bound && deactivated(person))
                    .as("round %d: the only client manager was deactivated: %s", i, outcome)
                    .isFalse();
        }
    }

    @Test
    void deactivationAndTheBookingQuotaLockDoNotDeadlock() throws Exception {
        // WW-23 lockQuota: organization FOR SHARE, then department FOR UPDATE. Deactivation:
        // account, then organization FOR UPDATE (last-CM guard), never a department.
        for (int i = 0; i < ROUNDS; i++) {
            String one = clientManager();
            clientManager();
            List<Object> outcome =
                    race(
                            () -> accounts.deactivate(admin, one),
                            () ->
                                    TenantContext.call(
                                            Scope.of(org.id()),
                                            () ->
                                                    tx.execute(status -> {
                                                        var quota =
                                                                rules.lockQuota(
                                                                        org.defaultDepartment());
                                                        pause();
                                                        return quota;
                                                    })));
            assertThat(outcome).as("round %d", i).noneMatch(RuntimeException.class::isInstance);
            assertThat(deactivated(one)).isTrue();
        }
    }

    // ---- synchronization claim ----

    @Test
    void twoImmediateAttemptsCallAuthentikOnceInsideTheLease() throws Exception {
        String person = employee();
        CountDownLatch inCall = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        given(authentik.disableUser(person))
                .willAnswer(invocation -> {
                    inCall.countDown();
                    release.await();
                    return DisableResult.DISABLED;
                });
        db.system(() ->
                jdbc.sql(
                                "UPDATE account SET status = 'DEACTIVATED', deactivated_at = now(), idp_sync = 'PENDING' WHERE subject = ?")
                        .param(person)
                        .update());
        try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
            Future<AccountIdentitySync.State> first = pool.submit(() -> sync.attemptNow(person));
            inCall.await();
            AccountIdentitySync.State second = sync.attemptNow(person);
            release.countDown();
            assertThat(second).isEqualTo(AccountIdentitySync.State.PENDING);
            assertThat(first.get()).isEqualTo(AccountIdentitySync.State.DONE);
        }
        verify(authentik, times(1)).disableUser(person);
    }
}
