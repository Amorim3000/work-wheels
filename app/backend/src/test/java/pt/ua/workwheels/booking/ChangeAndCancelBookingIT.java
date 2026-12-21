package pt.ua.workwheels.booking;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.willAnswer;
import static org.mockito.BDDMockito.willThrow;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.oidcLogin;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.core.oidc.OidcIdToken;
import org.springframework.security.oauth2.core.oidc.user.DefaultOidcUser;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.IllegalTransactionStateException;
import pt.ua.workwheels.billing.api.Deposits;
import pt.ua.workwheels.booking.support.ChangeCancelSupport;
import pt.ua.workwheels.organization.api.MembershipService;
import pt.ua.workwheels.organization.api.PersonBookingsPort;
import pt.ua.workwheels.organization.api.Role;
import pt.ua.workwheels.support.FleetTestConfiguration;
import pt.ua.workwheels.support.StripeStub.Fault;
import pt.ua.workwheels.support.StripeStub.Operation;
import pt.ua.workwheels.support.TestTokens;

/** WW-31 acceptance criteria over HTTP and PostgreSQL; oracles of the independent test design. */
@org.junit.jupiter.api.Tag("REQ_WW-31")
class ChangeAndCancelBookingIT extends ChangeCancelSupport {
    @Autowired private PersonBookingsPort port;
    @Autowired private ClientRegistrationRepository registrations;
    @MockitoSpyBean private Deposits releases;
    @MockitoSpyBean private MembershipService memberships;

    // ------------------------------------------------------------------ AC1 free cancellation

    @Test
    void cancellingFreesTheVehicleAndTheQuotaAndChargesNothing() {
        quota(1);
        String colleague = employee();
        UUID booking = reserve(employee, vehicle, at(0), 60);
        assertThat(create(colleague, at(0), 60).code()).isEqualTo("QUOTA_EXCEEDED");

        Answer cancelled = cancel(booking, employee);

        assertThat(cancelled.status()).as(cancelled.body()).isEqualTo(200);
        assertThat(cancelled.read("$.status")).isEqualTo("CANCELLED");
        assertThat(cancelled.read("$.cancelReason")).isEqualTo("USER");
        assertThat(cancelled.read("$.cancelledAt")).isNotNull();
        assertThat(ledger(booking)).isEmpty();
        assertThat(create(colleague, at(0), 60).status()).isEqualTo(201);
        Answer read = send(get("/api/v1/bookings/{id}", booking), employee);
        assertThat(read.read("$.status")).isEqualTo("CANCELLED");
        assertThat(read.read("$.start")).isEqualTo(at(0).toString());
    }

    @Test
    void theBufferOfACancelledBookingNoLongerBlocks() {
        String colleague = employee();
        UUID booking = reserve(employee, vehicle, at(0), 60);
        cancel(booking, employee);

        assertThat(create(colleague, at(-60), 70).status()).isEqualTo(201);
        assertThat(create(colleague, at(30), 30).status()).isEqualTo(201);
    }

    @Test
    void cancellingOneBookingReleasesOnlyThatOne() {
        String colleague = employee();
        UUID other = vehicleAtHub(80);
        UUID mine = reserve(employee, vehicle, at(0), 60);
        UUID theirs = reserve(colleague, other, at(0), 60);
        Map<String, Object> before = row(theirs);

        cancel(mine, employee);

        assertThat(row(theirs)).isEqualTo(before);
    }

    @ParameterizedTest
    @CsvSource({"43140", "60", "1", "0", "-5"})
    void cancelIsAcceptedUntilTheTripStarts(int minutesBeforeStart) {
        Instant start = CLOCK.instant().plus(Duration.ofMinutes(minutesBeforeStart));
        UUID booking = reserve(employee, vehicle, start, 30);
        if (minutesBeforeStart <= 0) bookingClock.runOnce();

        assertThat(cancel(booking, employee).status()).isEqualTo(200);
        assertThat(vehicleState(vehicle)).isEqualTo("AVAILABLE");
        assertThat(ledger(booking)).isEmpty();
    }

    @Test
    void cancellingAnOpenWindowReleasesItsOwnReservation() {
        UUID booking = reserve(employee, vehicle, CLOCK.instant().minusSeconds(60), 30);
        bookingClock.runOnce();
        assertThat(vehicleState(vehicle)).isEqualTo("RESERVED");

        cancel(booking, employee);

        assertThat(vehicleState(vehicle)).isEqualTo("AVAILABLE");
    }

    @Test
    void cancellingALaterBookingKeepsTheReservationOfAColleague() {
        String colleague = employee();
        reserve(colleague, vehicle, CLOCK.instant().minusSeconds(60), 30);
        UUID later = reserve(employee, vehicle, at(0), 60);
        bookingClock.runOnce();

        cancel(later, employee);

        assertThat(vehicleState(vehicle)).isEqualTo("RESERVED");
    }

    @ParameterizedTest
    @ValueSource(strings = {"MAINTENANCE", "RETIRED"})
    void cancelNeverFailsBecauseOfTheVehicle(String state) {
        UUID booking = reserve(employee, vehicle, at(0), 60);
        organizations.system(() ->
                jdbc.sql("UPDATE vehicle SET state=?, active=false WHERE id=?")
                        .params(state, vehicle)
                        .update());

        assertThat(cancel(booking, employee).status()).isEqualTo(200);
        assertThat(vehicleState(vehicle)).isEqualTo(state);
    }

    // ------------------------------------------------------------------ AC2 atomic change

    @ParameterizedTest
    @CsvSource({"60,60", "0,90", "0,30", "60,90"})
    void aValidNewStartOrDurationIsSaved(int startOffset, int minutes) {
        quota(1);
        UUID booking = reserve(employee, vehicle, at(0), 60);
        Map<String, Object> before = row(booking);

        Answer changed = change(booking, employee, at(startOffset), minutes);

        assertThat(changed.status()).as(changed.body()).isEqualTo(200);
        assertThat(changed.read("$.version")).isEqualTo("1");
        assertThat(startOf(booking)).isEqualTo(at(startOffset));
        assertThat(minutesOf(booking)).isEqualTo(minutes);
        assertThat(row(booking))
                .containsEntry("subject", before.get("subject"))
                .containsEntry("department_id", before.get("department_id"))
                .containsEntry("vehicle_id", vehicle);
        assertThat(changed.body()).doesNotContain("VEHICLE_CHANGED");
    }

    @Test
    void onlyTheNamedFieldChanges() {
        UUID booking = reserve(employee, vehicle, at(0), 60);

        change(booking, employee, at(120), null);
        assertThat(minutesOf(booking)).isEqualTo(60);
        change(booking, employee, null, 45);
        assertThat(startOf(booking)).isEqualTo(at(120));
        assertThat(minutesOf(booking)).isEqualTo(45);
    }

    @Test
    void theOwnOldIntervalNeverConflicts() {
        quota(1);
        UUID booking = reserve(employee, vehicle, at(0), 60);

        assertThat(change(booking, employee, at(10), 60).status()).isEqualTo(200);
        assertThat(vehicleOf(booking)).isEqualTo(vehicle);
    }

    @Test
    void theDepartmentStaysTheOneOfTheBooking() {
        UUID other = organizations.department(org.id(), "Ops");
        organizations.system(
                () -> jdbc.sql("UPDATE department SET quota=1 WHERE id=?").param(other).update());
        quota(1);
        UUID booking = reserve(employee, vehicle, at(0), 60);
        organizations.system(() ->
                jdbc.sql("UPDATE membership SET department_id=? WHERE subject=?")
                        .params(other, employee)
                        .update());
        String inOps = organizations.member(org.id(), other, Role.EMPLOYEE);
        reserve(inOps, other, vehicleAtHub(80), at(120), 60);

        Answer changed = change(booking, employee, at(120), null);

        assertThat(changed.status()).as(changed.body()).isEqualTo(200);
        assertThat(row(booking)).containsEntry("department_id", org.defaultDepartment());
    }

    @Test
    void aCancelledBookingOfSomeoneElseDoesNotBlock() {
        String colleague = employee();
        cancel(reserve(colleague, vehicle, at(120), 60), colleague);
        UUID booking = reserve(employee, vehicle, at(0), 60);

        assertThat(change(booking, employee, at(120), null).status()).isEqualTo(200);
    }

    @ParameterizedTest
    @CsvSource({"69,409", "70,200", "30,409", "-60,409"})
    void theBufferAfterAnotherBookingIsKept(int newStart, int status) {
        hubs.vehicle(org.id(), "AVAILABLE", true, otherHub);
        reserve(employee(), vehicle, at(0), 60);
        UUID booking = reserve(employee, vehicle, at(300), 60);
        Map<String, Object> before = row(booking);

        Answer answer = change(booking, employee, at(newStart), 60);

        assertThat(answer.status()).as(answer.body()).isEqualTo(status);
        if (status == 409) refusedUnchanged(booking, before, answer, 409, "OVERLAP");
    }

    @ParameterizedTest
    @CsvSource({"110,200", "111,409"})
    void theBufferBeforeTheNextBookingIsKept(int minutes, int status) {
        reserve(employee(), vehicle, at(120), 60);
        UUID booking = reserve(employee, vehicle, at(300), 60);

        assertThat(change(booking, employee, at(0), minutes).status()).isEqualTo(status);
    }

    @ParameterizedTest
    @CsvSource({"30,409", "0,409", "-15,409", "60,200", "-30,200"})
    void theQuotaCountsSimultaneousBookingsOnly(int newStart, int status) {
        quota(2);
        String colleague = employee();
        reserve(colleague, vehicleAtHub(80), at(0), 60);
        reserve(colleague, vehicleAtHub(80), at(0), 60);
        UUID booking = reserve(employee, vehicle, at(240), 30);
        Map<String, Object> before = row(booking);

        Answer answer = change(booking, employee, at(newStart), 30);

        assertThat(answer.status()).as(answer.body()).isEqualTo(status);
        if (status == 409) refusedUnchanged(booking, before, answer, 409, "QUOTA_EXCEEDED");
    }

    @Test
    void theBufferDoesNotCountForTheQuota() {
        quota(1);
        reserve(employee(), vehicleAtHub(80), at(-300), 60);
        UUID booking = reserve(employee, vehicle, at(0), 60);

        assertThat(change(booking, employee, at(-240), 60).status()).isEqualTo(200);
    }

    @Test
    void extendingIntoAFullSlotIsRefused() {
        quota(1);
        reserve(employee(), vehicleAtHub(80), at(60), 60);
        UUID booking = reserve(employee, vehicle, at(0), 60);
        Map<String, Object> before = row(booking);

        refusedUnchanged(
                booking, before, change(booking, employee, null, 90), 409, "QUOTA_EXCEEDED");
    }

    @Test
    void shorteningInsideTheOldIntervalSkipsALoweredQuota() {
        quota(2);
        reserve(employee(), vehicleAtHub(80), at(0), 60);
        UUID booking = reserve(employee, vehicle, at(0), 60);
        quota(1);

        assertThat(change(booking, employee, null, 30).status()).isEqualTo(200);
        assertThat(change(booking, employee, at(15), 15).status()).isEqualTo(200);
        // Moving outside the old interval is a new admission again.
        assertThat(change(booking, employee, at(20), 30).code()).isEqualTo("QUOTA_EXCEEDED");
    }

    @ParameterizedTest
    @CsvSource({"120,200", "121,422", "1,200"})
    void theMaximumDurationApplies(int minutes, int status) {
        UUID booking = reserve(employee, vehicle, at(0), 60);
        Map<String, Object> before = row(booking);

        Answer answer = change(booking, employee, null, minutes);

        assertThat(answer.status()).as(answer.body()).isEqualTo(status);
        if (status == 422) refusedUnchanged(booking, before, answer, 422, "MAX_DURATION");
    }

    @Test
    void aLoweredMaximumBlocksChangesButNotCancel() {
        UUID booking = reserve(employee, vehicle, at(0), 120);
        organizations.system(() ->
                jdbc.sql("UPDATE use_rules SET max_duration_minutes=60 WHERE organization_id=?")
                        .param(org.id())
                        .update());
        Map<String, Object> before = row(booking);

        refusedUnchanged(
                booking, before, change(booking, employee, at(60), 90), 422, "MAX_DURATION");
        refusedUnchanged(
                booking, before, change(booking, employee, at(60), null), 422, "MAX_DURATION");
        assertThat(change(booking, employee, at(0), 120).status()).as("same values").isEqualTo(200);
        assertThat(cancel(booking, employee).status()).isEqualTo(200);
    }

    @Test
    void theHorizonIsThirtyDays() {
        CLOCK.set(CLOCK.instant().truncatedTo(java.time.temporal.ChronoUnit.SECONDS));
        UUID booking = reserve(employee, vehicle, at(0), 60);
        Instant horizon = CLOCK.instant().plus(Duration.ofDays(30));

        assertThat(change(booking, employee, horizon.plusSeconds(1), null).code())
                .isEqualTo("VALIDATION_FAILED");
        assertThat(change(booking, employee, horizon, null).status()).isEqualTo(200);
    }

    @ParameterizedTest
    @CsvSource(
            delimiter = '|',
            value = {
                "{} | durationMinutes",
                "{\"durationMinutes\":0} | durationMinutes",
                "{\"durationMinutes\":-15} | durationMinutes",
                "{\"durationMinutes\":30.5} | durationMinutes",
                "{\"start\":\"2020-01-01T10:00:00Z\"} | start",
                "{\"start\":\"not-a-date\"} | start",
                "{\"start\":\"2030-12-15T14:00:00\"} | start",
                "{\"start\":\"now\"} | start"
            })
    void invalidRequestsNameTheirFieldAndChangeNothing(String body, String field) {
        UUID booking = reserve(employee, vehicle, at(0), 60);
        Map<String, Object> before = row(booking);

        Answer answer = change(booking, employee, body);

        refusedUnchanged(booking, before, answer, 422, "VALIDATION_FAILED");
        assertThat(answer.body()).contains("\"field\":\"" + field + "\"");
    }

    @Test
    void otherFieldsInTheBodyAreNeverApplied() {
        UUID booking = reserve(employee, vehicle, at(0), 60);

        Answer answer =
                change(
                        booking,
                        employee,
                        "{\"durationMinutes\":45,\"hubId\":\""
                                + otherHub
                                + "\",\"status\":\"STARTED\",\"subject\":\"x\",\"departmentId\":\""
                                + UUID.randomUUID()
                                + "\"}");

        assertThat(answer.status()).isEqualTo(200);
        assertThat(row(booking))
                .containsEntry("hub_id", hub)
                .containsEntry("subject", employee)
                .containsEntry("status", "CONFIRMED")
                .containsEntry("department_id", org.defaultDepartment());
    }

    @Test
    void anOffsetKeepsTheRealInstant() {
        UUID booking = reserve(employee, vehicle, at(0), 60);

        change(
                booking,
                employee,
                "{\"start\":\"" + at(180).atOffset(java.time.ZoneOffset.ofHours(2)) + "\"}");

        assertThat(startOf(booking)).isEqualTo(at(180));
    }

    @Test
    void anEquivalentVehicleTakesOverWhenTheCurrentOneIsTaken() {
        UUID spare = vehicleAtHub(80);
        reserve(employee(), vehicle, at(120), 60);
        UUID booking = reserve(employee, vehicle, at(0), 60);

        Answer changed = change(booking, employee, at(120), null);

        assertThat(changed.status()).as(changed.body()).isEqualTo(200);
        assertThat(changed.body()).contains("VEHICLE_CHANGED");
        assertThat(vehicleOf(booking)).isEqualTo(spare);
        assertThat(changed.read("$.vehicle.id")).isEqualTo(spare.toString());
        noOverlap();
    }

    @Test
    void theCurrentVehicleIsKeptEvenWhenAnotherRanksHigher() {
        vehicleAtHub(100);
        battery(vehicle, 30);
        UUID booking = reserve(employee, vehicle, at(0), 60);

        change(booking, employee, at(60), null);

        assertThat(vehicleOf(booking)).isEqualTo(vehicle);
    }

    @Test
    void whenNoVehicleFitsTheOldOneIsStillHeld() {
        hubs.vehicle(org.id(), "AVAILABLE", true, otherHub);
        UUID spare = vehicleAtHub(80);
        reserve(employee(), vehicle, at(120), 60);
        reserve(employee(), spare, at(120), 60);
        UUID booking = reserve(employee, vehicle, at(0), 60);
        Map<String, Object> before = row(booking);

        refusedUnchanged(booking, before, change(booking, employee, at(120), null), 409, "OVERLAP");
    }

    @Test
    void anotherHubTypeOrOrganizationNeverReplacesTheVehicle() {
        hubs.vehicle(org.id(), "AVAILABLE", true, otherHub);
        var outside = organizations.client("Other");
        hubs.vehicle(outside.id(), "AVAILABLE", true, hubs.hub(outside.id(), "Far", 10));
        reserve(employee(), vehicle, at(120), 60);
        UUID booking = reserve(employee, vehicle, at(0), 60);

        assertThat(change(booking, employee, at(120), null).code()).isEqualTo("OVERLAP");
        assertThat(vehicleOf(booking)).isEqualTo(vehicle);
    }

    @Test
    void aVehicleOutOfServiceIsReplacedOrTheChangeRefused() {
        UUID booking = reserve(employee, vehicle, at(0), 60);
        organizations.system(() ->
                jdbc.sql("UPDATE vehicle SET state='MAINTENANCE' WHERE id=?")
                        .param(vehicle)
                        .update());
        assertThat(change(booking, employee, at(60), null).code()).isEqualTo("VEHICLE_UNAVAILABLE");

        UUID spare = vehicleAtHub(80);
        assertThat(change(booking, employee, at(60), null).status()).isEqualTo(200);
        assertThat(vehicleOf(booking)).isEqualTo(spare);
    }

    @Test
    void cancelledReleasedAndOpenWindowBookingsCannotBeChanged() {
        UUID cancelled = reserve(employee, vehicle, at(0), 60);
        cancel(cancelled, employee);
        Map<String, Object> before = row(cancelled);
        refusedUnchanged(
                cancelled, before, change(cancelled, employee, null, 30), 409, "BOOKING_CANCELLED");

        UUID open = reserve(employee, vehicleAtHub(80), CLOCK.instant().minusSeconds(60), 30);
        before = row(open);
        refusedUnchanged(
                open, before, change(open, employee, null, 90), 409, "BOOKING_WINDOW_OPEN");

        CLOCK.advance(Duration.ofMinutes(20));
        bookingClock.runOnce();
        assertThat(bookingStatus(open)).isEqualTo("RELEASED");
        before = row(open);
        refusedUnchanged(open, before, change(open, employee, null, 30), 409, "BOOKING_RELEASED");
        refusedUnchanged(open, before, cancel(open, employee), 409, "BOOKING_RELEASED");
    }

    @Test
    void repeatingAChangeWritesNothingAndAStaleVersionIsRefused() {
        UUID booking = reserve(employee, vehicle, at(0), 60);
        change(booking, employee, at(60), null);
        Map<String, Object> once = row(booking);

        assertThat(change(booking, employee, at(60), null).status()).isEqualTo(200);
        assertThat(row(booking)).isEqualTo(once);
        refusedUnchanged(
                booking,
                once,
                change(booking, employee, "{\"durationMinutes\":30,\"version\":0}"),
                409,
                "BOOKING_VERSION_CONFLICT");
        assertThat(change(booking, employee, "{\"durationMinutes\":30,\"version\":1}").status())
                .isEqualTo(200);
    }

    @Test
    void aSuccessfulChangeTakesTheCurrentRulesAndMovesTheNoShowDeadline() {
        UUID booking = reserve(employee, vehicle, at(0), 60);
        organizations.system(() ->
                jdbc.sql(
                                "UPDATE use_rules SET turnaround_minutes=20, no_show_minutes=30, version=7 WHERE organization_id=?")
                        .param(org.id())
                        .update());

        change(booking, employee, at(120), 10);

        Map<String, Object> row = row(booking);
        assertThat(((Timestamp) row.get("blocked_until")).toInstant()).isEqualTo(at(150));
        assertThat(((Timestamp) row.get("no_show_deadline")).toInstant())
                .as("min(start + noShow, end)")
                .isEqualTo(at(130));
        assertThat(row).containsEntry("rules_version", 7L).containsEntry("no_show_min", 30);

        CLOCK.set(at(129));
        bookingClock.runOnce();
        assertThat(bookingStatus(booking)).isEqualTo("CONFIRMED");
        CLOCK.set(at(130));
        bookingClock.runOnce();
        assertThat(bookingStatus(booking)).isEqualTo("RELEASED");
    }

    @Test
    void theFiveMinuteLeadAppliesToAMovedStartOnly() {
        UUID soon = reserve(employee, vehicle, CLOCK.instant().plusSeconds(120), 60);

        assertThat(change(soon, employee, null, 30).status()).isEqualTo(200);
        assertThat(change(soon, employee, CLOCK.instant().plusSeconds(240), null).code())
                .isEqualTo("VALIDATION_FAILED");
        assertThat(change(soon, employee, CLOCK.instant().plusSeconds(300), null).status())
                .isEqualTo(200);
    }

    /** Q12 (PO, 21 Dec): lengthening, like shortening, keeps an unchanged start inside the lead. */
    @Test
    void anUnchangedStartCanBeLengthenedInsideTheFiveMinuteLead() {
        UUID soon = reserve(employee, vehicle, CLOCK.instant().plusSeconds(120), 30);
        Instant start = startOf(soon);

        Answer longer = change(soon, employee, null, 60);

        assertThat(longer.status()).as(longer.body()).isEqualTo(200);
        assertThat(minutesOf(soon)).isEqualTo(60);
        assertThat(startOf(soon)).isEqualTo(start);
    }

    // ------------------------------------------------------------------ AC3 trip in progress

    @Test
    void aTripInProgressIsNeitherCancelledNorChanged() {
        UUID booking = reserve(employee, vehicle, CLOCK.instant().minusSeconds(60), 60);
        Answer started = start(booking, employee);
        assertThat(started.status()).as(started.body()).isEqualTo(201);
        String trip = started.read("$.id");
        List<String> money = ledger(booking);
        Map<String, Object> before = row(booking);

        for (Answer answer :
                List.of(
                        cancel(booking, employee),
                        cancel(booking, employee),
                        change(booking, employee, null, 90))) {
            refusedUnchanged(booking, before, answer, 409, "BOOKING_IN_PROGRESS");
            assertThat(answer.read("$.tripId")).isEqualTo(trip);
            assertThat(answer.read("$.detail")).contains("End the trip");
        }
        assertThat(ledger(booking)).isEqualTo(money);
        assertThat(vehicleState(vehicle)).isEqualTo("IN_USE");

        assertThat(end(trip, hub, employee).status()).isEqualTo(200);
        assertThat(cancel(booking, employee).code()).isEqualTo("BOOKING_ALREADY_USED");
        assertThat(change(booking, employee, null, 90).code()).isEqualTo("BOOKING_ALREADY_USED");
    }

    // ------------------------------------------------------------------ AC4 other people

    @Test
    void anotherPersonsBookingLooksLikeAnUnknownId() {
        String colleague = employee();
        UUID theirs = reserve(colleague, vehicle, at(0), 60);
        Map<String, Object> before = row(theirs);
        var outside = organizations.client("Elsewhere");
        String stranger =
                organizations.member(outside.id(), outside.defaultDepartment(), Role.EMPLOYEE);
        UUID unknown = UUID.randomUUID();

        for (String caller : List.of(employee, stranger)) {
            Answer cancelled = cancel(theirs, caller);
            Answer changed = change(theirs, caller, null, 30);
            assertThat(cancelled.status()).isEqualTo(404);
            assertThat(cancelled.code()).isEqualTo("BOOKING_NOT_FOUND");
            assertThat(cancelled.body().replace(theirs.toString(), "ID"))
                    .isEqualTo(cancel(unknown, caller).body().replace(unknown.toString(), "ID"));
            assertThat(changed.body().replace(theirs.toString(), "ID"))
                    .isEqualTo(
                            change(unknown, caller, null, 30)
                                    .body()
                                    .replace(unknown.toString(), "ID"));
        }
        assertThat(row(theirs)).isEqualTo(before);

        // A replayed cancel is the owner's answer, never another person's.
        cancel(theirs, colleague);
        assertThat(cancel(theirs, employee).status()).isEqualTo(404);
    }

    @ParameterizedTest
    @CsvSource({
        "CLIENT_MANAGER,work-wheels-client-manager",
        "FLEET_MANAGER,work-wheels-fleet-manager",
        "TECHNICIAN,work-wheels-technician"
    })
    void onlyEmployeesReachTheRoutes(Role role, String group) throws Exception {
        UUID booking = reserve(employee, vehicle, at(0), 60);
        Map<String, Object> before = row(booking);
        String other =
                role == Role.CLIENT_MANAGER
                        ? organizations.member(org.id(), org.defaultDepartment(), role)
                        : null;
        String token = TestTokens.token(other == null ? "operator-" + role : other, group);

        assertThat(
                        mvc.perform(
                                        post("/api/v1/bookings/{id}/cancel", booking)
                                                .header("Authorization", "Bearer " + token))
                                .andReturn()
                                .getResponse()
                                .getStatus())
                .isEqualTo(403);
        assertThat(
                        mvc.perform(
                                        patch("/api/v1/bookings/{id}", booking)
                                                .header("Authorization", "Bearer " + token)
                                                .contentType(MediaType.APPLICATION_JSON)
                                                .content("{\"durationMinutes\":30}"))
                                .andReturn()
                                .getResponse()
                                .getStatus())
                .isEqualTo(403);
        assertThat(row(booking)).isEqualTo(before);
    }

    @Test
    void anonymousDeactivatedAndDemotedCallersAreRefused() throws Exception {
        UUID booking = reserve(employee, vehicle, at(0), 60);
        Map<String, Object> before = row(booking);

        assertThat(
                        mvc.perform(post("/api/v1/bookings/{id}/cancel", booking))
                                .andReturn()
                                .getResponse()
                                .getStatus())
                .isEqualTo(401);
        organizations.deactivate(employee);
        assertThat(cancel(booking, employee).status()).isEqualTo(403);
        assertThat(change(booking, employee, null, 30).status()).isEqualTo(403);

        String demoted = employee();
        UUID other = reserve(demoted, vehicleAtHub(80), at(0), 60);
        organizations.system(
                () -> jdbc.sql("DELETE FROM membership WHERE subject=?").param(demoted).update());
        assertThat(cancel(other, demoted).status()).isEqualTo(403);
        assertThat(row(booking)).isEqualTo(before);
    }

    // ------------------------------------------------------------------ AC5 twice

    @Test
    void aSecondCancelAnswersTheSameAndReleasesNothing() {
        quota(1);
        String colleague = employee();
        UUID booking = reserve(employee, vehicle, at(0), 60);
        Answer first = cancel(booking, employee);
        assertThat(create(colleague, at(0), 60).status()).isEqualTo(201);
        Map<String, Object> cancelled = row(booking);
        CLOCK.advance(Duration.ofMinutes(10));

        for (int i = 0; i < 4; i++) {
            Answer again = cancel(booking, employee);
            assertThat(again.status()).isEqualTo(200);
            assertThat(again.body()).isEqualTo(first.body());
        }
        assertThat(row(booking)).isEqualTo(cancelled);
        assertThat(create(employee(), at(0), 60).code()).isEqualTo("QUOTA_EXCEEDED");
    }

    // ------------------------------------------------------------------ deposits (P-4, Q19)

    private UUID bookingWithPendingHold() {
        UUID booking = reserve(employee, vehicle, CLOCK.instant().minusSeconds(60), 30);
        STRIPE.failNext(Operation.CONFIRM, Fault.RESET_BEFORE);
        assertThat(start(booking, employee).code()).isEqualTo("PAYMENT_PENDING");
        assertThat(trips(booking)).containsExactly("STARTING");
        return booking;
    }

    @Test
    void cancellingAStartingAttemptReleasesItsDepositExactlyOnce() {
        UUID booking = bookingWithPendingHold();

        assertThat(cancel(booking, employee).status()).isEqualTo(200);
        assertThat(cancel(booking, employee).status()).isEqualTo(200);

        assertThat(trips(booking)).containsExactly("START_FAILED:BOOKING_CANCELLED");
        assertThat(ledger(booking)).filteredOn(e -> e.startsWith("DEPOSIT_RELEASE")).hasSize(1);
        assertThat(vehicleState(vehicle)).isEqualTo("AVAILABLE");
        settleReleases();
        assertThat(STRIPE.fundsHeld()).isEmpty();
    }

    @Test
    void anUnavailableProviderNeverPreventsTheCancel() {
        UUID booking = bookingWithPendingHold();
        long before = STRIPE.log().size();
        STRIPE.faults(call -> Fault.ERROR_BEFORE);

        Answer answer = cancel(booking, employee);

        assertThat(answer.status()).as(answer.body()).isEqualTo(200);
        assertThat(STRIPE.log()).as("no provider call inside the cancel").hasSize((int) before);
        assertThat(ledger(booking)).contains("DEPOSIT_RELEASE:PENDING");
        reconciler.runOnce();
        assertThat(bookingStatus(booking)).isEqualTo("CANCELLED");

        STRIPE.faults(call -> null);
        CLOCK.advance(Duration.ofHours(1));
        settleReleases();
        assertThat(STRIPE.fundsHeld()).isEmpty();
    }

    @Test
    void aFailureAfterTheFirstWritesLeavesTheBookingAsItWas() {
        UUID booking = bookingWithPendingHold();
        Map<String, Object> before = row(booking);
        List<String> money = ledger(booking);
        String vehicleBefore = vehicleState(vehicle);
        // Stubbed inside a transaction: the spied service only accepts calls within one.
        organizations.system(() -> {
            willThrow(new IllegalStateException("injected"))
                    .given(releases)
                    .requestRelease(any(), any());
            return null;
        });

        assertThatThrownBy(() -> cancel(booking, employee)).hasStackTraceContaining("injected");

        assertThat(row(booking)).isEqualTo(before);
        assertThat(ledger(booking)).isEqualTo(money);
        assertThat(vehicleState(vehicle)).isEqualTo(vehicleBefore);
        assertThat(trips(booking)).containsExactly("STARTING");
    }

    @Test
    void aBrowserSessionWithoutTheCsrfTokenChangesNothing() throws Exception {
        String person =
                organizations.member(
                        FleetTestConfiguration.DATABASE_SUBJECT_PREFIX + UUID.randomUUID(),
                        org.id(),
                        org.defaultDepartment(),
                        Role.EMPLOYEE);
        UUID booking = reserve(person, vehicle, at(0), 60);
        Map<String, Object> before = row(booking);
        var session =
                oidcLogin()
                        .clientRegistration(registrations.findByRegistrationId("authentik"))
                        .oidcUser(
                                new DefaultOidcUser(
                                        List.of(new SimpleGrantedAuthority("OIDC_USER")),
                                        new OidcIdToken(
                                                "id-token",
                                                Instant.now(),
                                                Instant.now().plusSeconds(60),
                                                Map.of(
                                                        "sub",
                                                        person,
                                                        "groups",
                                                        List.of("work-wheels-employee")))));

        for (var request :
                List.of(
                        post("/api/v1/bookings/{id}/cancel", booking),
                        patch("/api/v1/bookings/{id}", booking)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"durationMinutes\":30}"))) {
            assertThat(mvc.perform(request.with(session)).andReturn().getResponse().getStatus())
                    .isEqualTo(403);
        }
        assertThat(row(booking)).isEqualTo(before);
        assertThat(
                        mvc.perform(
                                        post("/api/v1/bookings/{id}/cancel", booking)
                                                .with(session)
                                                .with(csrf()))
                                .andReturn()
                                .getResponse()
                                .getStatus())
                .isEqualTo(200);
    }

    /** A deactivation commits after the role gate and before the tenant scope is chosen. */
    @Test
    void aCallerWhoLosesTheScopeMidRequestIsRefusedAndNothingChanges() {
        String person = employee();
        UUID booking = reserve(person, vehicle, at(0), 60);
        Map<String, Object> before = row(booking);

        for (boolean isChange : List.of(true, false)) {
            var lookups = new AtomicInteger();
            willAnswer(call -> lookups.getAndIncrement() == 0 ? call.callRealMethod() : List.of())
                    .given(memberships)
                    .findBySubject(person);

            Answer answer = isChange ? change(booking, person, null, 30) : cancel(booking, person);

            assertThat(answer.status()).as(answer.body()).isEqualTo(403);
            assertThat(row(booking)).isEqualTo(before);
        }
    }

    // ------------------------------------------------------------------ port (D-10, XD-15b/c)

    @Test
    void thePortCancelsFutureAndOpenBookingsAndSkipsStartedOnes() {
        String colleague = employee();
        UUID open = reserve(employee, vehicle, CLOCK.instant().minusSeconds(60), 30);
        UUID first = reserve(employee, vehicleAtHub(80), at(0), 60);
        UUID second = reserve(employee, vehicleAtHub(80), at(0), 60);
        UUID started = reserve(employee, vehicleAtHub(80), at(600), 60);
        UUID theirs = reserve(colleague, vehicleAtHub(80), at(0), 60);
        organizations.system(() ->
                jdbc.sql("UPDATE booking SET status='STARTED', status_changed_at=now() WHERE id=?")
                        .param(started)
                        .update());

        assertThat(organizations.system(() -> port.cancelBookingsWithoutTrip(employee)))
                .isEqualTo(3);
        assertThat(organizations.system(() -> port.cancelBookingsWithoutTrip(employee))).isZero();

        for (UUID id : List.of(open, first, second)) {
            assertThat(row(id))
                    .containsEntry("status", "CANCELLED")
                    .containsEntry("cancel_reason", "PERSON_UNAVAILABLE");
        }
        assertThat(bookingStatus(started)).isEqualTo("STARTED");
        assertThat(bookingStatus(theirs)).isEqualTo("CONFIRMED");
    }

    @Test
    void thePortJoinsTheCallersTransactionAndRollsBackWithIt() {
        UUID booking = reserve(employee, vehicle, at(0), 60);

        assertThatThrownBy(() -> port.cancelBookingsWithoutTrip(employee))
                .isInstanceOf(IllegalTransactionStateException.class);
        assertThatThrownBy(() ->
                        organizations.system(() -> {
                            port.cancelBookingsWithoutTrip(employee);
                            throw new IllegalStateException("the deactivation failed");
                        }))
                .hasMessage("the deactivation failed");
        assertThat(bookingStatus(booking)).isEqualTo("CONFIRMED");
    }
}
