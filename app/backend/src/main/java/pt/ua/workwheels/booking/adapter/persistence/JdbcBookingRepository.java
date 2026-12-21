package pt.ua.workwheels.booking.adapter.persistence;

import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Savepoint;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import pt.ua.workwheels.booking.application.BookingStore;
import pt.ua.workwheels.booking.domain.Availability;
import pt.ua.workwheels.booking.domain.Booking;
import pt.ua.workwheels.booking.domain.BookingInterval;
import pt.ua.workwheels.booking.domain.BookingStatus;
import pt.ua.workwheels.booking.domain.CancelReason;

@Repository
public class JdbcBookingRepository implements BookingStore {

    private static final String SELECT_BOOKING =
            """
            SELECT b.id, b.organization_id, b.department_id, b.subject, b.hub_id, b.destination_hub_id,
                   b.vehicle_id, v.identifier AS vehicle_identifier, b.vehicle_type, b.status, b.cancel_reason,
                   b.start_at, b.end_at, b.quota_end, b.blocked_until, b.no_show_deadline,
                   b.rules_version, b.max_duration_min, b.min_battery_pct, b.no_show_min,
                   b.deposit_cents, b.deposit_currency, b.client_request_id, b.request_fingerprint,
                   b.created_at, b.status_changed_at, b.version
            FROM booking b
            LEFT JOIN vehicle v ON v.id = b.vehicle_id
            """;

    private static final RowMapper<Booking> MAPPER =
            (rs, rowNum) -> {
                String cancelRaw = rs.getString("cancel_reason");
                Timestamp changedTs = rs.getTimestamp("status_changed_at");
                return new Booking(
                        rs.getObject("id", UUID.class),
                        rs.getObject("organization_id", UUID.class),
                        rs.getObject("department_id", UUID.class),
                        rs.getString("subject"),
                        rs.getObject("hub_id", UUID.class),
                        rs.getObject("destination_hub_id", UUID.class),
                        rs.getObject("vehicle_id", UUID.class),
                        rs.getString("vehicle_identifier"),
                        rs.getString("vehicle_type"),
                        BookingStatus.valueOf(rs.getString("status")),
                        cancelRaw == null ? null : CancelReason.valueOf(cancelRaw),
                        rs.getTimestamp("start_at").toInstant(),
                        rs.getTimestamp("end_at").toInstant(),
                        rs.getTimestamp("quota_end").toInstant(),
                        rs.getTimestamp("blocked_until").toInstant(),
                        rs.getTimestamp("no_show_deadline").toInstant(),
                        rs.getLong("rules_version"),
                        rs.getInt("max_duration_min"),
                        rs.getInt("min_battery_pct"),
                        rs.getInt("no_show_min"),
                        rs.getLong("deposit_cents"),
                        rs.getString("deposit_currency"),
                        rs.getString("client_request_id"),
                        rs.getString("request_fingerprint"),
                        rs.getTimestamp("created_at").toInstant(),
                        changedTs == null ? null : changedTs.toInstant(),
                        rs.getLong("version"));
            };

    private final JdbcClient jdbc;
    private final JdbcTemplate jdbcTemplate;

    public JdbcBookingRepository(JdbcClient jdbc, JdbcTemplate jdbcTemplate) {
        this.jdbc = jdbc;
        this.jdbcTemplate = jdbcTemplate;
    }

    public void setLocalLockTimeoutMillis(long millis) {
        jdbc.sql("SET LOCAL lock_timeout = '" + millis + "ms'").update();
    }

    public Optional<Booking> findByIdempotencyKey(
            UUID organizationId, String subject, String clientRequestId) {
        return jdbc.sql(
                        SELECT_BOOKING
                                + " WHERE b.organization_id = ? AND b.subject = ? AND b.client_request_id = ?")
                .params(organizationId, subject, clientRequestId)
                .query(MAPPER)
                .optional();
    }

    /**
     * Inserts a booking inside a PostgreSQL SAVEPOINT so that a 23P01 exclusion violation
     * (including from an RLS-invisible cross-org booking on a reallocated vehicle) rolls back only
     * the savepoint without aborting the surrounding transaction.
     */
    public InsertOutcome insertWithSavepoint(Booking b) {
        return jdbcTemplate.execute(
                (ConnectionCallback<InsertOutcome>)
                        conn -> {
                            Savepoint sp = conn.setSavepoint("sp_booking_insert");
                            try (PreparedStatement ps =
                                    conn.prepareStatement(
                                            """
                                            INSERT INTO booking (
                                                id, organization_id, department_id, subject, hub_id, destination_hub_id,
                                                vehicle_id, vehicle_type, status, cancel_reason,
                                                start_at, end_at, quota_end, blocked_until, no_show_deadline,
                                                rules_version, max_duration_min, min_battery_pct, no_show_min,
                                                deposit_cents, deposit_currency, client_request_id, request_fingerprint,
                                                created_at, status_changed_at, version
                                            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                                            """)) {
                                ps.setObject(1, b.id());
                                ps.setObject(2, b.organizationId());
                                ps.setObject(3, b.departmentId());
                                ps.setString(4, b.subject());
                                ps.setObject(5, b.hubId());
                                ps.setObject(6, b.destinationHubId());
                                ps.setObject(7, b.vehicleId());
                                ps.setString(8, b.vehicleType());
                                ps.setString(9, b.status().name());
                                ps.setString(
                                        10,
                                        b.cancelReason() == null ? null : b.cancelReason().name());
                                ps.setTimestamp(11, Timestamp.from(b.startAt()));
                                ps.setTimestamp(12, Timestamp.from(b.endAt()));
                                ps.setTimestamp(13, Timestamp.from(b.quotaEnd()));
                                ps.setTimestamp(14, Timestamp.from(b.blockedUntil()));
                                ps.setTimestamp(15, Timestamp.from(b.noShowDeadline()));
                                ps.setLong(16, b.rulesVersion());
                                ps.setInt(17, b.maxDurationMin());
                                ps.setInt(18, b.minBatteryPercent());
                                ps.setInt(19, b.noShowMin());
                                ps.setLong(20, b.depositCents());
                                ps.setString(21, b.depositCurrency());
                                ps.setString(22, b.clientRequestId());
                                ps.setString(23, b.requestFingerprint());
                                ps.setTimestamp(24, Timestamp.from(b.createdAt()));
                                ps.setTimestamp(
                                        25,
                                        b.statusChangedAt() == null
                                                ? null
                                                : Timestamp.from(b.statusChangedAt()));
                                ps.setLong(26, b.version());
                                ps.executeUpdate();
                                conn.releaseSavepoint(sp);
                                return InsertOutcome.INSERTED;
                            } catch (SQLException e) {
                                conn.rollback(sp);
                                conn.releaseSavepoint(sp);
                                String state = e.getSQLState();
                                if ("23P01".equals(state)) {
                                    return InsertOutcome.EXCLUSION_CONFLICT;
                                }
                                if ("23505".equals(state)) {
                                    return InsertOutcome.IDEMPOTENCY_CONFLICT;
                                }
                                throw new org.springframework.dao.DataIntegrityViolationException(
                                        "Failed to insert booking", e);
                            }
                        });
    }

    public boolean hasVisibleOverlap(UUID vehicleId, BookingInterval blocked) {
        Integer count =
                jdbc.sql(
                                """
                                SELECT COUNT(*) FROM booking
                                WHERE vehicle_id = ?
                                  AND status IN ('CONFIRMED', 'STARTED')
                                  AND tstzrange(start_at, blocked_until, '[)') && tstzrange(?, ?, '[)')
                                """)
                        .params(
                                vehicleId,
                                Timestamp.from(blocked.start()),
                                Timestamp.from(blocked.end()))
                        .query(Integer.class)
                        .single();
        return count > 0;
    }

    @Override
    public boolean hasVisibleOverlapExcept(
            UUID vehicleId, BookingInterval blocked, UUID excludedBookingId) {
        Integer count =
                jdbc.sql(
                                "SELECT COUNT(*) FROM booking WHERE vehicle_id=? AND id<>? "
                                        + "AND status IN ('CONFIRMED','STARTED') "
                                        + "AND tstzrange(start_at, blocked_until, '[)') && tstzrange(?, ?, '[)')")
                        .params(
                                vehicleId,
                                excludedBookingId,
                                Timestamp.from(blocked.start()),
                                Timestamp.from(blocked.end()))
                        .query(Integer.class)
                        .single();
        return count > 0;
    }

    // Row-level security: a range && is not leakproof, so PostgreSQL evaluates it after the policy
    // and never in the index,
    // and the read grows with the history. Comparing the two ends is the same half-open overlap,
    // and the index serves it.
    public Map<UUID, List<BookingInterval>> overlappingBlockedByVehicle(
            UUID organizationId, List<UUID> vehicleIds, BookingInterval blocked) {
        return overlappingBlockedByVehicle(organizationId, vehicleIds, blocked, null);
    }

    @Override
    public Map<UUID, List<BookingInterval>> overlappingBlockedByVehicle(
            UUID organizationId,
            List<UUID> vehicleIds,
            BookingInterval blocked,
            UUID excludedBookingId) {
        if (vehicleIds.isEmpty()) {
            return Map.of();
        }
        Map<UUID, List<BookingInterval>> map = new HashMap<>();
        jdbc.sql(
                        """
                        SELECT vehicle_id, start_at, blocked_until
                        FROM booking
                        WHERE organization_id = ?
                          AND vehicle_id = ANY(?)
                          AND status IN ('CONFIRMED', 'STARTED')
                          AND blocked_until > ? AND start_at < ?
                          AND id IS DISTINCT FROM ?::uuid
                        """)
                .params(
                        organizationId,
                        vehicleIds.toArray(UUID[]::new),
                        Timestamp.from(blocked.start()),
                        Timestamp.from(blocked.end()),
                        excludedBookingId)
                .query((rs, rowNum) -> {
                    UUID vid = rs.getObject("vehicle_id", UUID.class);
                    BookingInterval iv =
                            BookingInterval.of(
                                    rs.getTimestamp("start_at").toInstant(),
                                    rs.getTimestamp("blocked_until").toInstant());
                    map.computeIfAbsent(vid, k -> new ArrayList<>()).add(iv);
                    return null;
                })
                .list();
        return map;
    }

    public Map<UUID, Availability.PreviousBookingFacts> previousBookingByVehicle(
            UUID organizationId, List<UUID> vehicleIds, Instant start) {
        return previousBookingByVehicle(organizationId, vehicleIds, start, null);
    }

    @Override
    public Map<UUID, Availability.PreviousBookingFacts> previousBookingByVehicle(
            UUID organizationId, List<UUID> vehicleIds, Instant start, UUID excludedBookingId) {
        if (vehicleIds.isEmpty()) {
            return Map.of();
        }
        Map<UUID, Availability.PreviousBookingFacts> map = new HashMap<>();
        jdbc.sql(
                        """
                        SELECT b.vehicle_id, b.end_at, b.blocked_until
                        FROM unnest(?) AS v(id)
                        CROSS JOIN LATERAL (
                            SELECT vehicle_id, end_at, blocked_until
                            FROM booking
                            WHERE organization_id = ?
                              AND vehicle_id = v.id
                              AND status IN ('CONFIRMED', 'STARTED')
                              AND blocked_until <= ?
                              AND id IS DISTINCT FROM ?::uuid
                            ORDER BY blocked_until DESC, end_at DESC, id DESC
                            LIMIT 1) b
                        """)
                .params(
                        vehicleIds.toArray(UUID[]::new),
                        organizationId,
                        Timestamp.from(start),
                        excludedBookingId)
                .query((rs, rowNum) -> {
                    UUID vid = rs.getObject("vehicle_id", UUID.class);
                    map.put(
                            vid,
                            new Availability.PreviousBookingFacts(
                                    rs.getTimestamp("end_at").toInstant(),
                                    rs.getTimestamp("blocked_until").toInstant()));
                    return null;
                })
                .list();
        return map;
    }

    public List<BookingInterval> overlappingQuotaIntervals(
            UUID organizationId, UUID departmentId, BookingInterval usage) {
        return overlappingQuotaIntervals(organizationId, departmentId, usage, null);
    }

    @Override
    public List<BookingInterval> overlappingQuotaIntervals(
            UUID organizationId, UUID departmentId, BookingInterval usage, UUID excludedBookingId) {
        return jdbc.sql(
                        """
                        SELECT start_at, quota_end
                        FROM booking
                        WHERE organization_id = ?
                          AND department_id = ?
                          AND status IN ('CONFIRMED', 'STARTED')
                          AND quota_end > ? AND start_at < ? AND quota_end > start_at
                          AND id IS DISTINCT FROM ?::uuid
                        """)
                .params(
                        organizationId,
                        departmentId,
                        Timestamp.from(usage.start()),
                        Timestamp.from(usage.end()),
                        excludedBookingId)
                .query((rs, rowNum) ->
                        BookingInterval.of(
                                rs.getTimestamp("start_at").toInstant(),
                                rs.getTimestamp("quota_end").toInstant()))
                .list();
    }

    @Transactional(readOnly = true)
    public Optional<Booking> findByIdForOwner(UUID id, String subject) {
        return jdbc.sql(SELECT_BOOKING + " WHERE b.id = ? AND b.subject = ?")
                .params(id, subject)
                .query(MAPPER)
                .optional();
    }

    @Transactional(readOnly = true)
    public List<Booking> listMine(
            UUID organizationId, String subject, BookingStatus status, int limit, int offset) {
        if (status == null) {
            return jdbc.sql(
                            SELECT_BOOKING
                                    + " WHERE b.organization_id = ? AND b.subject = ? ORDER BY b.start_at DESC, b.id DESC LIMIT ? OFFSET ?")
                    .params(organizationId, subject, limit, offset)
                    .query(MAPPER)
                    .list();
        }
        return jdbc.sql(
                        SELECT_BOOKING
                                + " WHERE b.organization_id = ? AND b.subject = ? AND b.status = ? ORDER BY b.start_at DESC, b.id DESC LIMIT ? OFFSET ?")
                .params(organizationId, subject, status.name(), limit, offset)
                .query(MAPPER)
                .list();
    }

    @Transactional(readOnly = true)
    @Override
    public List<Booking> upcomingMine(UUID organizationId, String subject, Instant now, int limit) {
        return jdbc.sql(
                        SELECT_BOOKING
                                + " WHERE b.organization_id = ? AND b.subject = ? AND b.status = 'CONFIRMED' AND b.start_at > ? ORDER BY b.start_at, b.id LIMIT ?")
                .params(organizationId, subject, Timestamp.from(now), limit)
                .query(MAPPER)
                .list();
    }

    @Transactional(readOnly = true)
    public long countMine(UUID organizationId, String subject, BookingStatus status) {
        if (status == null) {
            return jdbc.sql(
                            "SELECT COUNT(*) FROM booking WHERE organization_id = ? AND subject = ?")
                    .params(organizationId, subject)
                    .query(Long.class)
                    .single();
        }
        return jdbc.sql(
                        "SELECT COUNT(*) FROM booking WHERE organization_id = ? AND subject = ? AND status = ?")
                .params(organizationId, subject, status.name())
                .query(Long.class)
                .single();
    }

    @Transactional(propagation = Propagation.MANDATORY, readOnly = true)
    public boolean hasActiveTrip(String subject) {
        return jdbc.sql(
                        "SELECT EXISTS (SELECT 1 FROM booking WHERE subject = ? AND status = 'STARTED')")
                .param(subject)
                .query(Boolean.class)
                .single();
    }

    @Transactional(propagation = Propagation.MANDATORY)
    @Override
    public List<Booking> lockConfirmedForSubject(String subject) {
        return jdbc.sql(
                        SELECT_BOOKING
                                + " WHERE b.subject = ? AND b.status = 'CONFIRMED' ORDER BY b.id FOR UPDATE OF b")
                .param(subject)
                .query(MAPPER)
                .list();
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public int cancelConfirmed(UUID bookingId, CancelReason reason, Instant now) {
        return jdbc.sql(
                        """
                        UPDATE booking
                        SET status = 'CANCELLED',
                            cancel_reason = ?,
                            status_changed_at = ?,
                            version = version + 1
                        WHERE id = ? AND status = 'CONFIRMED'
                        """)
                .params(reason.name(), Timestamp.from(now), bookingId)
                .update();
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public Optional<Booking> lockByIdForOwner(UUID id, String subject) {
        return jdbc.sql(SELECT_BOOKING + " WHERE b.id = ? AND b.subject = ? FOR UPDATE OF b")
                .params(id, subject)
                .query(MAPPER)
                .optional();
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY, readOnly = true)
    public boolean hasOpenConfirmedBooking(UUID vehicleId, Instant now) {
        return jdbc.sql(
                        "SELECT EXISTS (SELECT 1 FROM booking WHERE vehicle_id = ? AND status = 'CONFIRMED' AND start_at <= ?)")
                .params(vehicleId, Timestamp.from(now))
                .query(Boolean.class)
                .single();
    }

    @Override
    public boolean rescheduleWithSavepoint(Booking b) {
        return updateUnderSavepoint(
                """
                UPDATE booking
                SET vehicle_id = ?, start_at = ?, end_at = ?, quota_end = ?, blocked_until = ?,
                    no_show_deadline = ?, rules_version = ?, max_duration_min = ?,
                    min_battery_pct = ?, no_show_min = ?, deposit_cents = ?,
                    deposit_currency = ?, version = ?
                WHERE id = ? AND status = 'CONFIRMED'
                """,
                b.vehicleId(),
                Timestamp.from(b.startAt()),
                Timestamp.from(b.endAt()),
                Timestamp.from(b.quotaEnd()),
                Timestamp.from(b.blockedUntil()),
                Timestamp.from(b.noShowDeadline()),
                b.rulesVersion(),
                b.maxDurationMin(),
                b.minBatteryPercent(),
                b.noShowMin(),
                b.depositCents(),
                b.depositCurrency(),
                b.version(),
                b.id());
    }

    @Transactional(propagation = Propagation.MANDATORY, readOnly = true)
    public boolean hasUnfinishedBooking(UUID vehicleId, Instant now) {
        return jdbc.sql(
                        "SELECT EXISTS (SELECT 1 FROM booking WHERE vehicle_id = ? AND status = 'CONFIRMED' AND end_at > ?)")
                .params(vehicleId, Timestamp.from(now))
                .query(Boolean.class)
                .single();
    }

    public Map<UUID, Integer> usageAt(UUID organizationId, Instant asOf) {
        Map<UUID, Integer> usage = new LinkedHashMap<>();
        jdbc.sql(
                        """
                        SELECT department_id, COUNT(*)::int AS cnt
                        FROM booking
                        WHERE organization_id = ?
                          AND status IN ('CONFIRMED', 'STARTED')
                          AND start_at <= ?
                          AND quota_end > ?
                        GROUP BY department_id
                        """)
                .params(organizationId, Timestamp.from(asOf), Timestamp.from(asOf))
                .query((rs, rowNum) -> {
                    usage.put(rs.getObject("department_id", UUID.class), rs.getInt("cnt"));
                    return null;
                })
                .list();
        return usage;
    }

    public Optional<Booking> lockByIdForUpdate(UUID bookingId) {
        return jdbc.sql(SELECT_BOOKING + " WHERE b.id = ? FOR UPDATE OF b")
                .param(bookingId)
                .query(MAPPER)
                .optional();
    }

    @Override
    public int releaseQuotaAtReturn(UUID bookingId, Instant actualEnd) {
        return jdbc.sql(
                        "UPDATE booking SET quota_end=LEAST(quota_end, ?), version=version+1 "
                                + "WHERE id=? AND status='STARTED' AND quota_end>? ")
                .params(Timestamp.from(actualEnd), bookingId, Timestamp.from(actualEnd))
                .update();
    }

    @Override
    public List<Booking> lockConfirmedForVehicle(
            UUID organizationId, UUID vehicleId, Instant after) {
        return jdbc.sql(
                        SELECT_BOOKING
                                + " WHERE b.organization_id = ? AND b.vehicle_id = ? "
                                + "AND b.status = 'CONFIRMED' AND b.no_show_deadline > ? "
                                + "ORDER BY b.id FOR UPDATE OF b")
                .params(organizationId, vehicleId, Timestamp.from(after))
                .query(MAPPER)
                .list();
    }

    @Override
    public List<UUID> confirmedBookingIdsForVehicle(
            UUID organizationId, UUID vehicleId, Instant after) {
        return jdbc.sql(
                        "SELECT id FROM booking WHERE organization_id = ? AND vehicle_id = ? "
                                + "AND status = 'CONFIRMED' AND no_show_deadline > ? ORDER BY id")
                .params(organizationId, vehicleId, Timestamp.from(after))
                .query(UUID.class)
                .list();
    }

    public boolean updateVehicleWithSavepoint(UUID bookingId, UUID newVehicleId) {
        return updateUnderSavepoint(
                "UPDATE booking SET vehicle_id = ?, version = version + 1 WHERE id = ?",
                newVehicleId,
                bookingId);
    }

    /** False on 23P01, with only the savepoint rolled back; true when the row was written. */
    private boolean updateUnderSavepoint(String sql, Object... parameters) {
        return Boolean.TRUE.equals(
                jdbcTemplate.execute(
                        (ConnectionCallback<Boolean>)
                                conn -> {
                                    Savepoint sp = conn.setSavepoint("sp_booking_update");
                                    try (PreparedStatement ps = conn.prepareStatement(sql)) {
                                        for (int i = 0; i < parameters.length; i++) {
                                            ps.setObject(i + 1, parameters[i]);
                                        }
                                        int rows = ps.executeUpdate();
                                        conn.releaseSavepoint(sp);
                                        return rows == 1;
                                    } catch (SQLException e) {
                                        conn.rollback(sp);
                                        conn.releaseSavepoint(sp);
                                        if ("23P01".equals(e.getSQLState())) {
                                            return false;
                                        }
                                        throw new org.springframework.dao
                                                .DataIntegrityViolationException(
                                                "Failed to update booking", e);
                                    }
                                }));
    }

    /** The one rule for "this vehicle can no longer serve the booking" (sweep and warning). */
    private static final String VEHICLE_WITHDRAWN =
            """
            (v.id IS NULL
             OR v.active = false
             OR v.state IN ('MAINTENANCE', 'RETIRED')
             OR v.organization_id IS DISTINCT FROM b.organization_id
             OR v.current_hub_id IS DISTINCT FROM b.hub_id
             OR v.relocating_to_hub_id IS NOT NULL)
            """;

    public List<ReassignableBooking> findWithdrawnConfirmedBookings(
            Instant now, Instant afterStart, UUID afterId) {
        return jdbc.sql(
                        """
                        SELECT b.id, b.organization_id, b.start_at
                        FROM booking b
                        LEFT JOIN vehicle v ON v.id = b.vehicle_id
                        WHERE b.status = 'CONFIRMED'
                          AND b.no_show_deadline > ?
                          AND (?::timestamptz IS NULL OR (b.start_at, b.id) > (?, ?::uuid))
                          AND\
                        """
                                + VEHICLE_WITHDRAWN
                                + """
                                ORDER BY b.start_at ASC, b.id ASC
                                LIMIT 200
                                """)
                .params(
                        Timestamp.from(now),
                        afterStart == null ? null : Timestamp.from(afterStart),
                        afterStart == null ? null : Timestamp.from(afterStart),
                        afterId)
                .query((rs, rowNum) ->
                        new ReassignableBooking(
                                rs.getObject("id", UUID.class),
                                rs.getObject("organization_id", UUID.class),
                                rs.getTimestamp("start_at").toInstant()))
                .list();
    }

    @Override
    @Transactional(readOnly = true)
    public Set<UUID> withdrawnBookingIds(
            UUID organizationId, String subject, Collection<UUID> bookingIds) {
        if (bookingIds.isEmpty()) {
            return Set.of();
        }
        return new HashSet<>(
                jdbc.sql(
                                """
                                SELECT b.id
                                FROM booking b
                                LEFT JOIN vehicle v ON v.id = b.vehicle_id
                                WHERE b.organization_id = :org
                                  AND b.subject = :subject
                                  AND b.status = 'CONFIRMED'
                                  AND b.id IN (:ids)
                                  AND\
                                """
                                        + VEHICLE_WITHDRAWN)
                        .param("org", organizationId)
                        .param("subject", subject)
                        .param("ids", bookingIds)
                        .query(UUID.class)
                        .list());
    }

    public List<Instant> distinctBlockedUntilCandidates(
            UUID organizationId, UUID hubId, String type, Instant after, Instant horizon) {
        return jdbc.sql(
                        """
                        SELECT DISTINCT b.blocked_until
                        FROM booking b
                        JOIN vehicle v ON v.id = b.vehicle_id
                        WHERE b.organization_id = ?
                          AND v.current_hub_id = ?
                          AND v.type = ?
                          AND b.status IN ('CONFIRMED', 'STARTED')
                          AND b.blocked_until > ?
                          AND b.blocked_until <= ?
                          AND v.organization_id = b.organization_id
                          AND v.active = true
                          AND v.state IN ('AVAILABLE', 'RESERVED')
                          AND v.relocating_to_hub_id IS NULL
                        ORDER BY b.blocked_until ASC
                        LIMIT 20
                        """)
                .params(organizationId, hubId, type, Timestamp.from(after), Timestamp.from(horizon))
                .query((rs, rowNum) -> rs.getTimestamp("blocked_until").toInstant())
                .list();
    }

    public List<Instant> distinctQuotaEndCandidates(
            UUID organizationId, UUID departmentId, Instant after, Instant horizon) {
        return jdbc.sql(
                        """
                        SELECT DISTINCT quota_end
                        FROM booking
                        WHERE organization_id = ?
                          AND department_id = ?
                          AND status IN ('CONFIRMED', 'STARTED')
                          AND quota_end > ?
                          AND quota_end <= ?
                        ORDER BY quota_end ASC
                        LIMIT 20
                        """)
                .params(
                        organizationId,
                        departmentId,
                        Timestamp.from(after),
                        Timestamp.from(horizon))
                .query((rs, rowNum) -> rs.getTimestamp("quota_end").toInstant())
                .list();
    }
}
