package pt.ua.workwheels.booking;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.jayway.jsonpath.JsonPath;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.support.TransactionTemplate;
import pt.ua.workwheels.fleet.api.FleetApi;
import pt.ua.workwheels.organization.api.Role;
import pt.ua.workwheels.support.OrganizationFixtures;
import pt.ua.workwheels.support.OrganizationFixtures.Org;
import pt.ua.workwheels.support.PostgresTestConfiguration;
import pt.ua.workwheels.support.TestJwtConfiguration;
import pt.ua.workwheels.support.TestTokens;

/** Executes every generated WW-30 refusal-matrix row through POST /api/v1/bookings. */
@SpringBootTest
@AutoConfigureMockMvc
@Import({
    PostgresTestConfiguration.class,
    TestJwtConfiguration.class,
    BookingPictApiIT.FixedClockConfiguration.class
})
class BookingPictApiIT {
    private static final Instant FIXED_NOW = Instant.now().truncatedTo(ChronoUnit.MICROS);

    @TestConfiguration
    static class FixedClockConfiguration {
        @Bean
        @Primary
        Clock bookingPictClock() {
            return Clock.fixed(FIXED_NOW, ZoneOffset.UTC);
        }
    }

    private record Vector(
            int row,
            String hubOwner,
            String start,
            String duration,
            String requestedType,
            String quota,
            String vehicleActive,
            String vehicleState,
            String allocation,
            String battery,
            String timeFree,
            String secondVehicle) {}

    @Autowired private MockMvc mvc;
    @Autowired private JdbcClient jdbc;
    @Autowired private TransactionTemplate tx;
    @Autowired private FleetApi fleet;

    private OrganizationFixtures db;
    private Org org;
    private Org otherOrg;
    private UUID hubId;
    private UUID otherHubId;
    private UUID foreignHubId;
    private UUID firstVehicle;
    private UUID secondVehicle;
    private List<UUID> quotaVehicles;
    private String employee;
    private String token;

    @BeforeEach
    void setUp() {
        db = new OrganizationFixtures(jdbc, tx);
        org = db.client("PICT API Org");
        otherOrg = db.client("PICT Foreign Org");
        hubId = createHub(org, "PICT Main");
        otherHubId = createHub(org, "PICT Storage");
        foreignHubId = createHub(otherOrg, "PICT Foreign");
        employee = db.member(org.id(), org.defaultDepartment(), Role.EMPLOYEE);
        token = TestTokens.token(employee, "work-wheels-employee");
        db.system(() -> {
            jdbc.sql(
                            "INSERT INTO use_rules (organization_id, max_duration_minutes, min_battery_percent,"
                                    + " turnaround_minutes, no_show_minutes, version, updated_at, updated_by)"
                                    + " VALUES (?, 120, 20, 10, 15, 0, now(), NULL)")
                    .param(org.id())
                    .update();
            jdbc.sql("UPDATE department SET quota = 5 WHERE id = ?")
                    .param(org.defaultDepartment())
                    .update();
            return null;
        });

        firstVehicle = register(org.id(), hubId, "PICT-V1", "ELECTRIC_BIKE");
        secondVehicle = register(org.id(), hubId, "PICT-V2", "ELECTRIC_BIKE");
        quotaVehicles = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            quotaVehicles.add(register(org.id(), otherHubId, "PICT-Q" + i, "ELECTRIC_BIKE"));
        }
    }

    @Test
    void generatedRefusalMatrixRowsAreCheckedAgainstTheBookingApi() throws Exception {
        List<Vector> vectors = readVectors();
        assertThat(vectors).hasSize(732);
        for (Vector vector : vectors) {
            execute(vector);
        }
    }

    @Test
    void executesTheNinetySixQuotaTimeStatusRowsWithDecidedOracles() throws Exception {
        List<String> quotaStates = List.of("below_by_one_slot", "at_quota", "lowered_below_use");
        List<String> relations =
                List.of(
                        "disjoint_before",
                        "adjacent_before",
                        "partial_overlap_start",
                        "contained",
                        "containing",
                        "partial_overlap_end",
                        "adjacent_after",
                        "identical");
        List<String> statuses = List.of("CONFIRMED", "STARTED", "CANCELLED", "RELEASED");
        int row = 0;
        for (String quotaState : quotaStates) {
            for (String relation : relations) {
                for (String existingStatus : statuses) {
                    row++;
                    db.system(() -> {
                        jdbc.sql("DELETE FROM booking WHERE organization_id = ?")
                                .param(org.id())
                                .update();
                        jdbc.sql("DELETE FROM vehicle_telemetry_state WHERE vehicle_id IN (?, ?)")
                                .params(firstVehicle, secondVehicle)
                                .update();
                        jdbc.sql("UPDATE department SET quota = 5 WHERE id = ?")
                                .param(org.defaultDepartment())
                                .update();
                        jdbc.sql(
                                        "UPDATE vehicle SET organization_id = ?, current_hub_id = ?, active = true, state = 'AVAILABLE' WHERE id IN (?, ?)")
                                .params(org.id(), hubId, firstVehicle, secondVehicle)
                                .update();
                        return null;
                    });

                    Instant requestStart = FIXED_NOW.plus(1, ChronoUnit.DAYS);
                    Instant requestEnd = requestStart.plus(30, ChronoUnit.MINUTES);
                    Instant[] existing = quotaInterval(relation, requestStart, requestEnd);
                    int quota =
                            switch (quotaState) {
                                case "below_by_one_slot" -> 2;
                                case "at_quota" -> 1;
                                case "lowered_below_use" -> 0;
                                default -> throw new IllegalStateException(quotaState);
                            };
                    db.system(() -> {
                        jdbc.sql("UPDATE department SET quota = ? WHERE id = ?")
                                .params(quota, org.defaultDepartment())
                                .update();
                        return null;
                    });
                    UUID prior =
                            insertBooking(
                                    org.id(),
                                    "quota-matrix-" + row,
                                    quotaVehicles.getFirst(),
                                    org.defaultDepartment(),
                                    otherHubId,
                                    existing[0],
                                    existing[1]);
                    db.system(() -> {
                        jdbc.sql(
                                        "UPDATE booking SET status = ?, cancel_reason = ?, status_changed_at = ? WHERE id = ?")
                                .params(
                                        existingStatus,
                                        existingStatus.equals("CANCELLED") ? "USER" : null,
                                        existingStatus.equals("CONFIRMED")
                                                ? null
                                                : Timestamp.from(FIXED_NOW),
                                        prior)
                                .update();
                        return null;
                    });

                    boolean active =
                            existingStatus.equals("CONFIRMED") || existingStatus.equals("STARTED");
                    boolean overlaps =
                            existing[0].isBefore(requestEnd) && requestStart.isBefore(existing[1]);
                    boolean refused =
                            quota == 0 || (quotaState.equals("at_quota") && active && overlaps);
                    int before = committedCount();
                    MvcResult result =
                            mvc.perform(
                                            post("/api/v1/bookings")
                                                    .header(
                                                            HttpHeaders.AUTHORIZATION,
                                                            "Bearer " + token)
                                                    .header(
                                                            "Idempotency-Key",
                                                            "quota-matrix-" + row)
                                                    .contentType(MediaType.APPLICATION_JSON)
                                                    .content(
                                                            """
                                                            {"hubId":"%s","type":"ELECTRIC_BIKE","start":"%s","durationMinutes":30}
                                                            """
                                                                    .formatted(
                                                                            hubId, requestStart)))
                                    .andReturn();
                    assertThat(result.getResponse().getStatus())
                            .as("row %s: %s/%s/%s", row, quotaState, relation, existingStatus)
                            .isEqualTo(refused ? 409 : 201);
                    if (refused) {
                        assertThat(
                                        JsonPath.<String>read(
                                                result.getResponse().getContentAsString(),
                                                "$.code"))
                                .isEqualTo("QUOTA_EXCEEDED");
                    }
                    assertThat(committedCount())
                            .as("row %s committed-row delta", row)
                            .isEqualTo(before + (refused ? 0 : 1));
                }
            }
        }
        assertThat(row).isEqualTo(96);
    }

    private static Instant[] quotaInterval(String relation, Instant start, Instant end) {
        return switch (relation) {
            case "disjoint_before" ->
                    new Instant[] {start.minusSeconds(7_200), start.minusSeconds(3_600)};
            case "adjacent_before" -> new Instant[] {start.minusSeconds(3_600), start};
            case "partial_overlap_start" ->
                    new Instant[] {start.minusSeconds(900), start.plusSeconds(900)};
            case "contained" -> new Instant[] {start.plusSeconds(300), start.plusSeconds(600)};
            case "containing" -> new Instant[] {start.minusSeconds(300), end.plusSeconds(300)};
            case "partial_overlap_end" ->
                    new Instant[] {start.plusSeconds(900), end.plusSeconds(900)};
            case "adjacent_after" -> new Instant[] {end, end.plusSeconds(1_800)};
            case "identical" -> new Instant[] {start, end};
            default ->
                    throw new IllegalArgumentException(
                            "Unknown quota interval relation " + relation);
        };
    }

    @Test
    void freshBatteryAtTheConfiguredMinimumIsAcceptedForNowBookings() throws Exception {
        writeBattery(firstVehicle, 20);

        MvcResult result =
                mvc.perform(
                                post("/api/v1/bookings")
                                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(
                                                """
                                                {"hubId":"%s","type":"ELECTRIC_BIKE","start":"now","durationMinutes":60}
                                                """
                                                        .formatted(hubId)))
                        .andReturn();

        assertThat(result.getResponse().getStatus()).isEqualTo(201);
        String assignedVehicle =
                JsonPath.read(result.getResponse().getContentAsString(), "$.vehicle.id");
        assertThat(assignedVehicle).isEqualTo(firstVehicle.toString());
        assertThat(committedCount()).isEqualTo(1);
    }

    @Test
    void cancelledBookingDoesNotConsumeDepartmentQuota() throws Exception {
        Instant start = FIXED_NOW.plusSeconds(10_800);
        Instant end = start.plusSeconds(3_600);
        db.system(() -> {
            jdbc.sql("UPDATE department SET quota = 1 WHERE id = ?")
                    .param(org.defaultDepartment())
                    .update();
            return null;
        });
        insertBooking(quotaVehicles.getFirst(), org.defaultDepartment(), otherHubId, start, end);
        db.system(() -> {
            jdbc.sql(
                            "UPDATE booking SET status = 'CANCELLED', cancel_reason = 'USER', status_changed_at = now() WHERE subject = 'pict-fixture'")
                    .update();
            return null;
        });

        int before = committedCount();
        MvcResult result =
                mvc.perform(
                                post("/api/v1/bookings")
                                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(
                                                """
                                                {"hubId":"%s","type":"ELECTRIC_BIKE","start":"%s","durationMinutes":60}
                                                """
                                                        .formatted(hubId, start)))
                        .andReturn();

        assertThat(result.getResponse().getStatus()).isEqualTo(201);
        assertThat(committedCount()).isEqualTo(before + 1);
    }

    @Test
    void turnaroundBufferDoesNotConsumeDepartmentQuota() throws Exception {
        Instant earlierStart = FIXED_NOW.plusSeconds(14_400);
        Instant earlierEnd = earlierStart.plusSeconds(1_800);
        Instant nextStart = earlierEnd.plusSeconds(300);
        db.system(() -> {
            jdbc.sql("UPDATE department SET quota = 1 WHERE id = ?")
                    .param(org.defaultDepartment())
                    .update();
            return null;
        });
        insertBooking(
                quotaVehicles.getFirst(),
                org.defaultDepartment(),
                otherHubId,
                earlierStart,
                earlierEnd);

        MvcResult result =
                mvc.perform(
                                post("/api/v1/bookings")
                                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(
                                                """
                                                {"hubId":"%s","type":"ELECTRIC_BIKE","start":"%s","durationMinutes":30}
                                                """
                                                        .formatted(hubId, nextStart)))
                        .andReturn();

        assertThat(result.getResponse().getStatus()).isEqualTo(201);
        assertThat(committedCount()).isEqualTo(2);
    }

    @Test
    void bookingListDoesNotExposeAnotherOrganizationsRowForTheSameSubject() throws Exception {
        UUID foreignVehicle =
                register(otherOrg.id(), foreignHubId, "PICT-FOREIGN", "ELECTRIC_BIKE");
        Instant start = FIXED_NOW.plusSeconds(10_800);
        insertBooking(
                otherOrg.id(),
                employee,
                foreignVehicle,
                otherOrg.defaultDepartment(),
                foreignHubId,
                start,
                start.plusSeconds(3_600));

        MvcResult result =
                mvc.perform(
                                get("/api/v1/bookings")
                                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                        .andReturn();

        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        Integer itemCount =
                JsonPath.read(result.getResponse().getContentAsString(), "$.items.length()");
        assertThat(itemCount).isZero();
    }

    private void execute(Vector vector) throws Exception {
        resetVectorState(vector);
        Instant now = FIXED_NOW;
        Instant requestStart = startFor(vector.start(), now);
        int duration = durationFor(vector.duration());
        Instant blockedStart = vector.start().equals("now") ? now.minusSeconds(30) : requestStart;
        Instant blockedEnd = blockedStart.plusSeconds(duration * 60L + 60);

        if (vector.quota().equals("at")) {
            for (UUID vehicleId : quotaVehicles) {
                insertBooking(
                        vehicleId, org.defaultDepartment(), otherHubId, blockedStart, blockedEnd);
            }
        }
        if (vector.timeFree().equals("blocked")) {
            UUID blockedDepartment = db.department(org.id(), "Blocked " + vector.row());
            db.system(() -> {
                jdbc.sql("UPDATE department SET quota = 5 WHERE id = ?")
                        .param(blockedDepartment)
                        .update();
                return null;
            });
            insertBooking(firstVehicle, blockedDepartment, hubId, blockedStart, blockedEnd);
            if (vector.secondVehicle().equals("healthy")) {
                insertBooking(secondVehicle, blockedDepartment, hubId, blockedStart, blockedEnd);
            }
        }

        int before = committedCount();
        int foreignBefore = committedCount(otherOrg.id());
        UUID requestedHub = vector.hubOwner().equals("foreign") ? foreignHubId : hubId;
        String requestStartText = vector.start().equals("now") ? "now" : requestStart.toString();
        String key = "pict-" + vector.row();
        MvcResult result =
                mvc.perform(
                                post("/api/v1/bookings")
                                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                                        .header("Idempotency-Key", key)
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(
                                                """
                                                {"hubId":"%s","type":"%s","start":"%s","durationMinutes":%d}
                                                """
                                                        .formatted(
                                                                requestedHub,
                                                                vector.requestedType(),
                                                                requestStartText,
                                                                duration)))
                        .andReturn();
        int status = result.getResponse().getStatus();
        String body = result.getResponse().getContentAsString();
        Set<String> allowedFaults = expectedFaults(vector);

        if (!allowedFaults.isEmpty()) {
            assertThat(status).as("PICT row %s (%s)", vector.row(), vector).isIn(404, 409, 422);
            String code = JsonPath.read(body, "$.code");
            assertThat(code)
                    .as("PICT row %s (%s)", vector.row(), vector)
                    .isIn(allowedFaults.toArray(String[]::new));
        } else {
            assertThat(status).as("PICT row %s (%s)", vector.row(), vector).isEqualTo(201);
            String chosen = JsonPath.read(body, "$.vehicle.id");
            assertThat(chosen)
                    .as("PICT row %s chose an eligible vehicle", vector.row())
                    .isIn(eligibleVehicleIds(vector).toArray(String[]::new));
        }

        assertThat(committedCount())
                .as("PICT row %s changes storage only on 201", vector.row())
                .isEqualTo(before + (status == 201 ? 1 : 0));
        assertThat(committedCount(otherOrg.id()))
                .as("PICT row %s leaves the foreign tenant unchanged", vector.row())
                .isEqualTo(foreignBefore);
        if (vector.hubOwner().equals("foreign")) {
            assertThat(body)
                    .as("PICT row %s does not disclose the foreign organization", vector.row())
                    .doesNotContain(otherOrg.id().toString(), "PICT Foreign Org");
        }
    }

    private void resetVectorState(Vector vector) {
        db.system(() -> {
            jdbc.sql("DELETE FROM booking WHERE organization_id = ?").param(org.id()).update();
            jdbc.sql("DELETE FROM vehicle_telemetry_state WHERE vehicle_id IN (?, ?)")
                    .params(firstVehicle, secondVehicle)
                    .update();
            jdbc.sql("UPDATE department SET quota = 5 WHERE id = ?")
                    .param(org.defaultDepartment())
                    .update();
            jdbc.sql(
                            "UPDATE vehicle SET organization_id = ?, current_hub_id = ?, active = ?, state = ?, type = ? WHERE id = ?")
                    .params(
                            vector.allocation().equals("other_org") ? otherOrg.id() : org.id(),
                            vector.allocation().equals("other_org") ? foreignHubId : hubId,
                            vector.vehicleActive().equals("active"),
                            vector.vehicleState(),
                            vector.requestedType(),
                            firstVehicle)
                    .update();
            if (vector.allocation().equals("unallocated")) {
                jdbc.sql(
                                "UPDATE vehicle SET organization_id = NULL, current_hub_id = NULL WHERE id = ?")
                        .param(firstVehicle)
                        .update();
            }
            jdbc.sql(
                            "UPDATE vehicle SET organization_id = ?, current_hub_id = ?, active = ?, state = ?, type = ? WHERE id = ?")
                    .params(
                            org.id(),
                            hubId,
                            vector.secondVehicle().equals("healthy"),
                            "AVAILABLE",
                            vector.requestedType(),
                            secondVehicle)
                    .update();
            if (vector.battery().equals("below_min")
                    || vector.battery().equals("at_min")
                    || vector.battery().equals("high")) {
                int percent =
                        switch (vector.battery()) {
                            case "below_min" -> 19;
                            case "at_min" -> 20;
                            default -> 80;
                        };
                writeBattery(firstVehicle, percent);
            }
            if (vector.secondVehicle().equals("healthy")) {
                writeBattery(secondVehicle, 80);
            }
            return null;
        });
    }

    private void writeBattery(UUID vehicleId, int percent) {
        jdbc.sql(
                        "INSERT INTO vehicle_telemetry_state (vehicle_id, battery_percent, hub_id, locked, fault_codes, observed_at, received_at)"
                                + " VALUES (?, ?, ?, false, '{}', ?, ?)")
                .params(
                        vehicleId,
                        percent,
                        hubId.toString(),
                        Timestamp.from(FIXED_NOW.minus(10, ChronoUnit.SECONDS)),
                        Timestamp.from(FIXED_NOW.minus(10, ChronoUnit.SECONDS)))
                .update();
    }

    private Set<String> expectedFaults(Vector vector) {
        Set<String> faults = new HashSet<>();
        if (vector.start().equals("past") || vector.start().equals("beyond_horizon")) {
            faults.add("VALIDATION_FAILED");
        }
        if (vector.duration().equals("over_max")) {
            faults.add("MAX_DURATION");
        }
        if (vector.hubOwner().equals("foreign")) {
            faults.add("HUB_NOT_FOUND");
        }
        if (!faults.isEmpty()) {
            return faults;
        }
        if (vector.quota().equals("at")) {
            faults.add("QUOTA_EXCEEDED");
        }
        boolean firstUsable =
                vector.allocation().equals("own_org")
                        && vector.vehicleActive().equals("active")
                        && vector.vehicleState().equals("AVAILABLE")
                        && (!vector.start().equals("now")
                                || vector.battery().equals("at_min")
                                || vector.battery().equals("high"));
        boolean secondUsable = vector.secondVehicle().equals("healthy");
        if (!firstUsable && !secondUsable) {
            faults.add("VEHICLE_UNAVAILABLE");
        } else if (vector.timeFree().equals("blocked")) {
            faults.add("OVERLAP");
        }
        return faults;
    }

    private Set<String> eligibleVehicleIds(Vector vector) {
        Set<String> ids = new HashSet<>();
        if (vector.allocation().equals("own_org")
                && vector.vehicleActive().equals("active")
                && vector.vehicleState().equals("AVAILABLE")
                && (!vector.start().equals("now")
                        || vector.battery().equals("at_min")
                        || vector.battery().equals("high"))) {
            ids.add(firstVehicle.toString());
        }
        if (vector.secondVehicle().equals("healthy")) {
            ids.add(secondVehicle.toString());
        }
        return ids;
    }

    private int committedCount() {
        return committedCount(org.id());
    }

    private int committedCount(UUID organizationId) {
        return db.system(() ->
                jdbc.sql("SELECT count(*) FROM booking WHERE organization_id = ?")
                        .param(organizationId)
                        .query(Integer.class)
                        .single());
    }

    private void insertBooking(
            UUID vehicleId, UUID departmentId, UUID bookingHub, Instant start, Instant end) {
        insertBooking(org.id(), "pict-fixture", vehicleId, departmentId, bookingHub, start, end);
    }

    private UUID insertBooking(
            UUID organizationId,
            String subject,
            UUID vehicleId,
            UUID departmentId,
            UUID bookingHub,
            Instant start,
            Instant end) {
        UUID id = UUID.randomUUID();
        db.system(() -> {
            jdbc.sql(
                            "INSERT INTO booking (id, organization_id, department_id, subject, hub_id, destination_hub_id, vehicle_id, vehicle_type, status, cancel_reason, start_at, end_at, quota_end, blocked_until, no_show_deadline, rules_version, max_duration_min, min_battery_pct, no_show_min, deposit_cents, deposit_currency, client_request_id, request_fingerprint, created_at, status_changed_at, version)"
                                    + " VALUES (?, ?, ?, ?, ?, NULL, ?, 'ELECTRIC_BIKE', 'CONFIRMED', NULL, ?, ?, ?, ?, ?, 0, 120, 20, 15, 0, 'EUR', NULL, NULL, now(), NULL, 0)")
                    .params(
                            id,
                            organizationId,
                            departmentId,
                            subject,
                            bookingHub,
                            vehicleId,
                            Timestamp.from(start),
                            Timestamp.from(end),
                            Timestamp.from(end),
                            Timestamp.from(end.plusSeconds(600)),
                            Timestamp.from(
                                    start.plusSeconds(900).isBefore(end)
                                            ? start.plusSeconds(900)
                                            : end))
                    .update();
            return null;
        });
        return id;
    }

    private UUID createHub(Org owner, String name) {
        UUID id = UUID.randomUUID();
        db.system(() -> {
            jdbc.sql(
                            "INSERT INTO hub (id, organization_id, name, location, latitude, longitude, physical_capacity, version)"
                                    + " VALUES (?, ?, ?, 'Aveiro', 40.63, -8.65, 10, 0)")
                    .params(id, owner.id(), name + " " + id)
                    .update();
            return null;
        });
        return id;
    }

    private UUID register(UUID owner, UUID hub, String prefix, String type) {
        return fleet.registerIfAbsent(
                        prefix + "-" + UUID.randomUUID().toString().substring(0, 8),
                        type,
                        Map.of("model", "Synthetic PICT vehicle"),
                        owner,
                        hub)
                .id();
    }

    private static Instant startFor(String factor, Instant now) {
        return switch (factor) {
            case "now" -> now;
            case "future" -> now.plus(1, ChronoUnit.DAYS);
            case "horizon_limit" -> now.plus(30, ChronoUnit.DAYS);
            case "beyond_horizon" -> now.plus(30, ChronoUnit.DAYS).plusSeconds(1);
            case "past" -> now.minusSeconds(1);
            default -> throw new IllegalArgumentException("Unknown PICT start factor " + factor);
        };
    }

    private static int durationFor(String factor) {
        return switch (factor) {
            case "normal" -> 60;
            case "at_max" -> 120;
            case "over_max" -> 121;
            default -> throw new IllegalArgumentException("Unknown PICT duration factor " + factor);
        };
    }

    private static List<Vector> readVectors() throws Exception {
        List<String> lines =
                Files.readAllLines(
                        Path.of(
                                "../../specs/WW-30-booking/test-design/pict/results/wm30-refusal-matrix-pairwise.tsv"));
        List<Vector> vectors = new ArrayList<>();
        for (int index = 1; index < lines.size(); index++) {
            String[] cells = lines.get(index).split("\\t", -1);
            vectors.add(
                    new Vector(
                            index, cells[0], cells[1], cells[2], cells[3], cells[4], cells[5],
                            cells[6], cells[7], cells[8], cells[9], cells[10]));
        }
        return vectors;
    }
}
