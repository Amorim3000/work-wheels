package pt.ua.workwheels.organization;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.time.Instant;
import java.util.EnumSet;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.support.TransactionTemplate;
import pt.ua.workwheels.organization.api.PersonBookingsPort;
import pt.ua.workwheels.organization.api.Role;
import pt.ua.workwheels.organization.api.TenantContext;
import pt.ua.workwheels.organization.domain.MembershipRefusal;
import pt.ua.workwheels.organization.domain.MembershipRefusal.Code;
import pt.ua.workwheels.support.OrganizationFixtures;
import pt.ua.workwheels.support.OrganizationFixtures.Org;
import pt.ua.workwheels.support.PostgresTestConfiguration;
import pt.ua.workwheels.support.TestJwtConfiguration;

/**
 * Orders that are forced, not raced: the first transaction stays open while the second is shown to
 * wait for it. Also the booking side effects of removing the employee role, against the port
 * contract (booking itself does not exist yet).
 */
@SpringBootTest
@Import({PostgresTestConfiguration.class, TestJwtConfiguration.class})
class MembershipForcedOrderIT {
    @MockitoBean private PersonBookingsPort bookings;
    @Autowired private MembershipAdministration administration;
    @Autowired private Departments departments;
    @Autowired private JdbcClient jdbc;
    @Autowired private TransactionTemplate tx;

    private OrganizationFixtures db;
    private Org org;
    private ExecutorService pool;

    @BeforeEach
    void setUp() {
        db = new OrganizationFixtures(jdbc, tx);
        org = db.client("Forced order");
        pool = Executors.newFixedThreadPool(2);
    }

    @AfterEach
    void tearDown() {
        pool.shutdownNow();
    }

    private <T> T scoped(Supplier<T> work) {
        return TenantContext.call(TenantContext.Scope.of(org.id()), work);
    }

    private void removeClientManager(String subject) {
        scoped(() ->
                administration.apply(
                        "admin", EnumSet.of(Role.ADMIN), org.id(), subject, null, Set.of()));
    }

    /**
     * Runs {@code first} and holds its transaction open, starts {@code second}, proves it is
     * blocked by the first one, then commits the first and returns the second's result.
     */
    private <T> Future<T> secondWaitsFor(Runnable first, Supplier<T> second) throws Exception {
        CountDownLatch done = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        int[] pid = new int[1];
        Future<?> holder =
                pool.submit(() ->
                        scoped(() ->
                                tx.execute(status -> {
                                    pid[0] =
                                            jdbc.sql("SELECT pg_backend_pid()")
                                                    .query(Integer.class)
                                                    .single();
                                    first.run();
                                    done.countDown();
                                    try {
                                        release.await(30, TimeUnit.SECONDS);
                                    } catch (InterruptedException e) {
                                        throw new IllegalStateException(e);
                                    }
                                    return null;
                                })));
        assertThat(done.await(10, TimeUnit.SECONDS)).as("first operation").isTrue();
        Future<T> waiting = pool.submit(second::get);
        try {
            Instant deadline = Instant.now().plus(Duration.ofSeconds(5));
            while (jdbc.sql(
                                    "SELECT count(*) FROM pg_stat_activity WHERE ? = ANY(pg_blocking_pids(pid))")
                            .param(pid[0])
                            .query(Long.class)
                            .single()
                    == 0) {
                assertThat(waiting.isDone()).as("the second operation did not wait").isFalse();
                assertThat(Instant.now()).as("nobody waited for the first").isBefore(deadline);
                Thread.sleep(20);
            }
        } finally {
            release.countDown();
        }
        holder.get(10, TimeUnit.SECONDS);
        return waiting;
    }

    @Test
    void theSecondRemovalOfTheLastTwoClientManagersWaitsAndIsRefused() throws Exception {
        String one =
                db.member(org.id(), org.defaultDepartment(), Role.CLIENT_MANAGER, Role.EMPLOYEE);
        String two =
                db.member(org.id(), org.defaultDepartment(), Role.CLIENT_MANAGER, Role.EMPLOYEE);

        Future<Code> second =
                secondWaitsFor(
                        () -> removeClientManager(one),
                        () -> {
                            try {
                                removeClientManager(two);
                                return null;
                            } catch (MembershipRefusal e) {
                                return e.code();
                            }
                        });

        assertThat(second.get(10, TimeUnit.SECONDS)).isEqualTo(Code.LAST_CLIENT_MANAGER);
        assertThat(db.rows(two)).hasSize(2);
    }

    @Test
    void aNewDepartmentWaitsForAnAllocationAndStartsWithTheNewFleetSize() throws Exception {
        Future<UUID> created =
                secondWaitsFor(
                        () -> {
                            // What an allocation does: the organization row FOR UPDATE, then F
                            // grows.
                            jdbc.sql("SELECT id FROM organization WHERE id = ? FOR UPDATE")
                                    .param(org.id())
                                    .query(UUID.class)
                                    .single();
                            jdbc.sql(
                                            "INSERT INTO vehicle (id, identifier, type, state, organization_id, version, active)"
                                                    + " VALUES (?, ?, 'ELECTRIC_BIKE', 'AVAILABLE', ?, 0, false)")
                                    .params(UUID.randomUUID(), "f-" + UUID.randomUUID(), org.id())
                                    .update();
                        },
                        () -> scoped(() -> departments.create(org.id(), "Late")).id());

        UUID department = created.get(10, TimeUnit.SECONDS);
        Integer quota =
                scoped(() ->
                        tx.execute(status ->
                                jdbc.sql("SELECT quota FROM department WHERE id = ?")
                                        .param(department)
                                        .query(Integer.class)
                                        .single()));
        assertThat(quota).isEqualTo(1);
    }

    @Test
    void removingTheEmployeeRoleCancelsTheBookingsNotYetStarted() {
        String person =
                db.member(org.id(), org.defaultDepartment(), Role.CLIENT_MANAGER, Role.EMPLOYEE);

        removeEmployee(person);

        verify(bookings).cancelBookingsWithoutTrip(person);
        assertThat(db.rows(person)).containsExactly("CLIENT_MANAGER:" + org.defaultDepartment());
    }

    @Test
    void removingTheEmployeeRoleIsRefusedDuringATripAndChangesNothing() {
        String person =
                db.member(org.id(), org.defaultDepartment(), Role.CLIENT_MANAGER, Role.EMPLOYEE);
        when(bookings.hasActiveTrip(person)).thenReturn(true);

        assertThatThrownBy(() -> removeEmployee(person))
                .isInstanceOfSatisfying(
                        MembershipRefusal.class,
                        e -> assertThat(e.code()).isEqualTo(Code.ACTIVE_TRIP));

        verify(bookings, never()).cancelBookingsWithoutTrip(person);
        assertThat(db.rows(person)).hasSize(2);
    }

    @Test
    void membershipWritesHappenBeforeEmployeeRemovedSoDepartmentLockIsNeverTakenAfterBooking()
            throws Exception {
        String person =
                db.member(org.id(), org.defaultDepartment(), Role.CLIENT_MANAGER, Role.EMPLOYEE);
        UUID secondDept = scoped(() -> departments.create(org.id(), "Second")).id();
        // When employeeRemoved runs, the membership row must ALREADY carry the new department
        // (proving INSERT/UPDATE membership and its implicit FK FOR KEY SHARE on department
        // completed BEFORE booking/vehicle locks in PersonBookingsPort).
        doAnswer(
                        inv -> {
                            String storedDept =
                                    jdbc.sql(
                                                    "SELECT department_id::text FROM membership WHERE subject = ? AND role = 'CLIENT_MANAGER'")
                                            .param(person)
                                            .query(String.class)
                                            .single();
                            assertThat(storedDept).isEqualTo(secondDept.toString());
                            return 0;
                        })
                .when(bookings)
                .cancelBookingsWithoutTrip(person);

        scoped(() ->
                administration.apply(
                        "another-manager",
                        EnumSet.of(Role.CLIENT_MANAGER),
                        org.id(),
                        person,
                        secondDept,
                        Set.of()));

        verify(bookings).cancelBookingsWithoutTrip(person);
    }

    private void removeEmployee(String person) {
        scoped(() ->
                administration.apply(
                        "another-manager",
                        EnumSet.of(Role.CLIENT_MANAGER),
                        org.id(),
                        person,
                        null,
                        Set.of()));
    }
}
