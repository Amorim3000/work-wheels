package pt.ua.workwheels.booking.availability;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.transaction.support.TransactionTemplate;
import pt.ua.workwheels.booking.availability.AvailabilityOracle.Hub;
import pt.ua.workwheels.booking.availability.AvailabilityOracle.Listed;
import pt.ua.workwheels.booking.availability.AvailabilityScenario.Bike;
import pt.ua.workwheels.booking.availability.AvailabilityScenario.Place;
import pt.ua.workwheels.booking.availability.AvailabilityScenario.Reading;
import pt.ua.workwheels.booking.availability.AvailabilityScenario.Request;
import pt.ua.workwheels.booking.availability.AvailabilityScenario.Rules;
import pt.ua.workwheels.booking.availability.AvailabilityScenario.Slot;
import pt.ua.workwheels.booking.availability.AvailabilityWorld.NextStart;
import pt.ua.workwheels.booking.availability.PostgresAvailabilityWorld.Reply;
import pt.ua.workwheels.fleet.api.HubVehicles;
import pt.ua.workwheels.organization.api.Role;
import pt.ua.workwheels.organization.api.TenantContext;
import pt.ua.workwheels.support.BrowserLogin;
import pt.ua.workwheels.support.PostgresTestConfiguration;
import pt.ua.workwheels.support.TestJwtConfiguration;

/**
 * What the PICT rows do not express: the exact public document, the quota seen through real
 * bookings, the order of checks and the isolation cases I-1 to I-11 of the test design.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({
    PostgresTestConfiguration.class,
    TestJwtConfiguration.class,
    AvailabilityTestConfiguration.class
})
@ExtendWith(OutputCaptureExtension.class)
@org.junit.jupiter.api.Tag("REQ_WW-29")
class AvailabilityApiIT {
    private static final Bike HERE = Bike.at(Place.REQUESTED, "EB-1");
    private static final Request TOMORROW = Request.at(1_740, 60);

    @Autowired MockMvc mvc;
    @Autowired JdbcClient jdbc;
    @Autowired TransactionTemplate tx;
    @Autowired HubVehicles hubVehicles;
    @Autowired MeterRegistry meters;

    private PostgresAvailabilityWorld world(int quota, List<Bike> bikes, List<Slot> slots) {
        return new PostgresAvailabilityWorld(
                mvc,
                jdbc,
                tx,
                new AvailabilityScenario(Rules.DEFAULT, quota, bikes, slots, TOMORROW));
    }

    private static Map<String, String> parameters(PostgresAvailabilityWorld world) {
        return new HashMap<>(
                Map.of(
                        "hubId", world.hubs.get(Place.REQUESTED).toString(),
                        "type", "ELECTRIC_BIKE",
                        "start", "2026-12-15T14:00:00Z",
                        "durationMinutes", "60"));
    }

    // ---- the document ------------------------------------------------------------------------

    @Test
    void theAnswerHasExactlyThePublicFields() {
        var world = world(5, List.of(HERE.withReading(new Reading(80, 12, 7))), List.of());

        Reply reply = world.get(TOMORROW);

        Map<String, Object> body = reply.read("$");
        assertThat(body.keySet())
                .containsExactlyInAnyOrder(
                        "hubId",
                        "type",
                        "start",
                        "end",
                        "evaluatedAt",
                        "vehicles",
                        "reason",
                        "alternatives");
        assertThat(body)
                .containsEntry("hubId", world.hubs.get(Place.REQUESTED).toString())
                .containsEntry("type", "ELECTRIC_BIKE")
                .containsEntry("start", "2026-12-15T14:00:00Z")
                .containsEntry("end", "2026-12-15T15:00:00Z")
                .containsEntry("evaluatedAt", "2026-12-14T09:00:00Z")
                .containsEntry("reason", null)
                .containsEntry("alternatives", null);
        Map<String, Object> vehicle = reply.read("$.vehicles[0]");
        assertThat(vehicle.keySet())
                .containsExactlyInAnyOrder(
                        "identifier",
                        "type",
                        "batteryPercent",
                        "batteryUnknown",
                        "batteryObservedAt");
        assertThat(vehicle)
                .containsEntry("type", "ELECTRIC_BIKE")
                .containsEntry("batteryPercent", 80)
                .containsEntry("batteryUnknown", false)
                .containsEntry("batteryObservedAt", "2026-12-14T08:59:48Z");
        assertThat(reply.raw().getHeader("Cache-Control")).isEqualTo("no-store");
        assertThat(reply.raw().getHeader("ETag")).isNull();
    }

    @Test
    void aStaleBatteryKeepsItsTimeButNotItsNumber() {
        var world =
                world(
                        5,
                        List.of(
                                HERE.withReading(Reading.of(70, 51)),
                                Bike.at(Place.REQUESTED, "EB-2").withReading(null)),
                        List.of());
        Reply reply = world.get(TOMORROW);
        List<Map<String, Object>> vehicles = reply.read("$.vehicles");
        assertThat(vehicles)
                .extracting("batteryPercent", "batteryUnknown", "batteryObservedAt")
                .containsExactly(
                        tuple(null, true, "2026-12-14T08:59:09Z"), tuple(null, true, null));
    }

    @Test
    void anEmptyAnswerNamesTheHubTheDistanceAndTheWholeNextPeriod() {
        var world =
                world(
                        5,
                        List.of(HERE, Bike.at(Place.NEAR, "EB-2"), Bike.at(Place.FAR, "EB-3")),
                        List.of(Slot.confirmed(0, false, 1_740, 1_800)));
        Reply reply = world.get(TOMORROW);
        assertThat((String) reply.read("$.reason")).isEqualTo("NO_VEHICLE_AVAILABLE");
        assertThat((Map<String, Object>) reply.read("$.alternatives.nextFreeStart"))
                .containsOnly(
                        Map.entry("start", "2026-12-15T15:10:00Z"),
                        Map.entry("end", "2026-12-15T16:10:00Z"),
                        Map.entry("vehicleCount", 1));
        List<Map<String, Object>> hubs = reply.read("$.alternatives.otherHubs");
        assertThat(hubs)
                .extracting("name", "vehicleCount")
                .containsExactly(tuple("NEAR", 1), tuple("FAR", 1));
        // One degree of latitude is 111.19 km on a sphere of 6371 km.
        assertThat((int) hubs.get(0).get("distanceMeters")).isBetween(849, 850);
        assertThat((int) hubs.get(1).get("distanceMeters")).isBetween(3_001, 3_003);
    }

    @Test
    void atMostThreeOtherHubsAreSuggestedNearestFirst() {
        var world = world(9, List.of(HERE), List.of(Slot.confirmed(0, false, 1_740, 1_800)));
        record Extra(String name, double north) {}
        for (Extra extra :
                List.of(
                        new Extra("D far", 0.02),
                        new Extra("C third", 0.01),
                        new Extra("B south", -0.005),
                        new Extra("A nearest", 0.001),
                        new Extra("E empty and nearer", 0.0005))) {
            UUID hub =
                    world.fixtures()
                            .system(() ->
                                    world.insertHub(
                                            extra.name(), 40.63 + extra.north(), world.own.id()));
            if (!extra.name().startsWith("E")) {
                world.sql(
                        "INSERT INTO vehicle (id, identifier, type, state, organization_id, version, active, current_hub_id) VALUES (?, ?, 'ELECTRIC_BIKE', 'AVAILABLE', ?, 0, true, ?)",
                        UUID.randomUUID(),
                        "X-" + UUID.randomUUID(),
                        world.own.id(),
                        hub);
            }
        }
        List<String> names = world.get(TOMORROW).read("$.alternatives.otherHubs[*].name");
        assertThat(names).containsExactly("A nearest", "B south", "C third");
    }

    /** The web application has a browser session: an OidcUser and no Bearer token. */
    @Test
    void aBrowserSessionGetsTheSameAnswerAsABearerToken() throws Exception {
        var world = world(5, List.of(HERE), List.of());
        var request = MockMvcRequestBuilders.get("/api/v1/availability");
        parameters(world).forEach(request::param);
        var response =
                mvc.perform(request.session(BrowserLogin.employee(world.subject)))
                        .andReturn()
                        .getResponse();
        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(response.getContentAsString()).isEqualTo(world.get(TOMORROW).body());
    }

    // ---- quota through real bookings (BR2) ---------------------------------------------------

    @Test
    void theDepartmentReachesItsQuotaOneBookingAtATime() {
        var world =
                world(
                        2,
                        List.of(
                                HERE,
                                Bike.at(Place.REQUESTED, "EB-2"),
                                Bike.at(Place.REQUESTED, "EB-3")),
                        List.of());
        assertThat(world.search(TOMORROW).bikes()).hasSize(3);
        assertThat(world.book(TOMORROW).bike()).isEqualTo("EB-1");
        assertThat(world.search(TOMORROW).bikes())
                .extracting(Listed::name)
                .containsExactly("EB-2", "EB-3");
        assertThat(world.book(TOMORROW).bike()).isEqualTo("EB-2");

        var full = world.search(TOMORROW);
        assertThat(full.reason()).isEqualTo("QUOTA_EXCEEDED");
        assertThat(full.bikes()).as("EB-3 is free but may not be offered").isEmpty();
        assertThat(full.otherHubs()).isEmpty();
        assertThat(full.nextFreeStart())
                .as("the third bike is free as soon as the quota is")
                .isEqualTo(new NextStart(1_800, 1_860, 1));
        assertThat(world.book(TOMORROW).code()).isEqualTo("QUOTA_EXCEEDED");
    }

    @Test
    void anotherDepartmentsBookingsDoNotUseMyQuota() {
        var world =
                world(
                        1,
                        List.of(HERE, Bike.at(Place.REQUESTED, "EB-2")),
                        List.of(Slot.confirmed(0, false, 1_740, 1_800)));
        assertThat(world.search(TOMORROW).bikes()).extracting(Listed::name).containsExactly("EB-2");
    }

    @Test
    void aCancelledBookingGivesBackTheVehicleAndTheQuota() {
        var world = world(1, List.of(HERE), List.of());
        assertThat(world.book(TOMORROW).accepted()).isTrue();
        assertThat(world.search(TOMORROW).reason()).isEqualTo("QUOTA_EXCEEDED");
        world.sql(
                "UPDATE booking SET status = 'CANCELLED', cancel_reason = 'USER', status_changed_at = now() WHERE subject = ?",
                world.subject);
        assertThat(world.search(TOMORROW).bikes()).extracting(Listed::name).containsExactly("EB-1");
    }

    @Test
    void aTurnaroundRuleChangeAppliesToNewRequestsAndNotToAcceptedBookings() {
        var world = world(5, List.of(HERE), List.of());
        assertThat(world.book(Request.at(1_740, 60)).accepted()).isTrue();
        assertThat(world.search(Request.at(1_809, 30)).bikes()).isEmpty();
        assertThat(world.search(Request.at(1_810, 30)).bikes()).hasSize(1);
        assertThat(world.search(Request.at(1_670, 60)).bikes())
                .as("60 + 10 minutes fit before 1740")
                .hasSize(1);

        world.sql(
                "UPDATE use_rules SET turnaround_minutes = 15 WHERE organization_id = ?",
                world.own.id());

        assertThat(world.search(Request.at(1_810, 30)).bikes())
                .as("the accepted booking keeps its 10 minutes (XD-09)")
                .hasSize(1);
        assertThat(world.search(Request.at(1_670, 60)).bikes())
                .as("60 + 15 minutes no longer fit")
                .isEmpty();
        assertThat(world.search(Request.at(1_665, 60)).bikes()).hasSize(1);
    }

    // ---- validation --------------------------------------------------------------------------

    @ParameterizedTest
    @CsvSource(
            nullValues = "-",
            value = {
                "hubId, not-a-uuid",
                "hubId, -",
                "type, electric bike",
                "type, ELECTRIC-BIKE",
                "type, -",
                "durationMinutes, 1.5",
                "durationMinutes, 60.0",
                "durationMinutes, 1e2",
                "durationMinutes, ''",
                "durationMinutes, 99999999999",
                "durationMinutes, -30",
                "durationMinutes, -",
                "start, 2026-12-15T14:00:00",
                "start, NOW",
                "start, 14:00",
                "start, 2026-13-45T25:61:00Z",
                "start, 1765807200",
                "start, ''",
                "start, -"
            })
    void oneWrongValueIsReportedOnItsOwnField(String field, String value) {
        var world = world(5, List.of(HERE), List.of());
        var parameters = parameters(world);
        if (value == null) {
            parameters.remove(field);
        } else {
            parameters.put(field, value);
        }
        Reply reply = world.get(world.token(), parameters);
        assertThat(reply.status()).isEqualTo(422);
        assertThat(reply.raw().getContentType()).startsWith("application/problem+json");
        assertThat((String) reply.read("$.code")).isEqualTo("VALIDATION_FAILED");
        assertThat((List<String>) reply.read("$.fields[*].field")).containsExactly(field);
        assertThat((List<String>) reply.read("$.fields[*].message")).allMatch(m -> !m.isBlank());
    }

    @Test
    void everyWrongFieldIsReportedTogetherIncludingATooLongDuration() {
        var world = world(5, List.of(HERE), List.of());
        Reply reply =
                world.get(
                        world.token(),
                        Map.of(
                                "hubId", "not-a-uuid",
                                "type", "bad type",
                                "start", "yesterday",
                                "durationMinutes", "500"));
        assertThat((String) reply.read("$.code")).isEqualTo("VALIDATION_FAILED");
        assertThat((List<String>) reply.read("$.fields[*].field"))
                .containsExactlyInAnyOrder("hubId", "type", "start", "durationMinutes");
    }

    @Test
    void theMaximumDurationIsTheOrganizationsRule() {
        var world = world(5, List.of(HERE), List.of());
        world.sql(
                "UPDATE use_rules SET max_duration_minutes = 45 WHERE organization_id = ?",
                world.own.id());
        assertThat(world.get(Request.at(1_740, 45)).status()).isEqualTo(200);
        Reply tooLong = world.get(Request.at(1_740, 46));
        assertThat(tooLong.status()).isEqualTo(422);
        assertThat((String) tooLong.read("$.code")).isEqualTo("MAX_DURATION");
        Reply booking = world.post(world.token(), Request.at(1_740, 46));
        assertThat(booking.status()).isEqualTo(422);
        assertThat((String) booking.read("$.code")).isEqualTo("MAX_DURATION");
    }

    @Test
    void aWrongValueIsReportedBeforeAnUnknownHub() {
        var world = world(5, List.of(HERE), List.of());
        var parameters = parameters(world);
        parameters.put("hubId", world.hubs.get(Place.FOREIGN).toString());
        parameters.put("durationMinutes", "500");
        assertThat(world.get(world.token(), parameters).status()).isEqualTo(422);
    }

    @Test
    void anOffsetIsReadAsTheSameInstant() {
        var world = world(5, List.of(HERE), List.of());
        var parameters = parameters(world);
        parameters.put("start", "2026-12-15T15:00:00+01:00");
        assertThat((String) world.get(world.token(), parameters).read("$.start"))
                .isEqualTo("2026-12-15T14:00:00Z");
    }

    /** PO decision of 2026-12-16: this very instant is immediate, however it is written. */
    @Test
    void theCurrentInstantChecksTheBatteryLikeTheWordNowAndFiveMinutesLaterDoesNot() {
        var world = world(5, List.of(HERE.withReading(Reading.of(19, 5))), List.of());
        assertThat(world.search(Request.now(60)).bikes()).isEmpty();
        assertThat(world.search(Request.at(0, 60)).bikes()).isEmpty();
        assertThat(world.search(Request.at(5, 60)).bikes()).containsExactly(new Listed("EB-1", 19));
    }

    // ---- isolation ---------------------------------------------------------------------------

    @Test
    void aForeignHubCannotBeToldFromAnUnknownOne() {
        var world = world(5, List.of(HERE, Bike.at(Place.FOREIGN, "NV-1")), List.of());
        var foreign = parameters(world);
        foreign.put("hubId", world.hubs.get(Place.FOREIGN).toString());
        var unknown = parameters(world);
        unknown.put("hubId", UUID.randomUUID().toString());

        Reply one = world.get(world.token(), foreign);
        Reply other = world.get(world.token(), unknown);

        assertThat(one.status()).isEqualTo(404);
        assertThat(one.body()).isEqualTo(other.body()).doesNotContain("NV-1", "FOREIGN");
        assertThat(one.raw().getHeaderNames()).isEqualTo(other.raw().getHeaderNames());
    }

    /** I-4: five free bikes of another organization 100 m away, one of ours 850 m away. */
    @Test
    void aNearerHubOfAnotherOrganizationIsNeverSuggestedOrCounted() {
        var world =
                world(
                        5,
                        List.of(
                                HERE,
                                Bike.at(Place.NEAR, "EB-2"),
                                Bike.at(Place.FOREIGN, "NV-1"),
                                Bike.at(Place.FOREIGN, "NV-2"),
                                Bike.at(Place.FOREIGN, "NV-3"),
                                Bike.at(Place.FOREIGN, "NV-4"),
                                Bike.at(Place.FOREIGN, "NV-5")),
                        List.of(
                                Slot.confirmed(0, false, 1_740, 1_800),
                                Slot.confirmed(2, false, 1_740, 1_760)));
        Reply reply = world.get(TOMORROW);
        assertThat(world.search(TOMORROW).otherHubs()).containsExactly(new Hub(Place.NEAR, 1));
        assertThat(world.search(TOMORROW).nextFreeStart())
                .as("their earlier return at 1770 is not used")
                .isEqualTo(new NextStart(1_810, 1_870, 1));
        assertThat(reply.body())
                .doesNotContain("NV-", "FOREIGN", world.hubs.get(Place.FOREIGN).toString());
    }

    /** Vehicle identifiers are unique across organizations, hub names are not (I-3). */
    @Test
    void twoOrganizationsWithTheSameHubNameEachSeeOnlyTheirOwn() {
        var world =
                world(
                        5,
                        List.of(
                                HERE.withReading(Reading.of(80, 5)),
                                Bike.at(Place.FOREIGN, "NV-1").withReading(Reading.of(15, 5))),
                        List.of());
        world.sql(
                "UPDATE hub SET name = 'Central' WHERE id IN (?, ?)",
                world.hubs.get(Place.REQUESTED),
                world.hubs.get(Place.FOREIGN));
        world.sql(
                "UPDATE department SET quota = 5 WHERE id = ?", world.foreign.defaultDepartment());
        String rui =
                PostgresAvailabilityWorld.employeeToken(
                        world.fixtures()
                                .member(
                                        world.foreign.id(),
                                        world.foreign.defaultDepartment(),
                                        Role.EMPLOYEE));
        var theirs = parameters(world);
        theirs.put("hubId", world.hubs.get(Place.FOREIGN).toString());

        assertThat(world.search(TOMORROW).bikes()).containsExactly(new Listed("EB-1", 80));
        List<Integer> batteries = world.get(rui, theirs).read("$.vehicles[*].batteryPercent");
        assertThat(batteries).containsExactly(15);
        assertThat(world.get(rui, parameters(world)).status()).isEqualTo(404);
    }

    @Test
    void parametersCannotChangeTheOrganizationOrTheDepartment() {
        var world =
                world(
                        1,
                        List.of(HERE, Bike.at(Place.NEAR, "EB-2")),
                        List.of(Slot.confirmed(1, true, 1_740, 1_800)));
        var extra = parameters(world);
        extra.put("organizationId", world.foreign.id().toString());
        extra.put("departmentId", world.otherDepartment.toString());
        Reply reply = world.get(world.token(), extra);
        assertThat(reply.status()).isEqualTo(200);
        assertThat((String) reply.read("$.reason"))
                .as("still my own full quota")
                .isEqualTo("QUOTA_EXCEEDED");
        assertThat(reply.body()).isEqualTo(world.get(TOMORROW).body());
    }

    /** I-7. */
    @Test
    void aColleaguesBookingHidesTheVehicleAndNothingElseIsToldAboutIt() {
        var world = world(5, List.of(HERE), List.of(Slot.confirmed(0, true, 1_740, 1_800)));
        String booking =
                world.one(
                        String.class,
                        "SELECT id::text FROM booking WHERE vehicle_id = ?",
                        world.bikes.getFirst());
        assertThat(world.get(TOMORROW).body())
                .doesNotContain(
                        booking,
                        "someone-else",
                        world.own.defaultDepartment().toString(),
                        world.bikes.getFirst().toString());
    }

    /** I-2: the database refuses on its own when the application binds no organization. */
    @ParameterizedTest
    @ValueSource(strings = {"vehicle", "booking", "hub"})
    void withoutATenantScopeTheDatabaseReturnsNoRows(String table) {
        var world = world(5, List.of(HERE), List.of(Slot.confirmed(0, true, 1_740, 1_800)));
        assertThat(TenantContext.current()).isNull();
        Boolean bypasses =
                jdbc.sql(
                                "SELECT rolsuper OR rolbypassrls FROM pg_roles WHERE rolname = current_user")
                        .query(Boolean.class)
                        .single();
        assertThat(bypasses).isFalse();
        String count = "SELECT count(*) FROM " + table + " WHERE organization_id = ?";
        assertThat(world.one(Long.class, count, world.own.id())).isPositive();
        Long unscoped =
                tx.execute(
                        status -> jdbc.sql(count).param(world.own.id()).query(Long.class).single());
        assertThat(unscoped).isZero();
        assertThat(hubVehicles.candidates(world.hubs.get(Place.REQUESTED), "ELECTRIC_BIKE"))
                .isEmpty();
    }

    /** I-10. */
    @Test
    void aDeactivatedAccountCannotSearch() {
        var world = world(5, List.of(HERE), List.of());
        assertThat(world.get(TOMORROW).status()).isEqualTo(200);
        world.fixtures().deactivate(world.subject);
        assertThat(world.get(TOMORROW).status()).isEqualTo(403);
    }

    /** I-11. */
    @Test
    void logsAndMetricsCarryNoIdentifiers(CapturedOutput output) {
        var world = world(5, List.of(HERE), List.of(Slot.confirmed(0, true, 1_740, 1_800)));
        int before = output.getAll().length();
        world.get(TOMORROW);
        assertThat(output.getAll().substring(before))
                .doesNotContain(
                        world.subject,
                        world.own.id().toString(),
                        world.hubs.get(Place.REQUESTED).toString(),
                        world.bikes.getFirst().toString());
    }

    /** FR-023: each search is counted once, under the outcome the caller got. */
    @Test
    void everySearchIsCountedOnceUnderItsOutcome() {
        var free = world(5, List.of(HERE), List.of());
        var busy = world(5, List.of(HERE), List.of(Slot.confirmed(0, false, 1_740, 1_800)));
        var full =
                world(
                        1,
                        List.of(HERE, Bike.at(Place.REQUESTED, "EB-2")),
                        List.of(Slot.confirmed(0, true, 1_740, 1_800)));
        var unknownHub = parameters(free);
        unknownHub.put("hubId", UUID.randomUUID().toString());
        var tooLong = parameters(free);
        tooLong.put("durationMinutes", "121");
        Map<String, Runnable> searches =
                Map.of(
                        "found", () -> free.get(TOMORROW),
                        "empty", () -> busy.get(TOMORROW),
                        "quota", () -> full.get(TOMORROW),
                        "hub_not_found", () -> free.get(free.token(), unknownHub),
                        "validation", () -> free.get(free.token(), tooLong));
        searches.forEach((outcome, search) -> {
            var expected = new TreeMap<>(counted());
            expected.merge(outcome, 1.0, Double::sum);
            search.run();
            assertThat(counted()).isEqualTo(expected);
        });
    }

    private Map<String, Double> counted() {
        return meters.find("workwheels.availability.searches").counters().stream()
                .collect(
                        Collectors.toMap(
                                c -> c.getId().getTag("outcome"),
                                Counter::count,
                                Double::sum,
                                TreeMap::new));
    }

    /** V3: the whole tenant data is the same before and after a search, found or empty. */
    @Test
    void aSearchWritesNothing() {
        var world =
                world(
                        5,
                        List.of(HERE, Bike.at(Place.NEAR, "EB-2")),
                        List.of(Slot.confirmed(0, false, 1_740, 1_800)));
        String before = fingerprint(world);
        world.get(TOMORROW);
        world.get(Request.at(1_900, 30));
        world.get(Request.now(30));
        assertThat(fingerprint(world)).isEqualTo(before);
    }

    static String fingerprint(PostgresAvailabilityWorld world) {
        StringBuilder all = new StringBuilder();
        for (String table : List.of("booking", "vehicle", "department", "use_rules", "hub")) {
            all.append(
                    world.one(
                            String.class,
                            "SELECT coalesce(md5(string_agg(t::text || xmin::text, '|' ORDER BY t::text)), '-') FROM "
                                    + table
                                    + " t WHERE organization_id = ?",
                            world.own.id()));
        }
        return all.toString();
    }

    @Test
    void theTimeOfTheAnswerIsTheServersClock() {
        var world = world(5, List.of(HERE), List.of());
        assertThat(Instant.parse(world.get(Request.now(30)).read("$.start")))
                .isEqualTo(AvailabilityScenario.NOW);
    }
}
