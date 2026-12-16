package pt.ua.workwheels.booking.availability;

import com.jayway.jsonpath.JsonPath;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.transaction.support.TransactionTemplate;
import pt.ua.workwheels.booking.availability.AvailabilityOracle.Hub;
import pt.ua.workwheels.booking.availability.AvailabilityOracle.Listed;
import pt.ua.workwheels.booking.availability.AvailabilityScenario.Bike;
import pt.ua.workwheels.booking.availability.AvailabilityScenario.Place;
import pt.ua.workwheels.booking.availability.AvailabilityScenario.Request;
import pt.ua.workwheels.booking.availability.AvailabilityScenario.Rules;
import pt.ua.workwheels.booking.availability.AvailabilityScenario.Slot;
import pt.ua.workwheels.organization.api.Role;
import pt.ua.workwheels.support.OrganizationFixtures;
import pt.ua.workwheels.support.OrganizationFixtures.Org;
import pt.ua.workwheels.support.TestTokens;

/**
 * A scenario stored in PostgreSQL in two fresh organizations, searched and booked over HTTP with a
 * signed token. Rows are written with SQL, never through the availability code. Vehicle identifiers
 * are unique across organizations, so each world adds its own suffix and removes it when reading.
 */
public class PostgresAvailabilityWorld implements AvailabilityWorld {
    public record Reply(int status, String body, MockHttpServletResponse raw) {
        public <T> T read(String path) {
            return JsonPath.read(body, path);
        }
    }

    private MockMvc mvc;
    private JdbcClient jdbc;
    private OrganizationFixtures db;
    private final String suffix = "-" + UUID.randomUUID().toString().substring(0, 8);
    public final Org own;
    public final Org foreign;
    public final UUID otherDepartment;
    public final String subject;
    public final Map<Place, UUID> hubs = new EnumMap<>(Place.class);
    public final List<UUID> bikes = new ArrayList<>();
    private final String token;

    public PostgresAvailabilityWorld(
            MockMvc mvc, JdbcClient jdbc, TransactionTemplate tx, AvailabilityScenario scenario) {
        this.mvc = mvc;
        this.jdbc = jdbc;
        this.db = new OrganizationFixtures(jdbc, tx);
        own = db.client("Hospital da Ria");
        foreign = db.client("Camara de Vale Verde");
        otherDepartment = db.department(own.id(), "Pediatrics");
        subject = db.member(own.id(), own.defaultDepartment(), Role.EMPLOYEE);
        token = employeeToken(subject);
        db.system(() -> {
            InMemoryAvailabilityWorld.OFFSETS.forEach((place, offset) ->
                    hubs.put(
                            place,
                            insertHub(
                                    place.name(),
                                    40.63 + offset,
                                    place.own() ? own.id() : foreign.id())));
            insertRules(own.id(), scenario.rules());
            insertRules(foreign.id(), Rules.DEFAULT);
            setQuota(own.defaultDepartment(), scenario.quota());
            setQuota(otherDepartment, 50);
            setQuota(foreign.defaultDepartment(), 50);
            for (Bike bike : scenario.bikes()) {
                bikes.add(insert(bike));
            }
            for (Slot slot : scenario.slots()) {
                insert(slot, scenario.bikes().get(slot.bike()));
            }
            return null;
        });
    }

    /** The same stored state, seen through a new application context. */
    void restarted(MockMvc newMvc, JdbcClient newJdbc, TransactionTemplate newTx) {
        mvc = newMvc;
        jdbc = newJdbc;
        db = new OrganizationFixtures(newJdbc, newTx);
    }

    public static String employeeToken(String subject) {
        return TestTokens.token(subject, "work-wheels-employee");
    }

    /** Runs fixture SQL in the explicit system scope, in one committed transaction. */
    public void sql(String statement, Object... params) {
        db.system(() -> jdbc.sql(statement).params(params).update());
    }

    public <T> T one(Class<T> type, String query, Object... params) {
        return db.system(() -> jdbc.sql(query).params(params).query(type).single());
    }

    public OrganizationFixtures fixtures() {
        return db;
    }

    public UUID insertHub(String name, double latitude, UUID organization) {
        UUID id = UUID.randomUUID();
        jdbc.sql(
                        "INSERT INTO hub (id, organization_id, name, location, latitude, longitude, physical_capacity, version) VALUES (?, ?, ?, 'Aveiro', ?, -8.65, 50, 0)")
                .params(id, organization, name, latitude)
                .update();
        return id;
    }

    private void insertRules(UUID organization, Rules rules) {
        jdbc.sql(
                        "INSERT INTO use_rules (organization_id, max_duration_minutes, min_battery_percent, turnaround_minutes, no_show_minutes, version, updated_at, updated_by) VALUES (?, ?, ?, ?, 15, 0, now(), NULL)")
                .params(organization, rules.maxDuration(), rules.minBattery(), rules.turnaround())
                .update();
    }

    private void setQuota(UUID department, int quota) {
        jdbc.sql("UPDATE department SET quota = ? WHERE id = ?").params(quota, department).update();
    }

    private UUID insert(Bike bike) {
        UUID id = UUID.randomUUID();
        UUID organization =
                bike.place() == Place.UNALLOCATED
                        ? null
                        : bike.place().own() ? own.id() : foreign.id();
        jdbc.sql(
                        "INSERT INTO vehicle (id, identifier, type, state, organization_id, version, active, current_hub_id, relocating_to_hub_id) VALUES (?, ?, ?, ?, ?, 0, ?, ?, ?)")
                .params(
                        id,
                        bike.name() + suffix,
                        bike.type(),
                        bike.state(),
                        organization,
                        bike.active(),
                        hubs.get(bike.place()),
                        bike.place() == Place.TRANSIT ? hubs.get(Place.REQUESTED) : null)
                .update();
        if (bike.reading() != null) {
            jdbc.sql(
                            "INSERT INTO vehicle_telemetry_state (vehicle_id, battery_percent, hub_id, locked, fault_codes, observed_at, received_at) VALUES (?, ?, 'any', false, '{}', ?, ?)")
                    .params(
                            id,
                            bike.reading().battery(),
                            secondsAgo(bike.reading().observedAge()),
                            secondsAgo(bike.reading().receivedAge()))
                    .update();
        }
        return id;
    }

    private static Timestamp secondsAgo(int age) {
        return Timestamp.from(AvailabilityScenario.NOW.minusSeconds(age));
    }

    private void insert(Slot slot, Bike bike) {
        boolean elsewhere = !bike.place().own();
        insertBooking(
                elsewhere ? foreign.id() : own.id(),
                elsewhere
                        ? foreign.defaultDepartment()
                        : slot.ownDepartment() ? own.defaultDepartment() : otherDepartment,
                hubs.get(elsewhere ? Place.FOREIGN : slot.bookedFrom()),
                bikes.get(slot.bike()),
                bike.type(),
                slot);
    }

    public UUID insertBooking(
            UUID organization, UUID department, UUID hub, UUID vehicle, String type, Slot slot) {
        UUID id = UUID.randomUUID();
        jdbc.sql(
                        """
                        INSERT INTO booking (id, organization_id, department_id, subject, hub_id, vehicle_id,
                            vehicle_type, status, cancel_reason, start_at, end_at, quota_end, blocked_until,
                            no_show_deadline, rules_version, max_duration_min, min_battery_pct, no_show_min,
                            deposit_cents, deposit_currency, created_at, status_changed_at)
                        VALUES (?, ?, ?, 'someone-else', ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 0, 120, 20, 15, 0, 'EUR', ?, ?)
                        """)
                .params(
                        id,
                        organization,
                        department,
                        hub,
                        vehicle,
                        type,
                        slot.status(),
                        slot.status().equals("CANCELLED") ? "USER" : null,
                        at(slot.start()),
                        at(slot.end()),
                        at(slot.end()),
                        at(slot.blockedUntil()),
                        at(slot.start()),
                        at(0),
                        slot.status().equals("CONFIRMED") ? null : at(0))
                .update();
        return id;
    }

    static Timestamp at(int minute) {
        return Timestamp.from(InMemoryAvailabilityWorld.at(minute));
    }

    // ---- requests ----------------------------------------------------------------------------

    @Override
    public SearchAnswer search(Request request) {
        Reply reply = get(request);
        if (reply.status() != 200) {
            throw new AssertionError("search failed: " + reply.status() + " " + reply.body());
        }
        List<Map<String, Object>> vehicles = reply.read("$.vehicles");
        List<Listed> listed =
                vehicles.stream()
                        .map(v -> {
                            Integer battery = (Integer) v.get("batteryPercent");
                            if (!v.get("batteryUnknown").equals(battery == null)) {
                                throw new AssertionError("contradictory battery view: " + v);
                            }
                            return new Listed(plain((String) v.get("identifier")), battery);
                        })
                        .toList();
        Map<String, Object> alternatives = reply.read("$.alternatives");
        return new SearchAnswer(
                reply.read("$.reason"), listed, next(alternatives), others(alternatives));
    }

    @Override
    public BookingAnswer book(Request request) {
        Reply reply = post(token, request);
        if (reply.status() == 201) {
            String vehicle =
                    one(
                            String.class,
                            "SELECT v.identifier FROM booking b JOIN vehicle v ON v.id = b.vehicle_id WHERE b.id = ?::uuid",
                            (String) reply.read("$.id"));
            return new BookingAnswer(true, plain(vehicle), null, null, List.of());
        }
        if (reply.status() != 409) {
            throw new AssertionError("booking failed: " + reply.status() + " " + reply.body());
        }
        Map<String, Object> problem = reply.read("$");
        @SuppressWarnings("unchecked")
        Map<String, Object> alternatives = (Map<String, Object>) problem.get("alternatives");
        return new BookingAnswer(
                false,
                null,
                (String) problem.get("code"),
                next(alternatives),
                others(alternatives));
    }

    public Reply get(Request request) {
        return get(
                token,
                Map.of(
                        "hubId",
                        hubs.get(Place.REQUESTED).toString(),
                        "type",
                        "ELECTRIC_BIKE",
                        "start",
                        InMemoryAvailabilityWorld.startOf(request),
                        "durationMinutes",
                        String.valueOf(request.duration())));
    }

    public Reply get(String bearer, Map<String, String> parameters) {
        var request = MockMvcRequestBuilders.get("/api/v1/availability");
        parameters.forEach(request::param);
        if (bearer != null) {
            request.header(HttpHeaders.AUTHORIZATION, "Bearer " + bearer);
        }
        return perform(request);
    }

    public Reply post(String bearer, Request request) {
        return perform(
                MockMvcRequestBuilders.post("/api/v1/bookings")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + bearer)
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(
                                """
                                {"hubId":"%s","type":"ELECTRIC_BIKE","start":"%s","durationMinutes":%d}
                                """
                                        .formatted(
                                                hubs.get(Place.REQUESTED),
                                                InMemoryAvailabilityWorld.startOf(request),
                                                request.duration())));
    }

    private Reply perform(MockHttpServletRequestBuilder request) {
        try {
            MockHttpServletResponse response = mvc.perform(request).andReturn().getResponse();
            return new Reply(response.getStatus(), response.getContentAsString(), response);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    public String token() {
        return token;
    }

    /** The scenario's name of a vehicle identifier. */
    public String plain(String identifier) {
        return identifier.endsWith(suffix)
                ? identifier.substring(0, identifier.length() - suffix.length())
                : identifier;
    }

    private static NextStart next(Map<String, Object> alternatives) {
        if (alternatives == null || alternatives.get("nextFreeStart") == null) {
            return null;
        }
        @SuppressWarnings("unchecked")
        var next = (Map<String, Object>) alternatives.get("nextFreeStart");
        return new NextStart(
                InMemoryAvailabilityWorld.minute(Instant.parse((String) next.get("start"))),
                InMemoryAvailabilityWorld.minute(Instant.parse((String) next.get("end"))),
                (int) next.get("vehicleCount"));
    }

    private List<Hub> others(Map<String, Object> alternatives) {
        if (alternatives == null) {
            return List.of();
        }
        @SuppressWarnings("unchecked")
        var others = (List<Map<String, Object>>) alternatives.get("otherHubs");
        return others.stream()
                .map(o -> {
                    Place place =
                            hubs.entrySet().stream()
                                    .filter(e -> e.getValue().toString().equals(o.get("hubId")))
                                    .findFirst()
                                    .orElseThrow()
                                    .getKey();
                    return new Hub(place, (int) o.get("vehicleCount"));
                })
                .toList();
    }
}
