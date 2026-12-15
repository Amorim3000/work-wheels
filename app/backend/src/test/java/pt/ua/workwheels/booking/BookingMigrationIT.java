package pt.ua.workwheels.booking;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;
import pt.ua.workwheels.booking.application.CreateBooking;
import pt.ua.workwheels.fleet.api.FleetApi;
import pt.ua.workwheels.organization.api.Role;
import pt.ua.workwheels.organization.api.TenantContext;
import pt.ua.workwheels.support.OrganizationFixtures;
import pt.ua.workwheels.support.OrganizationFixtures.Org;
import pt.ua.workwheels.support.PostgresTestConfiguration;
import pt.ua.workwheels.support.TestJwtConfiguration;

@SpringBootTest
@Import({PostgresTestConfiguration.class, TestJwtConfiguration.class})
class BookingMigrationIT {
    @Autowired private CreateBooking createBooking;
    @Autowired private FleetApi fleet;
    @Autowired private JdbcClient jdbc;
    @Autowired private TransactionTemplate tx;

    private OrganizationFixtures db;
    private Org org;
    private UUID hubId;
    private UUID vehicleId;
    private String employee;

    @BeforeEach
    void setUp() {
        db = new OrganizationFixtures(jdbc, tx);
        org = db.client("Booking migration checks");
        hubId = UUID.randomUUID();
        employee = db.member(org.id(), org.defaultDepartment(), Role.EMPLOYEE);
        db.system(() -> {
            jdbc.sql(
                            "INSERT INTO hub (id, organization_id, name, location, latitude, longitude, physical_capacity, version)"
                                    + " VALUES (?, ?, 'Migration Hub', 'Aveiro Campus', 40.6300, -8.6500, 10, 0)")
                    .params(hubId, org.id())
                    .update();
            jdbc.sql("UPDATE department SET quota = 20 WHERE id = ?")
                    .param(org.defaultDepartment())
                    .update();
            jdbc.sql(
                            "INSERT INTO use_rules (organization_id, max_duration_minutes, min_battery_percent,"
                                    + " turnaround_minutes, no_show_minutes, version, updated_at, updated_by)"
                                    + " VALUES (?, 120, 20, 10, 15, 0, now(), NULL)")
                    .param(org.id())
                    .update();
            return null;
        });
        vehicleId =
                fleet.registerIfAbsent(
                                "MIGRATION-" + UUID.randomUUID().toString().substring(0, 8),
                                "ELECTRIC_BIKE",
                                Map.of("model", "Migration vehicle"),
                                org.id(),
                                hubId)
                        .id();
    }

    @Test
    void migrationInstallsForcedTenantRlsIndexesAndExclusionConstraint() {
        db.system(() -> {
            assertThat(
                            jdbc.sql(
                                            "SELECT relrowsecurity AND relforcerowsecurity FROM pg_class WHERE oid = 'booking'::regclass")
                                    .query(Boolean.class)
                                    .single())
                    .isTrue();
            assertThat(
                            jdbc.sql(
                                            "SELECT count(*) FROM pg_constraint WHERE conrelid = 'booking'::regclass AND conname = 'booking_no_overlap' AND contype = 'x'")
                                    .query(Integer.class)
                                    .single())
                    .isEqualTo(1);
            assertThat(
                            jdbc.sql(
                                            "SELECT count(*) FROM pg_indexes WHERE schemaname = current_schema() AND tablename = 'booking' AND indexname IN ('booking_quota', 'booking_vehicle_previous', 'booking_mine', 'booking_idempotency', 'booking_clock')")
                                    .query(Integer.class)
                                    .single())
                    .isEqualTo(5);
            return null;
        });
    }

    @Test
    void exclusionConstraintRejectsOverlapAndAnotherTenantCannotReadTheBooking() {
        Instant start = Instant.now().plus(3, ChronoUnit.DAYS).truncatedTo(ChronoUnit.MINUTES);
        UUID bookingId =
                TenantContext.call(
                        TenantContext.Scope.of(org.id()),
                        () ->
                                createBooking
                                        .create(
                                                new CreateBooking.Command(
                                                        employee,
                                                        org.id(),
                                                        hubId,
                                                        "ELECTRIC_BIKE",
                                                        start.toString(),
                                                        60,
                                                        null,
                                                        "migration-check"))
                                        .booking()
                                        .id());

        assertThatThrownBy(() ->
                        db.system(() ->
                                jdbc.sql(
                                                "INSERT INTO booking (id, organization_id, department_id, subject, hub_id, destination_hub_id, vehicle_id, vehicle_type, status, cancel_reason, start_at, end_at, quota_end, blocked_until, no_show_deadline, rules_version, max_duration_min, min_battery_pct, no_show_min, deposit_cents, deposit_currency, client_request_id, request_fingerprint, created_at, status_changed_at, version) "
                                                        + "SELECT ?, organization_id, department_id, subject, hub_id, destination_hub_id, vehicle_id, vehicle_type, status, cancel_reason, start_at, end_at, quota_end, blocked_until, no_show_deadline, rules_version, max_duration_min, min_battery_pct, no_show_min, deposit_cents, deposit_currency, NULL, NULL, created_at, status_changed_at, version FROM booking WHERE id = ?")
                                        .params(UUID.randomUUID(), bookingId)
                                        .update()))
                .hasMessageContaining("booking_no_overlap");

        Org other = db.client("Other booking migration tenant");
        long visible =
                TenantContext.call(
                        TenantContext.Scope.of(other.id()),
                        () ->
                                tx.execute(status ->
                                        jdbc.sql("SELECT count(*) FROM booking")
                                                .query(Long.class)
                                                .single()));
        assertThat(visible).isZero();
    }
}
