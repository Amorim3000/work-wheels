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
class TripRlsIT {
    @Autowired private JdbcClient jdbc;
    @Autowired private TransactionTemplate tx;
    @Autowired private CreateBooking createBooking;
    @Autowired private FleetApi fleet;

    private OrganizationFixtures db;
    private Org orgA;
    private Org orgB;
    private UUID hubId;
    private String employee;
    private UUID bookingId;
    private UUID tripId;

    @BeforeEach
    void setUp() {
        db = new OrganizationFixtures(jdbc, tx);
        orgA = db.client("Trip RLS A");
        orgB = db.client("Trip RLS B");
        employee = db.member(orgA.id(), orgA.defaultDepartment(), Role.EMPLOYEE);
        hubId = UUID.randomUUID();
        db.system(() -> {
            jdbc.sql(
                            "INSERT INTO hub (id, organization_id, name, location, latitude, longitude, physical_capacity, version)"
                                    + " VALUES (?, ?, 'Trip RLS Hub', 'Test', 40.63, -8.65, 10, 0)")
                    .params(hubId, orgA.id())
                    .update();
            jdbc.sql("UPDATE department SET quota=20 WHERE id=?")
                    .param(orgA.defaultDepartment())
                    .update();
            jdbc.sql(
                            "INSERT INTO use_rules (organization_id, max_duration_minutes, min_battery_percent,"
                                    + " turnaround_minutes, no_show_minutes, version, updated_at, updated_by)"
                                    + " VALUES (?, 120, 20, 10, 15, 0, now(), NULL)")
                    .param(orgA.id())
                    .update();
            return null;
        });
        UUID vehicleId =
                fleet.registerIfAbsent(
                                "TRIP-RLS-" + UUID.randomUUID().toString().substring(0, 8),
                                "ELECTRIC_BIKE",
                                Map.of("model", "RLS test vehicle"),
                                orgA.id(),
                                hubId)
                        .id();
        Instant start = Instant.now().plus(3, ChronoUnit.DAYS).truncatedTo(ChronoUnit.MINUTES);
        bookingId =
                TenantContext.call(
                        TenantContext.Scope.of(orgA.id()),
                        () ->
                                createBooking
                                        .create(
                                                new CreateBooking.Command(
                                                        employee,
                                                        orgA.id(),
                                                        hubId,
                                                        "ELECTRIC_BIKE",
                                                        start.toString(),
                                                        60,
                                                        null,
                                                        "trip-rls-" + UUID.randomUUID()))
                                        .booking()
                                        .id());
        tripId = UUID.randomUUID();
        db.system(() ->
                jdbc.sql(
                                "INSERT INTO trip (id, organization_id, booking_id, subject, department_id,"
                                        + " vehicle_id, status, start_requested_at, actual_start, planned_end, start_hub_id, version)"
                                        + " VALUES (?, ?, ?, ?, ?, ?, 'IN_PROGRESS', now(), now(), now() + interval '30 minutes', ?, 0)")
                        .params(
                                tripId,
                                orgA.id(),
                                bookingId,
                                employee,
                                orgA.defaultDepartment(),
                                vehicleId,
                                hubId)
                        .update());
    }

    @Test
    void tripRowsAreTenantIsolatedAndCrossOrganizationWritesAreRejected() {
        boolean applicationRoleBypassesRls =
                jdbc.sql("SELECT rolsuper OR rolbypassrls FROM pg_roles WHERE rolname=current_user")
                        .query(Boolean.class)
                        .single();
        long visibleToOwner = inOrganization(orgA, () -> countTrip(tripId));
        long visibleToOther = inOrganization(orgB, () -> countTrip(tripId));
        UUID secondBooking =
                TenantContext.call(
                        TenantContext.Scope.of(orgA.id()),
                        () ->
                                createBooking
                                        .create(
                                                new CreateBooking.Command(
                                                        employee,
                                                        orgA.id(),
                                                        hubId,
                                                        "ELECTRIC_BIKE",
                                                        Instant.now()
                                                                .plus(4, ChronoUnit.DAYS)
                                                                .toString(),
                                                        60,
                                                        null,
                                                        "trip-rls-" + UUID.randomUUID()))
                                        .booking()
                                        .id());

        assertThat(applicationRoleBypassesRls).isFalse();
        assertThat(visibleToOwner).isEqualTo(1);
        assertThat(visibleToOther).isZero();
        assertThatThrownBy(() ->
                        inOrganization(
                                orgB,
                                () ->
                                        tx.execute(status ->
                                                jdbc.sql(
                                                                "INSERT INTO trip (id, organization_id, booking_id, subject, department_id, vehicle_id,"
                                                                        + " status, start_requested_at, version) VALUES (?, ?, ?, ?, ?, ?, 'STARTING', now(), 0)")
                                                        .params(
                                                                UUID.randomUUID(),
                                                                orgA.id(),
                                                                secondBooking,
                                                                employee,
                                                                orgA.defaultDepartment(),
                                                                UUID.randomUUID())
                                                        .update())))
                .hasRootCauseMessage(
                        "ERROR: new row violates row-level security policy for table \"trip\"");
    }

    private long countTrip(UUID id) {
        return tx.execute(status ->
                jdbc.sql("SELECT count(*) FROM trip WHERE id=?")
                        .param(id)
                        .query(Long.class)
                        .single());
    }

    private <T> T inOrganization(Org organization, java.util.function.Supplier<T> action) {
        return TenantContext.call(TenantContext.Scope.of(organization.id()), action);
    }
}
