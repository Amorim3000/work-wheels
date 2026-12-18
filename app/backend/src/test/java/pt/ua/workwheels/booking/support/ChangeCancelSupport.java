package pt.ua.workwheels.booking.support;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.http.MediaType;

/**
 * WW-31 fixtures over the trip support: turnaround 10 minutes (as the test design), bookings of a
 * chosen length far enough ahead to be changed, and the two new routes.
 */
public abstract class ChangeCancelSupport extends TripITSupport {
    /** Tomorrow at a whole hour: "14:00" in the design. */
    protected Instant slot;

    @BeforeEach
    void tenMinuteTurnaround() {
        slot = CLOCK.instant().truncatedTo(ChronoUnit.HOURS).plus(Duration.ofHours(26));
        organizations.system(() ->
                jdbc.sql("UPDATE use_rules SET turnaround_minutes=10 WHERE organization_id=?")
                        .param(org.id())
                        .update());
    }

    protected Instant at(int minutesAfterSlot) {
        return slot.plus(Duration.ofMinutes(minutesAfterSlot));
    }

    protected UUID reserve(String subject, UUID bookedVehicle, Instant start, int minutes) {
        return reserve(subject, org.defaultDepartment(), bookedVehicle, start, minutes);
    }

    protected UUID reserve(
            String subject, UUID department, UUID bookedVehicle, Instant start, int minutes) {
        UUID id = UUID.randomUUID();
        Instant end = start.plus(Duration.ofMinutes(minutes));
        Instant deadline = start.plus(Duration.ofMinutes(Math.min(15, minutes)));
        organizations.system(() ->
                jdbc.sql(
                                "INSERT INTO booking (id, organization_id, department_id, subject, hub_id, vehicle_id, vehicle_type, status, start_at, end_at, quota_end, blocked_until, no_show_deadline, rules_version, max_duration_min, min_battery_pct, no_show_min, deposit_cents, deposit_currency) VALUES (?, ?, ?, ?, ?, ?, 'ELECTRIC_BIKE', 'CONFIRMED', ?, ?, ?, ?, ?, 0, 120, 20, 15, 2500, 'EUR')")
                        .params(
                                id,
                                org.id(),
                                department,
                                subject,
                                hub,
                                bookedVehicle,
                                Timestamp.from(start),
                                Timestamp.from(end),
                                Timestamp.from(end),
                                Timestamp.from(end.plus(Duration.ofMinutes(10))),
                                Timestamp.from(deadline))
                        .update());
        return id;
    }

    protected Answer change(UUID booking, String subject, String json) {
        return send(
                patch("/api/v1/bookings/{id}", booking)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json),
                subject);
    }

    protected Answer change(UUID booking, String subject, Instant start, Integer minutes) {
        String s = start == null ? null : "\"start\":\"" + start + "\"";
        String d = minutes == null ? null : "\"durationMinutes\":" + minutes;
        return change(booking, subject, "{" + (s == null ? d : d == null ? s : s + "," + d) + "}");
    }

    protected Answer cancel(UUID booking, String subject) {
        return send(post("/api/v1/bookings/{id}/cancel", booking), subject);
    }

    protected Answer create(String subject, Instant start, int minutes) {
        return send(
                post("/api/v1/bookings")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(
                                "{\"hubId\":\""
                                        + hub
                                        + "\",\"type\":\"ELECTRIC_BIKE\",\"start\":\""
                                        + start
                                        + "\",\"durationMinutes\":"
                                        + minutes
                                        + "}"),
                subject);
    }

    protected void quota(int quota) {
        organizations.system(() ->
                jdbc.sql("UPDATE department SET quota=? WHERE id=?")
                        .params(quota, org.defaultDepartment())
                        .update());
    }

    protected Map<String, Object> row(UUID booking) {
        return rows("SELECT * FROM booking WHERE id=?", booking).getFirst();
    }

    protected Instant startOf(UUID booking) {
        return ((Timestamp) row(booking).get("start_at")).toInstant();
    }

    protected long minutesOf(UUID booking) {
        Map<String, Object> row = row(booking);
        return Duration.between(
                        ((Timestamp) row.get("start_at")).toInstant(),
                        ((Timestamp) row.get("end_at")).toInstant())
                .toMinutes();
    }

    protected UUID vehicleOf(UUID booking) {
        return (UUID) row(booking).get("vehicle_id");
    }

    protected void refusedUnchanged(
            UUID booking, Map<String, Object> before, Answer answer, int status, String code) {
        assertThat(answer.status()).as(answer.body()).isEqualTo(status);
        assertThat(answer.code()).as(answer.body()).isEqualTo(code);
        assertThat(row(booking)).isEqualTo(before);
    }

    /** Invariants I1: no two active bookings of this organization overlap on a vehicle. */
    protected void noOverlap() {
        List<Map<String, Object>> overlaps =
                rows(
                        "SELECT a.id FROM booking a JOIN booking b ON a.vehicle_id=b.vehicle_id AND a.id<b.id AND tstzrange(a.start_at,a.blocked_until) && tstzrange(b.start_at,b.blocked_until) WHERE a.organization_id=? AND a.status IN ('CONFIRMED','STARTED') AND b.status IN ('CONFIRMED','STARTED')",
                        org.id());
        assertThat(overlaps).isEmpty();
    }
}
