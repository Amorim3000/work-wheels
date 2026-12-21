package pt.ua.workwheels.booking.adapter.persistence;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import pt.ua.workwheels.booking.application.TripStore;
import pt.ua.workwheels.booking.domain.Trip;
import pt.ua.workwheels.booking.domain.TripStatus;
import pt.ua.workwheels.organization.api.RuleDefaults;

@Repository
public class JdbcTripRepository implements TripStore {
    private static final String SELECT =
            "SELECT id, organization_id, booking_id, subject, department_id, vehicle_id, vehicle_swapped, status, start_requested_at, actual_start, planned_end, start_hub_id, actual_end, end_hub_id, full_hub_extension_at, failure_reason, version FROM trip";
    private static final RowMapper<Trip> MAPPER =
            (rs, row) ->
                    new Trip(
                            rs.getObject("id", UUID.class),
                            rs.getObject("organization_id", UUID.class),
                            rs.getObject("booking_id", UUID.class),
                            rs.getString("subject"),
                            rs.getObject("department_id", UUID.class),
                            rs.getObject("vehicle_id", UUID.class),
                            rs.getBoolean("vehicle_swapped"),
                            TripStatus.valueOf(rs.getString("status")),
                            rs.getTimestamp("start_requested_at").toInstant(),
                            instant(rs.getTimestamp("actual_start")),
                            instant(rs.getTimestamp("planned_end")),
                            rs.getObject("start_hub_id", UUID.class),
                            instant(rs.getTimestamp("actual_end")),
                            rs.getObject("end_hub_id", UUID.class),
                            instant(rs.getTimestamp("full_hub_extension_at")),
                            false,
                            false,
                            rs.getString("failure_reason"),
                            rs.getLong("version"));

    private final JdbcClient jdbc;

    public JdbcTripRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<Trip> findById(UUID id) {
        return jdbc.sql(SELECT + " WHERE id = ?").param(id).query(MAPPER).optional();
    }

    @Override
    public Optional<Trip> findByIdForOwner(UUID id, String subject) {
        return jdbc.sql(SELECT + " WHERE id = ? AND subject = ?")
                .params(id, subject)
                .query(MAPPER)
                .optional();
    }

    @Override
    public Optional<Trip> findByBooking(UUID bookingId) {
        return jdbc.sql(SELECT + " WHERE booking_id = ? AND status <> 'START_FAILED'")
                .param(bookingId)
                .query(MAPPER)
                .optional();
    }

    @Override
    public Optional<Trip> lockByIdForUpdate(UUID id) {
        return jdbc.sql(SELECT + " WHERE id = ? FOR UPDATE").param(id).query(MAPPER).optional();
    }

    @Override
    public void insert(Trip t) {
        jdbc.sql(
                        "INSERT INTO trip (id, organization_id, booking_id, subject, department_id, vehicle_id, vehicle_swapped, status, start_requested_at, actual_start, planned_end, start_hub_id, actual_end, end_hub_id, full_hub_extension_at, failure_reason, version) VALUES (:id,:org,:booking,:subject,:department,:vehicle,:swapped,:status,:requested,:start,:end,:startHub,:actualEnd,:endHub,:extension,:failure,:version)")
                .param("id", t.id())
                .param("org", t.organizationId())
                .param("booking", t.bookingId())
                .param("subject", t.subject())
                .param("department", t.departmentId())
                .param("vehicle", t.vehicleId())
                .param("swapped", t.vehicleSwapped())
                .param("status", t.status().name())
                .param("requested", Timestamp.from(t.startRequestedAt()))
                .param("start", timestamp(t.actualStart()))
                .param("end", timestamp(t.plannedEnd()))
                .param("startHub", t.startHubId())
                .param("actualEnd", timestamp(t.actualEnd()))
                .param("endHub", t.endHubId())
                .param("extension", timestamp(t.fullHubExtensionAt()))
                .param("failure", t.failureReason())
                .param("version", t.version())
                .update();
    }

    @Override
    public void update(Trip t) {
        int changed =
                jdbc.sql(
                                "UPDATE trip SET vehicle_id=:vehicle, vehicle_swapped=:swapped, status=:status, actual_start=:start, planned_end=:end, start_hub_id=:startHub, actual_end=:actualEnd, end_hub_id=:endHub, full_hub_extension_at=:extension, failure_reason=:failure, version=:version WHERE id=:id")
                        .param("vehicle", t.vehicleId())
                        .param("swapped", t.vehicleSwapped())
                        .param("status", t.status().name())
                        .param("start", timestamp(t.actualStart()))
                        .param("end", timestamp(t.plannedEnd()))
                        .param("startHub", t.startHubId())
                        .param("actualEnd", timestamp(t.actualEnd()))
                        .param("endHub", t.endHubId())
                        .param("extension", timestamp(t.fullHubExtensionAt()))
                        .param("failure", t.failureReason())
                        .param("version", t.version())
                        .param("id", t.id())
                        .update();
        if (changed != 1) throw new IllegalStateException("trip update lost");
    }

    @Override
    public Optional<Trip> findActiveBySubject(String subject) {
        return jdbc.sql(
                        SELECT
                                + " WHERE subject=? AND status IN ('IN_PROGRESS','OVERDUE') ORDER BY actual_start DESC,id DESC LIMIT 1")
                .param(subject)
                .query(MAPPER)
                .optional();
    }

    @Override
    public List<Trip> findOverdue(Instant before) {
        return jdbc.sql(
                        SELECT
                                // WW-118 FR-004: the real threshold T = E + (F - 1) x D, in SQL
                                // before
                                // the limit, so trips not yet overdue never starve one that is.
                                + " WHERE status='IN_PROGRESS' AND EXISTS (SELECT 1 FROM booking b WHERE b.id=trip.booking_id AND trip.planned_end + (b.end_at - b.start_at) * ? <= ?) ORDER BY planned_end,id LIMIT 200")
                .param(RuleDefaults.OVERDUE_FACTOR - 1)
                .param(Timestamp.from(before))
                .query(MAPPER)
                .list();
    }

    @Override
    public List<Trip> findOverdueStatus(int limit) {
        return jdbc.sql(SELECT + " WHERE status='OVERDUE' ORDER BY planned_end,id LIMIT ?")
                .param(limit)
                .query(MAPPER)
                .list();
    }

    @Override
    public List<UUID> activeWithoutOvertimeStop(int limit) {
        return jdbc.sql(
                        "SELECT id FROM trip WHERE status IN ('IN_PROGRESS','OVERDUE') AND overtime_stopped_at IS NULL ORDER BY actual_start,id LIMIT ?")
                .param(limit)
                .query(UUID.class)
                .list();
    }

    @Override
    public boolean recordOvertimeStop(UUID tripId, Instant stoppedAt) {
        return jdbc.sql(
                                "UPDATE trip SET overtime_stopped_at=? WHERE id=? AND overtime_stopped_at IS NULL AND status IN ('IN_PROGRESS','OVERDUE')")
                        .params(Timestamp.from(stoppedAt), tripId)
                        .update()
                == 1;
    }

    @Override
    public Optional<Instant> overtimeStoppedAt(UUID tripId) {
        return jdbc.sql("SELECT overtime_stopped_at FROM trip WHERE id=?")
                .param(tripId)
                .query((rs, n) -> rs.getTimestamp(1))
                .optional()
                .filter(java.util.Objects::nonNull)
                .map(Timestamp::toInstant);
    }

    @Override
    public List<Trip> history(
            String subject, Instant cursorActualStart, UUID cursorTripId, int limitPlusOne) {
        if (cursorActualStart == null || cursorTripId == null) {
            return jdbc.sql(
                            SELECT
                                    + " WHERE subject=? AND status IN ('IN_PROGRESS','OVERDUE','COMPLETED','RECOVERED') ORDER BY actual_start DESC,id DESC LIMIT ?")
                    .params(subject, limitPlusOne)
                    .query(MAPPER)
                    .list();
        }
        return jdbc.sql(
                        SELECT
                                + " WHERE subject=? AND status IN ('IN_PROGRESS','OVERDUE','COMPLETED','RECOVERED') AND (actual_start<? OR (actual_start=? AND id<?)) ORDER BY actual_start DESC,id DESC LIMIT ?")
                .params(
                        subject,
                        Timestamp.from(cursorActualStart),
                        Timestamp.from(cursorActualStart),
                        cursorTripId,
                        limitPlusOne)
                .query(MAPPER)
                .list();
    }

    @Override
    public List<Trip> completedHistory(
            String subject, Instant cursorActualStart, UUID cursorTripId, int limitPlusOne) {
        if (cursorActualStart == null || cursorTripId == null) {
            return jdbc.sql(
                            SELECT
                                    + " WHERE subject=? AND status IN ('COMPLETED','RECOVERED') ORDER BY actual_start DESC,id DESC LIMIT ?")
                    .params(subject, limitPlusOne)
                    .query(MAPPER)
                    .list();
        }
        return jdbc.sql(
                        SELECT
                                + " WHERE subject=? AND status IN ('COMPLETED','RECOVERED') AND (actual_start<? OR (actual_start=? AND id<?)) ORDER BY actual_start DESC,id DESC LIMIT ?")
                .params(
                        subject,
                        Timestamp.from(cursorActualStart),
                        Timestamp.from(cursorActualStart),
                        cursorTripId,
                        limitPlusOne)
                .query(MAPPER)
                .list();
    }

    @Override
    public List<Trip> completedBetween(UUID organizationId, Instant from, Instant to) {
        return jdbc.sql(
                        SELECT
                                + " WHERE organization_id=? AND status='COMPLETED' AND actual_start<? AND actual_end>=? ORDER BY actual_end,id")
                .params(organizationId, Timestamp.from(to), Timestamp.from(from))
                .query(MAPPER)
                .list();
    }

    @Override
    public int refusedPayments(UUID bookingId) {
        return jdbc.sql(
                        "SELECT count(*)::int FROM trip WHERE booking_id=? AND status='START_FAILED' AND failure_reason='PAYMENT_REFUSED'")
                .param(bookingId)
                .query(Integer.class)
                .single();
    }

    @Override
    public boolean hasOtherActiveBySubject(String subject, UUID excludedBookingId) {
        return Boolean.TRUE.equals(
                jdbc.sql(
                                "SELECT EXISTS(SELECT 1 FROM trip WHERE subject=? AND booking_id<>? AND status IN ('IN_PROGRESS','OVERDUE'))")
                        .params(subject, excludedBookingId)
                        .query(Boolean.class)
                        .single());
    }

    @Override
    public Map<UUID, Duration> bookedDurations(Collection<UUID> bookingIds) {
        if (bookingIds.isEmpty()) return Map.of();
        Map<UUID, Duration> durations = new HashMap<>();
        jdbc.sql("SELECT id, start_at, end_at FROM booking WHERE id IN (:ids)")
                .param("ids", bookingIds)
                .query(rs -> {
                    durations.put(
                            rs.getObject("id", UUID.class),
                            Duration.between(
                                    rs.getTimestamp("start_at").toInstant(),
                                    rs.getTimestamp("end_at").toInstant()));
                });
        return durations;
    }

    private static Timestamp timestamp(java.time.Instant value) {
        return value == null ? null : Timestamp.from(value);
    }

    private static java.time.Instant instant(Timestamp value) {
        return value == null ? null : value.toInstant();
    }
}
