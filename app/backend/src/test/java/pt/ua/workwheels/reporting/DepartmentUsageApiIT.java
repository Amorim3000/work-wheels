package pt.ua.workwheels.reporting;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.head;

import com.jayway.jsonpath.JsonPath;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;
import pt.ua.workwheels.organization.api.Membership;
import pt.ua.workwheels.organization.api.Role;
import pt.ua.workwheels.organization.api.TenantContext;
import pt.ua.workwheels.organization.api.UseRulesApi;
import pt.ua.workwheels.organization.api.UseRulesProvisioning;
import pt.ua.workwheels.reporting.domain.CompletedTrip;
import pt.ua.workwheels.reporting.domain.CompletedTripSource;
import pt.ua.workwheels.reporting.domain.QuotaUsageSource;
import pt.ua.workwheels.support.FleetTestConfiguration;
import pt.ua.workwheels.support.HubFixtures;
import pt.ua.workwheels.support.PostgresTestConfiguration;
import pt.ua.workwheels.support.SystemJdbc;
import pt.ua.workwheels.support.TestJwtConfiguration;
import pt.ua.workwheels.support.TestTokens;

/**
 * WW-24 through the real filter chain, departments and quotas in PostgreSQL. The booking sources
 * are test doubles: booking does not exist, so nothing here shows that the counts agree with its
 * enforcement.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({
    PostgresTestConfiguration.class,
    TestJwtConfiguration.class,
    FleetTestConfiguration.class,
    DepartmentUsageApiIT.FakeBooking.class
})
class DepartmentUsageApiIT {
    /** What booking would answer, per organization; hooks let a test act during the read. */
    static class FakeSources implements QuotaUsageSource, CompletedTripSource {
        final Map<UUID, Map<UUID, Integer>> usage = new ConcurrentHashMap<>();
        final Map<UUID, List<CompletedTrip>> trips = new ConcurrentHashMap<>();
        final List<UUID> askedFor = new ArrayList<>();
        volatile Runnable duringUsage = () -> {};

        @Override
        public Map<UUID, Integer> usageAt(UUID organizationId, java.time.Instant asOf) {
            askedFor.add(organizationId);
            duringUsage.run();
            return usage.getOrDefault(organizationId, Map.of());
        }

        @Override
        public List<CompletedTrip> completedBetween(
                UUID organizationId, java.time.Instant from, java.time.Instant to) {
            return trips.getOrDefault(organizationId, List.of());
        }
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class FakeBooking {
        @Bean
        @Primary
        FakeSources fakeSources() {
            return new FakeSources();
        }
    }

    @Autowired private MockMvc mvc;
    @Autowired private JdbcClient jdbc;
    @Autowired private TransactionTemplate tx;
    @Autowired private UseRulesProvisioning provisioning;
    @Autowired private UseRulesApi rules;
    @Autowired private FakeSources booking;
    @Autowired private org.springframework.core.env.Environment environment;

    private final List<String> subjects = new ArrayList<>();
    private HubFixtures fx;
    private UUID organization;
    private UUID radiology;
    private UUID other;
    private UUID otherDepartment;
    private String token;

    @BeforeEach
    void fixtures() {
        fx = new HubFixtures(jdbc, tx);
        organization = organization("Usage A");
        radiology = department(organization, "Radiology", 3);
        department(organization, "Garden", 2);
        other = organization("Usage B");
        otherDepartment = department(other, "Secret", 4);
        token = member(Role.CLIENT_MANAGER, organization, "work-wheels-client-manager");
        booking.duringUsage = () -> {};
        booking.askedFor.clear();
    }

    @AfterEach
    void forget() {
        subjects.forEach(FleetTestConfiguration.SCENARIO_MEMBERSHIPS::remove);
    }

    private UUID organization(String label) {
        UUID id = fx.clientOrganization(label);
        fx.system(() -> {
            provisioning.ensureDefaultRules(id);
            return 0;
        });
        for (int i = 0; i < 3; i++) {
            fx.vehicle(id, "AVAILABLE", true, null);
        }
        return id;
    }

    private UUID department(UUID owner, String name, int quota) {
        UUID id = UUID.randomUUID();
        fx.system(() ->
                jdbc.sql(
                                "INSERT INTO department (id, organization_id, name, is_default, quota) VALUES (?, ?, ?, false, ?)")
                        .params(id, owner, name, quota)
                        .update());
        return id;
    }

    private String member(Role role, UUID owner, String... groups) {
        String subject = "usage-" + UUID.randomUUID().toString().substring(0, 8);
        subjects.add(subject);
        if (owner != null) {
            FleetTestConfiguration.SCENARIO_MEMBERSHIPS.put(
                    subject,
                    List.of(
                            new Membership(
                                    subject,
                                    role,
                                    owner,
                                    UUID.randomUUID(),
                                    "Usage",
                                    "Synthetic")));
        }
        return TestTokens.token(subject, groups);
    }

    private MockHttpServletResponse read(String bearer, String query) throws Exception {
        var request = get("/api/v1/department-usage" + query);
        if (bearer != null) {
            request.header("Authorization", "Bearer " + bearer);
        }
        return mvc.perform(request).andReturn().getResponse();
    }

    private static <T> T json(MockHttpServletResponse response, String path) throws Exception {
        return JsonPath.read(response.getContentAsString(), path);
    }

    @Test
    void theManagerSeesEveryDepartmentOfTheirOrganizationWhateverTheyAsk() throws Exception {
        booking.usage.put(organization, Map.of(radiology, 4));
        booking.usage.put(other, Map.of(otherDepartment, 1));
        booking.trips.put(
                organization,
                List.of(
                        new CompletedTrip(
                                radiology,
                                java.time.Instant.parse("2025-11-05T09:00:00Z"),
                                java.time.Instant.parse("2025-11-05T11:30:00Z"))));

        MockHttpServletResponse response =
                read(
                        token,
                        "?from=2025-11-01&to=2025-12-01&organizationId="
                                + other
                                + "&clientId="
                                + other);

        assertThat(response.getStatus()).as(response.getContentAsString()).isEqualTo(200);
        assertThat(booking.askedFor).containsExactly(organization);
        assertThat(response.getContentAsString())
                .doesNotContain("Secret")
                .doesNotContain(otherDepartment.toString());
        assertThat((List<String>) json(response, "$.current.departments[*].name"))
                .containsExactly("Garden", "Radiology");
        // Configured 3, F 3: four bookings are over quota and the percentage is not capped.
        assertThat((List<Integer>) json(response, "$.current.departments[*].usage"))
                .containsExactly(0, 4);
        assertThat((List<String>) json(response, "$.current.departments[*].state"))
                .containsExactly("BELOW", "OVER");
        assertThat((List<Double>) json(response, "$.current.departments[*].percentage"))
                .containsExactly(0.0, 133.3);
        assertThat((List<Integer>) json(response, "$.historical.departments[*].vehicleSeconds"))
                .containsExactly(0, 9000);
        assertThat((String) json(response, "$.historical.period.fromInstant"))
                .isEqualTo("2025-11-01T00:00:00Z");
    }

    @ParameterizedTest
    @CsvSource({
        "work-wheels-employee, EMPLOYEE",
        "work-wheels-technician, TECHNICIAN",
        "work-wheels-fleet-manager, FLEET_MANAGER",
        "work-wheels-admin, ADMIN",
    })
    void everyOtherRoleIsRefusedEvenWithAMembershipInTheOrganization(String group, Role role)
            throws Exception {
        String bearer = member(role, organization, group);

        assertThat(read(bearer, "").getStatus()).isEqualTo(403);
        assertThat(
                        mvc.perform(
                                        head("/api/v1/department-usage")
                                                .header("Authorization", "Bearer " + bearer))
                                .andReturn()
                                .getResponse()
                                .getStatus())
                .isEqualTo(403);
        assertThat(booking.askedFor).isEmpty();
    }

    @Test
    void noTokenNoMembershipOrAMembershipWithoutTheRoleGivesNothing() throws Exception {
        assertThat(read(null, "").getStatus()).isEqualTo(401);
        assertThat(
                        read(member(Role.CLIENT_MANAGER, null, "work-wheels-client-manager"), "")
                                .getStatus())
                .isEqualTo(403);
        // The token claims client manager; the local membership is only EMPLOYEE.
        assertThat(
                        read(member(Role.EMPLOYEE, organization, "work-wheels-client-manager"), "")
                                .getStatus())
                .isEqualTo(403);
        assertThat(booking.askedFor).isEmpty();
    }

    @ParameterizedTest
    @CsvSource({"work-wheels-fleet-manager", "work-wheels-technician"})
    void anOperatorRoleNextToClientManagerDoesNotWidenTheView(String operator) throws Exception {
        String bearer =
                member(Role.CLIENT_MANAGER, organization, "work-wheels-client-manager", operator);

        MockHttpServletResponse response = read(bearer, "?organizationId=" + other);

        assertThat(response.getStatus()).as(response.getContentAsString()).isEqualTo(200);
        assertThat(booking.askedFor).containsExactly(organization);
        assertThat((List<String>) json(response, "$.current.departments[*].name"))
                .containsExactly("Garden", "Radiology");
    }

    @Test
    void anInvalidPeriodNamesTheField() throws Exception {
        MockHttpServletResponse response = read(token, "?from=2025-11-01");

        assertThat(response.getStatus()).isEqualTo(422);
        assertThat((String) json(response, "$.code")).isEqualTo("VALIDATION_FAILED");
        assertThat((String) json(response, "$.fields[0].field")).isEqualTo("to");
    }

    @Test
    void aStatementThatFailsInOneSectionLeavesTheOtherIntact() throws Exception {
        booking.duringUsage = () -> jdbc.sql("SELECT * FROM no_such_table").query().listOfRows();

        MockHttpServletResponse response = read(token, "");

        assertThat(response.getStatus()).as(response.getContentAsString()).isEqualTo(200);
        assertThat((Boolean) json(response, "$.current.available")).isFalse();
        assertThat((Map<String, Object>) json(response, "$.current")).containsOnlyKeys("available");
        assertThat((Boolean) json(response, "$.historical.available")).isTrue();
    }

    /** One snapshot per section: a quota lowered while the section is read is not half applied. */
    @Test
    void aQuotaChangedDuringTheReadDoesNotMixWithTheSnapshot() throws Exception {
        booking.usage.put(organization, Map.of(radiology, 3));
        booking.duringUsage =
                () -> {
                    jdbc.sql("SELECT count(*) FROM department").query(Long.class).single();
                    CompletableFuture.runAsync(() ->
                                    SystemJdbc.client(environment)
                                            .sql("UPDATE department SET quota = 1 WHERE id = ?")
                                            .param(radiology)
                                            .update())
                            .join();
                };

        MockHttpServletResponse during = read(token, "");
        booking.duringUsage = () -> {};
        MockHttpServletResponse after = read(token, "");

        assertThat((List<Integer>) json(during, "$.current.departments[*].effectiveQuota"))
                .containsExactly(2, 3);
        assertThat((List<Integer>) json(after, "$.current.departments[*].effectiveQuota"))
                .containsExactly(2, 1);
    }

    /** ADR 0003: reading never waits for the lock a booking holds on the department. */
    @Test
    void theViewAnswersWhileABookingTransactionHoldsTheDepartmentLock() throws Exception {
        CountDownLatch locked = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        CompletableFuture<Object> holder =
                CompletableFuture.supplyAsync(() ->
                        TenantContext.system(() ->
                                tx.execute(status -> {
                                    rules.lockQuota(radiology);
                                    locked.countDown();
                                    await(release);
                                    return null;
                                })));
        try {
            await(locked);

            MockHttpServletResponse response =
                    CompletableFuture.supplyAsync(
                                    () -> {
                                        try {
                                            return read(token, "");
                                        } catch (Exception e) {
                                            throw new IllegalStateException(e);
                                        }
                                    })
                            .get(10, TimeUnit.SECONDS);

            assertThat((Boolean) json(response, "$.current.available")).isTrue();
        } finally {
            release.countDown();
            holder.get(10, TimeUnit.SECONDS);
        }
    }

    private static void await(CountDownLatch latch) {
        try {
            assertThat(latch.await(20, TimeUnit.SECONDS)).isTrue();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }
}
