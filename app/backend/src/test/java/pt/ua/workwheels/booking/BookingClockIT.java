package pt.ua.workwheels.booking;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;
import pt.ua.workwheels.billing.api.DepositRequest;
import pt.ua.workwheels.billing.api.Deposits;
import pt.ua.workwheels.booking.application.BookingClock;
import pt.ua.workwheels.organization.api.TenantContext;
import pt.ua.workwheels.support.HubFixtures;
import pt.ua.workwheels.support.OrganizationFixtures;
import pt.ua.workwheels.support.OrganizationFixtures.Org;
import pt.ua.workwheels.support.PostgresTestConfiguration;
import pt.ua.workwheels.support.TestJwtConfiguration;

@SpringBootTest(properties = "workwheels.booking.clock.interval-ms=3600000")
@Import({
    PostgresTestConfiguration.class,
    TestJwtConfiguration.class,
    BookingClockIT.ClockConfig.class
})
class BookingClockIT {
    private static final Instant NOW = Instant.parse("2026-12-17T10:00:00Z");

    @TestConfiguration(proxyBeanMethods = false)
    static class ClockConfig {
        @Bean
        @Primary
        Clock fixedTestClock() {
            return Clock.fixed(NOW, ZoneOffset.UTC);
        }
    }

    @Autowired private BookingClock clock;
    @Autowired private Deposits deposits;
    @Autowired private JdbcClient jdbc;
    @Autowired private TransactionTemplate tx;

    private OrganizationFixtures organizations;
    private HubFixtures fixtures;
    private Org org;
    private UUID hubId;
    private UUID vehicleId;
    private UUID bookingId;
    private UUID tripId;
    private UUID departmentId;
    private String subject;

    @BeforeEach
    void setUp() {
        organizations = new OrganizationFixtures(jdbc, tx);
        fixtures = new HubFixtures(jdbc, tx);
        org = organizations.client("WW-87 no-show clock");
        departmentId = org.defaultDepartment();
        hubId = fixtures.hub(org.id(), "No-show hub", 2);
        vehicleId = fixtures.vehicle(org.id(), "RESERVED", true, null);
        bookingId = UUID.randomUUID();
        tripId = UUID.randomUUID();
        subject = "ww87-noshow-" + UUID.randomUUID();

        Instant start = NOW.minusSeconds(3600);
        Instant deadline = start.plusSeconds(15 * 60L);
        Timestamp statusChangedAt = null;
        organizations.system(() -> {
            jdbc.sql(
                            "INSERT INTO booking (id, organization_id, department_id, subject, hub_id, vehicle_id, vehicle_type,"
                                    + " status, start_at, end_at, quota_end, blocked_until, no_show_deadline, rules_version,"
                                    + " max_duration_min, min_battery_pct, no_show_min, deposit_cents, deposit_currency, status_changed_at)"
                                    + " VALUES (?, ?, ?, ?, ?, ?, 'ELECTRIC_BIKE', 'CONFIRMED', ?, ?, ?, ?, ?, 0,"
                                    + " 120, 20, 15, 2500, 'EUR', ?)")
                    .params(
                            bookingId,
                            org.id(),
                            departmentId,
                            subject,
                            hubId,
                            vehicleId,
                            Timestamp.from(start),
                            Timestamp.from(start.plusSeconds(2 * 3600L)),
                            Timestamp.from(start.plusSeconds(2 * 3600L)),
                            Timestamp.from(start.plusSeconds(2 * 3600L)),
                            Timestamp.from(deadline),
                            statusChangedAt)
                    .update();
            jdbc.sql(
                            "INSERT INTO trip (id, organization_id, booking_id, subject, department_id, vehicle_id,"
                                    + " status, start_requested_at, version) VALUES (?, ?, ?, ?, ?, ?, 'STARTING', ?, 0)")
                    .params(
                            tripId,
                            org.id(),
                            bookingId,
                            subject,
                            departmentId,
                            vehicleId,
                            Timestamp.from(deadline.minusSeconds(60)))
                    .update();
            return null;
        });
        TenantContext.call(
                TenantContext.Scope.of(org.id()),
                () ->
                        tx.execute(status ->
                                deposits.prepareHold(
                                        new DepositRequest(
                                                tripId, org.id(), departmentId, 2500, "EUR"))));
    }

    @Test
    void expiredNoShowFailsStartingAttemptAndReleasesFleetAndDeposit() {
        clock.runOnce();

        String[] outcome =
                organizations.system(() ->
                        new String[] {
                            jdbc.sql("SELECT status FROM booking WHERE id=?")
                                    .param(bookingId)
                                    .query(String.class)
                                    .single(),
                            jdbc.sql("SELECT status || ':' || failure_reason FROM trip WHERE id=?")
                                    .param(tripId)
                                    .query(String.class)
                                    .single(),
                            jdbc.sql("SELECT state FROM vehicle WHERE id=?")
                                    .param(vehicleId)
                                    .query(String.class)
                                    .single(),
                            jdbc.sql(
                                            "SELECT count(*)::text FROM ledger_entry WHERE trip_id=? AND kind='DEPOSIT_RELEASE'")
                                    .param(tripId)
                                    .query(String.class)
                                    .single()
                        });

        assertThat(outcome)
                .containsExactly("RELEASED", "START_FAILED:BOOKING_RELEASED", "AVAILABLE", "1");
        assertThat(fixtures.occupancy(hubId)).isEqualTo(0);
    }

    @Test
    void noShowCandidateSweepListsAndProcessesMoreThanOneOrganization() {
        Org secondOrg = organizations.client("WW-87 second no-show organization");
        UUID secondHub = fixtures.hub(secondOrg.id(), "Second no-show hub", 2);
        UUID secondVehicle = fixtures.vehicle(secondOrg.id(), "RESERVED", true, null);
        UUID secondBooking = UUID.randomUUID();
        Instant start = NOW.minusSeconds(3600);
        organizations.system(() -> {
            jdbc.sql(
                            "INSERT INTO booking (id, organization_id, department_id, subject, hub_id, vehicle_id, vehicle_type,"
                                    + " status, start_at, end_at, quota_end, blocked_until, no_show_deadline, rules_version,"
                                    + " max_duration_min, min_battery_pct, no_show_min, deposit_cents, deposit_currency, status_changed_at)"
                                    + " VALUES (?, ?, ?, ?, ?, ?, 'ELECTRIC_BIKE', 'CONFIRMED', ?, ?, ?, ?, ?, 0,"
                                    + " 120, 20, 15, 2500, 'EUR', NULL)")
                    .params(
                            secondBooking,
                            secondOrg.id(),
                            secondOrg.defaultDepartment(),
                            "ww87-noshow-second-" + UUID.randomUUID(),
                            secondHub,
                            secondVehicle,
                            Timestamp.from(start),
                            Timestamp.from(start.plusSeconds(2 * 3600L)),
                            Timestamp.from(start.plusSeconds(2 * 3600L)),
                            Timestamp.from(start.plusSeconds(2 * 3600L)),
                            Timestamp.from(start.plusSeconds(15 * 60L)))
                    .update();
            return null;
        });

        clock.runOnce();

        String[] result =
                organizations.system(() ->
                        new String[] {
                            jdbc.sql("SELECT status FROM booking WHERE id=?")
                                    .param(secondBooking)
                                    .query(String.class)
                                    .single(),
                            jdbc.sql("SELECT state FROM vehicle WHERE id=?")
                                    .param(secondVehicle)
                                    .query(String.class)
                                    .single()
                        });
        assertThat(result).containsExactly("RELEASED", "AVAILABLE");
    }

    @Test
    void startRequestedBeforeNoShowDeadlineGetsTheApprovedFortyFiveSecondGrace() {
        Instant deadline = NOW.minusSeconds(30);
        organizations.system(() -> {
            jdbc.sql("UPDATE booking SET no_show_deadline=? WHERE id=?")
                    .params(Timestamp.from(deadline), bookingId)
                    .update();
            jdbc.sql("UPDATE trip SET start_requested_at=? WHERE id=?")
                    .params(Timestamp.from(deadline.minusSeconds(1)), tripId)
                    .update();
            return null;
        });

        clock.runOnce();
        assertThat(
                        organizations.system(() ->
                                jdbc.sql("SELECT status FROM booking WHERE id=?")
                                        .param(bookingId)
                                        .query(String.class)
                                        .single()))
                .isEqualTo("CONFIRMED");
        assertThat(
                        organizations.system(() ->
                                jdbc.sql("SELECT status FROM trip WHERE id=?")
                                        .param(tripId)
                                        .query(String.class)
                                        .single()))
                .isEqualTo("STARTING");

        organizations.system(() -> {
            jdbc.sql("UPDATE booking SET no_show_deadline=? WHERE id=?")
                    .params(Timestamp.from(NOW.minusSeconds(46)), bookingId)
                    .update();
            return null;
        });
        clock.runOnce();

        assertThat(
                        organizations.system(() ->
                                jdbc.sql("SELECT status FROM booking WHERE id=?")
                                        .param(bookingId)
                                        .query(String.class)
                                        .single()))
                .isEqualTo("RELEASED");
        assertThat(
                        organizations.system(() ->
                                jdbc.sql(
                                                "SELECT status || ':' || failure_reason FROM trip WHERE id=?")
                                        .param(tripId)
                                        .query(String.class)
                                        .single()))
                .isEqualTo("START_FAILED:BOOKING_RELEASED");
    }
}
