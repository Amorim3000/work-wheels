package pt.ua.workwheels.reporting;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import com.jayway.jsonpath.JsonPath;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockHttpServletResponse;
import pt.ua.workwheels.booking.support.TripITSupport;
import pt.ua.workwheels.organization.api.Role;
import pt.ua.workwheels.support.OrganizationFixtures.Org;
import pt.ua.workwheels.support.TestTokens;

/**
 * WW-89 "My mobility" through the real filter chain, row-level security and the real booking,
 * billing and organization reads. Fixture (independent of the code): two employees of one
 * organization and one of another, with finished, active and overdue trips, upcoming and past
 * bookings, and ledger rows of every kind. Expected values are written from the spec, not read back
 * from the implementation.
 */
class MyMobilityIT extends TripITSupport {
    private Org other;
    private UUID otherHub2;
    private UUID logistics;
    private UUID facilities;
    private String marta;
    private String colleague;
    private String stranger;
    private Instant base;

    @BeforeEach
    void threeEmployees() {
        base = CLOCK.instant().truncatedTo(ChronoUnit.MINUTES);
        logistics = organizations.department(org.id(), "Logistics");
        facilities = organizations.department(org.id(), "Facilities");
        marta = organizations.member(org.id(), facilities, Role.EMPLOYEE);
        colleague = organizations.member(org.id(), logistics, Role.EMPLOYEE);
        other = organizations.client("Mobility other");
        otherHub2 = hubs.hub(other.id(), "Elsewhere", 50);
        stranger = organizations.member(other.id(), other.defaultDepartment(), Role.EMPLOYEE);
    }

    @AfterEach
    void removeTheOtherOrganization() {
        organizations.system(() -> {
            jdbc.sql("DELETE FROM ledger_entry WHERE organization_id=?").param(other.id()).update();
            jdbc.sql("DELETE FROM trip WHERE organization_id=?").param(other.id()).update();
            return jdbc.sql("DELETE FROM booking WHERE organization_id=?")
                    .param(other.id())
                    .update();
        });
    }

    @Test
    void anEmployeeSeesTheirActiveTripUpcomingBookingsAndWhatEachFinishedTripCost() {
        // Finished trips, newest first by actual start: plain, overtime, kept deposit and
        // overtime, capture in progress, and one billed to the department of its booking.
        UUID plain = trip(marta, logistics, "COMPLETED", base.minus(Duration.ofHours(50)), hub);
        ledger(plain, "DEPOSIT_HOLD", 1000, "SUCCEEDED");
        ledger(plain, "DEPOSIT_RELEASE", 1000, "SUCCEEDED");
        UUID late = trip(marta, logistics, "COMPLETED", base.minus(Duration.ofHours(40)), hub);
        ledger(late, "OVERTIME", 400, "PENDING");
        UUID recovered =
                trip(marta, logistics, "RECOVERED", base.minus(Duration.ofHours(30)), null);
        ledger(recovered, "OVERTIME", 400, "SUCCEEDED");
        ledger(recovered, "DEPOSIT_CAPTURE", 1000, "SUCCEEDED");
        UUID capturing =
                trip(marta, logistics, "RECOVERED", base.minus(Duration.ofHours(20)), null);
        ledger(capturing, "DEPOSIT_CAPTURE", 1000, "PENDING");
        UUID abandoned = trip(marta, logistics, "COMPLETED", base.minus(Duration.ofHours(10)), hub);
        ledger(abandoned, "DEPOSIT_CAPTURE", 1000, "CLOSED");
        // PO, W89-F-05 (20 Dec): a failed overtime payment is told apart; a failed capture
        // (terminal) kept no deposit and is not shown.
        UUID refused = trip(marta, logistics, "COMPLETED", base.minus(Duration.ofHours(60)), hub);
        ledger(refused, "OVERTIME", 400, "FAILED");
        UUID notKept = trip(marta, logistics, "RECOVERED", base.minus(Duration.ofHours(70)), null);
        ledger(notKept, "OVERTIME", 200, "SUCCEEDED");
        ledger(notKept, "DEPOSIT_CAPTURE", 1000, "FAILED");
        UUID active = activeTrip(marta, facilities, base.minus(Duration.ofMinutes(10)));
        UUID soon = upcoming(marta, base.plus(Duration.ofHours(3)), "CONFIRMED");
        UUID later = upcoming(marta, base.plus(Duration.ofHours(30)), "CONFIRMED");
        upcoming(marta, base.plus(Duration.ofHours(5)), "CANCELLED");
        // PO Q-05 (19 Dec): only bookings whose start is still in the future are upcoming.
        upcoming(marta, base.minus(Duration.ofMinutes(5)), "CONFIRMED");

        Answer page = mobility(marta);

        assertThat(page.status()).isEqualTo(200);
        assertThat(page.read("$.activeTrip.id")).isEqualTo(active.toString());
        assertThat(page.read("$.activeTrip.status")).isEqualTo("IN_PROGRESS");
        assertThat(page.read("$.activeTrip.startHubName")).isEqualTo("Campus");
        assertThat(page.read("$.activeTrip.returnBy")).isNotNull();
        assertThat(ids(page.body(), "$.upcoming[*].id"))
                .containsExactly(soon.toString(), later.toString());
        assertThat(page.read("$.upcoming[0].hubName")).isEqualTo("Campus");
        assertThat(ids(page.body(), "$.history.items[*].id"))
                .containsExactly(
                        abandoned.toString(),
                        capturing.toString(),
                        recovered.toString(),
                        late.toString(),
                        plain.toString(),
                        refused.toString(),
                        notKept.toString());
        assertThat(page.read("$.history.nextCursor")).isNull();
        // An abandoned capture and a hold with its release are "No charge".
        assertThat(charges(page, 0)).isEmpty();
        assertThat(charges(page, 4)).isEmpty();
        assertThat(charges(page, 1))
                .containsExactly("DEPOSIT_CAPTURE_IN_PROGRESS:1000:EUR:Logistics");
        assertThat(charges(page, 2))
                .containsExactly(
                        "OVERTIME_PAID:400:EUR:Logistics", "DEPOSIT_KEPT:1000:EUR:Logistics");
        assertThat(page.read("$.history.items[2].endHubName")).isNull();
        assertThat(page.read("$.history.items[2].status")).isEqualTo("RECOVERED");
        // A pending overtime is still the department's charge; the booking's department is
        // named, not Marta's current one (Facilities).
        assertThat(charges(page, 3)).containsExactly("OVERTIME_PROCESSING:400:EUR:Logistics");
        assertThat(charges(page, 5)).containsExactly("OVERTIME_FAILED:400:EUR:Logistics");
        assertThat(charges(page, 6)).containsExactly("OVERTIME_PAID:200:EUR:Logistics");
        assertThat(page.read("$.history.items[3].startHubName")).isEqualTo("Campus");
        assertThat(page.read("$.history.items[3].endHubName")).isEqualTo("Campus");
    }

    @Test
    void anOverdueTripStaysTheActiveTrip() {
        UUID overdue = trip(marta, logistics, "OVERDUE", base.minus(Duration.ofHours(2)), null);

        Answer page = mobility(marta);

        assertThat(page.read("$.activeTrip.id")).isEqualTo(overdue.toString());
        assertThat(page.read("$.activeTrip.status")).isEqualTo("OVERDUE");
        assertThat(ids(page.body(), "$.history.items[*].id")).isEmpty();
    }

    @Test
    void nobodyElsesTripsOrBookingsEverAppear() {
        UUID mine = trip(marta, logistics, "COMPLETED", base.minus(Duration.ofHours(5)), hub);
        UUID theirs = trip(colleague, logistics, "COMPLETED", base.minus(Duration.ofHours(4)), hub);
        ledger(theirs, "OVERTIME", 600, "SUCCEEDED");
        upcoming(colleague, base.plus(Duration.ofHours(2)), "CONFIRMED");
        activeTrip(colleague, logistics, base.minus(Duration.ofMinutes(5)));
        UUID foreign = foreignTrip(base.minus(Duration.ofHours(3)));

        Answer page = mobility(marta);
        Answer empty = mobility(stranger);

        assertThat(ids(page.body(), "$.history.items[*].id")).containsExactly(mine.toString());
        assertThat(page.read("$.activeTrip")).isNull();
        assertThat(ids(page.body(), "$.upcoming[*].id")).isEmpty();
        assertThat(page.body()).doesNotContain(theirs.toString(), foreign.toString());
        assertThat(ids(empty.body(), "$.history.items[*].id")).containsExactly(foreign.toString());
        assertThat(empty.body()).doesNotContain(mine.toString(), theirs.toString());
    }

    @Test
    void walkingEveryPageReturnsEachFinishedTripOnceNewestFirstEvenWhenOneEndsInBetween() {
        // PostgreSQL orders uuid by its bytes, as their lower-case text does; UUID#compareTo does
        // not.
        record Made(Instant start, UUID id) {}
        List<Made> made = new ArrayList<>();
        for (int i = 0; i < 45; i++) {
            // Pairs share an actual start, so the trip id breaks the tie.
            Instant start = base.minus(Duration.ofHours(100 - (i / 2)));
            made.add(new Made(start, trip(marta, logistics, "COMPLETED", start, hub)));
        }
        List<String> expected =
                made.stream()
                        .sorted(
                                java.util.Comparator.comparing(Made::start)
                                        .thenComparing(m -> m.id().toString())
                                        .reversed())
                        .map(m -> m.id().toString())
                        .toList();
        UUID running = activeTrip(marta, logistics, base.minus(Duration.ofMinutes(3)));

        Answer first = mobility(marta);
        List<String> seen = new ArrayList<>(ids(first.body(), "$.history.items[*].id"));
        String cursor = first.read("$.history.nextCursor");
        // The running trip ends between pages: it started after every listed trip, so it goes to
        // the top of a fresh first page and never into the pages being walked (FR-003a).
        organizations.system(() ->
                jdbc.sql(
                                "UPDATE trip SET status='COMPLETED', actual_end=?, end_hub_id=? WHERE id=?")
                        .params(Timestamp.from(base), hub, running)
                        .update());
        int pages = 1;
        while (cursor != null) {
            Answer next = history(marta, cursor);
            assertThat(next.status()).isEqualTo(200);
            seen.addAll(ids(next.body(), "$.items[*].id"));
            cursor = next.read("$.nextCursor");
            pages++;
        }

        assertThat(ids(first.body(), "$.history.items[*].id")).hasSize(20);
        assertThat(pages).isEqualTo(3);
        assertThat(seen).containsExactlyElementsOf(expected);
        assertThat(ids(mobility(marta).body(), "$.history.items[*].id").get(0))
                .isEqualTo(running.toString());
    }

    @Test
    void aCursorOfAnotherAccountOrAlteredIsRefusedWithoutData() {
        for (int i = 0; i < 21; i++)
            trip(marta, logistics, "COMPLETED", base.minus(Duration.ofHours(30 + i)), hub);
        String cursor = mobility(marta).read("$.history.nextCursor");
        // Change the payload's first character (all six bits count; a signature's last character
        // only carries padding bits).
        char first = cursor.charAt(0);
        String altered = (first == 'A' ? 'B' : 'A') + cursor.substring(1);

        assertThat(history(marta, cursor).status()).isEqualTo(200);
        for (Answer refused :
                List.of(
                        history(colleague, cursor),
                        history(stranger, cursor),
                        history(marta, altered),
                        history(marta, "not-a-cursor"),
                        send(get("/api/v1/me/trips"), marta))) {
            assertThat(refused.status()).isEqualTo(400);
            assertThat(refused.code()).isEqualTo("INVALID_CURSOR");
            assertThat(refused.body()).doesNotContain("\"items\"");
        }
    }

    @Test
    void onlyAnEmployeeMayReadIt() throws Exception {
        String manager = organizations.member(org.id(), logistics, Role.CLIENT_MANAGER);

        MockHttpServletResponse anonymous =
                mvc.perform(get("/api/v1/me/mobility")).andReturn().getResponse();
        MockHttpServletResponse asManager =
                mvc.perform(
                                get("/api/v1/me/mobility")
                                        .header(
                                                HttpHeaders.AUTHORIZATION,
                                                "Bearer "
                                                        + TestTokens.token(
                                                                manager,
                                                                "work-wheels-client-manager")))
                        .andReturn()
                        .getResponse();

        assertThat(anonymous.getStatus()).isEqualTo(401);
        assertThat(asManager.getStatus()).isEqualTo(403);
    }

    private Answer mobility(String subject) {
        return send(get("/api/v1/me/mobility"), subject);
    }

    private Answer history(String subject, String cursor) {
        return send(get("/api/v1/me/trips").param("cursor", cursor), subject);
    }

    private static List<String> ids(String body, String path) {
        List<Object> values = JsonPath.read(body, path);
        return values.stream().map(String::valueOf).toList();
    }

    private List<String> charges(Answer page, int item) {
        List<Map<String, Object>> lines =
                JsonPath.read(page.body(), "$.history.items[" + item + "].charges");
        return lines.stream()
                .map(l ->
                        l.get("kind")
                                + ":"
                                + l.get("amountCents")
                                + ":"
                                + l.get("currency")
                                + ":"
                                + l.get("departmentName"))
                .toList();
    }

    /** A finished or overdue trip of a 30-minute booking of its own, on a vehicle of its own. */
    private UUID trip(String subject, UUID department, String status, Instant start, UUID endHub) {
        UUID vehicle = hubs.vehicle(org.id(), "AVAILABLE", true, hub);
        UUID booking = bookingRow(org.id(), department, subject, hub, vehicle, start, "STARTED");
        UUID id = UUID.randomUUID();
        boolean finished = !status.equals("OVERDUE");
        organizations.system(() ->
                jdbc.sql(
                                "INSERT INTO trip (id, organization_id, booking_id, subject, department_id, vehicle_id,"
                                        + " status, start_requested_at, actual_start, planned_end, actual_end, start_hub_id,"
                                        + " end_hub_id, version) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 0)")
                        .params(
                                id,
                                org.id(),
                                booking,
                                subject,
                                department,
                                vehicle,
                                status,
                                Timestamp.from(start),
                                Timestamp.from(start),
                                Timestamp.from(start.plus(Duration.ofMinutes(30))),
                                finished
                                        ? Timestamp.from(start.plus(Duration.ofMinutes(25)))
                                        : null,
                                hub,
                                endHub)
                        .update());
        return id;
    }

    private UUID activeTrip(String subject, UUID department, Instant start) {
        UUID vehicle = hubs.vehicle(org.id(), "IN_USE", true, null);
        UUID booking = bookingRow(org.id(), department, subject, hub, vehicle, start, "STARTED");
        UUID id = UUID.randomUUID();
        organizations.system(() ->
                jdbc.sql(
                                "INSERT INTO trip (id, organization_id, booking_id, subject, department_id, vehicle_id,"
                                        + " status, start_requested_at, actual_start, planned_end, start_hub_id, version)"
                                        + " VALUES (?, ?, ?, ?, ?, ?, 'IN_PROGRESS', ?, ?, ?, ?, 0)")
                        .params(
                                id,
                                org.id(),
                                booking,
                                subject,
                                department,
                                vehicle,
                                Timestamp.from(start),
                                Timestamp.from(start),
                                Timestamp.from(start.plus(Duration.ofMinutes(30))),
                                hub)
                        .update());
        return id;
    }

    private UUID foreignTrip(Instant start) {
        UUID vehicle = hubs.vehicle(other.id(), "AVAILABLE", true, otherHub2);
        UUID booking =
                bookingRow(
                        other.id(),
                        other.defaultDepartment(),
                        stranger,
                        otherHub2,
                        vehicle,
                        start,
                        "STARTED");
        UUID id = UUID.randomUUID();
        organizations.system(() ->
                jdbc.sql(
                                "INSERT INTO trip (id, organization_id, booking_id, subject, department_id, vehicle_id,"
                                        + " status, start_requested_at, actual_start, planned_end, actual_end, start_hub_id,"
                                        + " end_hub_id, version) VALUES (?, ?, ?, ?, ?, ?, 'COMPLETED', ?, ?, ?, ?, ?, ?, 0)")
                        .params(
                                id,
                                other.id(),
                                booking,
                                stranger,
                                other.defaultDepartment(),
                                vehicle,
                                Timestamp.from(start),
                                Timestamp.from(start),
                                Timestamp.from(start.plus(Duration.ofMinutes(30))),
                                Timestamp.from(start.plus(Duration.ofMinutes(20))),
                                otherHub2,
                                otherHub2)
                        .update());
        return id;
    }

    private UUID upcoming(String subject, Instant start, String status) {
        UUID vehicle = hubs.vehicle(org.id(), "AVAILABLE", true, hub);
        return bookingRow(org.id(), logistics, subject, hub, vehicle, start, status);
    }

    private UUID bookingRow(
            UUID organization,
            UUID department,
            String subject,
            UUID atHub,
            UUID vehicle,
            Instant start,
            String status) {
        UUID id = UUID.randomUUID();
        Instant end = start.plus(Duration.ofMinutes(30));
        organizations.system(() ->
                jdbc.sql(
                                "INSERT INTO booking (id, organization_id, department_id, subject, hub_id, vehicle_id,"
                                        + " vehicle_type, status, cancel_reason, start_at, end_at, quota_end, blocked_until,"
                                        + " no_show_deadline, rules_version, max_duration_min, min_battery_pct, no_show_min,"
                                        + " deposit_cents, deposit_currency, status_changed_at)"
                                        + " VALUES (?, ?, ?, ?, ?, ?, 'ELECTRIC_BIKE', ?, ?, ?, ?, ?, ?, ?, 0, 120, 20, 15,"
                                        + " 1000, 'EUR', ?)")
                        .params(
                                id,
                                organization,
                                department,
                                subject,
                                atHub,
                                vehicle,
                                status,
                                status.equals("CANCELLED") ? "USER" : null,
                                Timestamp.from(start),
                                Timestamp.from(end),
                                Timestamp.from(end),
                                Timestamp.from(end.plus(Duration.ofMinutes(10))),
                                Timestamp.from(start.plus(Duration.ofMinutes(15))),
                                status.equals("CONFIRMED") ? null : Timestamp.from(start))
                        .update());
        return id;
    }

    private void ledger(UUID trip, String kind, long cents, String status) {
        organizations.system(() ->
                jdbc.sql(
                                "INSERT INTO ledger_entry (id, organization_id, department_id, trip_id, kind,"
                                        + " idempotency_key, amount_cents, currency, payment_method_ref, status, provider_ref)"
                                        + " SELECT ?, organization_id, department_id, id, ?, ?, ?, 'EUR', 'pm_card_visa', ?, ?"
                                        + " FROM trip WHERE id=?")
                        .params(
                                UUID.randomUUID(),
                                kind,
                                "trip:" + trip + ":" + kind,
                                cents,
                                status,
                                status.equals("SUCCEEDED") ? "pi_test_" + kind : null,
                                trip)
                        .update());
    }
}
