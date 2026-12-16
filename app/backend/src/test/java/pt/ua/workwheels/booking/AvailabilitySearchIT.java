package pt.ua.workwheels.booking;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;
import pt.ua.workwheels.fleet.api.FleetApi;
import pt.ua.workwheels.organization.api.Role;
import pt.ua.workwheels.support.OrganizationFixtures;
import pt.ua.workwheels.support.OrganizationFixtures.Org;
import pt.ua.workwheels.support.PostgresTestConfiguration;
import pt.ua.workwheels.support.TestJwtConfiguration;
import pt.ua.workwheels.support.TestTokens;

@SpringBootTest
@AutoConfigureMockMvc
@Import({PostgresTestConfiguration.class, TestJwtConfiguration.class})
class AvailabilitySearchIT {
    @Autowired MockMvc mvc;
    @Autowired JdbcClient jdbc;
    @Autowired TransactionTemplate tx;
    @Autowired FleetApi fleet;
    private OrganizationFixtures db;
    private Org org;
    private UUID hub;
    private String employeeToken;

    @BeforeEach
    void setUp() {
        db = new OrganizationFixtures(jdbc, tx);
        org = db.client("Search Org");
        hub = UUID.randomUUID();
        employeeToken =
                TestTokens.token(
                        db.member(org.id(), org.defaultDepartment(), Role.EMPLOYEE),
                        "work-wheels-employee");
        db.system(() -> {
            jdbc.sql(
                            "INSERT INTO hub (id, organization_id, name, location, latitude, longitude, physical_capacity, version) VALUES (?, ?, 'Search Hub', 'Aveiro', 40.6300, -8.6500, 10, 0)")
                    .params(hub, org.id())
                    .update();
            jdbc.sql("UPDATE department SET quota = 2 WHERE id = ?")
                    .param(org.defaultDepartment())
                    .update();
            jdbc.sql(
                            "INSERT INTO use_rules (organization_id, max_duration_minutes, min_battery_percent, turnaround_minutes, no_show_minutes, version, updated_at, updated_by) VALUES (?, 120, 20, 10, 15, 0, now(), NULL)")
                    .param(org.id())
                    .update();
            return null;
        });
    }

    private String path(String hubId, String start, String duration) {
        return "/api/v1/availability?hubId="
                + hubId
                + "&type=ELECTRIC_BIKE&start="
                + start
                + "&durationMinutes="
                + duration;
    }

    @Test
    void rejectsInvalidInputBeforeHubLookup() throws Exception {
        mvc.perform(
                        get(path(UUID.randomUUID().toString(), "yesterday", "0"))
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + employeeToken))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    }

    @Test
    void unknownHubReturnsNotFound() throws Exception {
        var start = Instant.now().plusSeconds(3600).toString();
        mvc.perform(
                        get(path(UUID.randomUUID().toString(), start, "30"))
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + employeeToken))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("HUB_NOT_FOUND"));
    }

    @Test
    void returnsQuotaLimitedAdvisoryResultWithoutCaching() throws Exception {
        long before =
                db.system(
                        () -> jdbc.sql("SELECT COUNT(*) FROM booking").query(Long.class).single());
        var start = Instant.now().plusSeconds(3600).toString();
        mvc.perform(
                        get(path(hub.toString(), start, "30"))
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + employeeToken))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.reason").value("QUOTA_EXCEEDED"))
                .andExpect(jsonPath("$.vehicles.length()").value(0));
        long after =
                db.system(
                        () -> jdbc.sql("SELECT COUNT(*) FROM booking").query(Long.class).single());
        assertEquals(before, after);
    }

    @Test
    void listsOnlyBookableFutureVehicleAndHidesInternalId() throws Exception {
        var identifier = "WW-AS-" + UUID.randomUUID().toString().substring(0, 8);
        fleet.registerIfAbsent(
                identifier, "ELECTRIC_BIKE", Map.of("model", "Model X"), org.id(), hub);
        var start = Instant.now().plusSeconds(7200).toString();
        mvc.perform(
                        get(path(hub.toString(), start, "30"))
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + employeeToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.vehicles[0].identifier").value(identifier))
                .andExpect(jsonPath("$.vehicles[0].batteryUnknown").value(true))
                .andExpect(jsonPath("$.vehicles[0].id").doesNotExist());
    }

    @Test
    void otherOrganizationHubHasSameNotFoundCodeAsUnknownHub() throws Exception {
        var db = new OrganizationFixtures(jdbc, tx);
        var other = db.client("Other Search Org");
        var otherHub = UUID.randomUUID();
        db.system(() -> {
            jdbc.sql(
                            "INSERT INTO hub (id, organization_id, name, location, latitude, longitude, physical_capacity, version) VALUES (?, ?, 'Hidden Hub', 'Aveiro', 40.6300, -8.6500, 10, 0)")
                    .params(otherHub, other.id())
                    .update();
            return null;
        });
        var start = Instant.now().plusSeconds(3600).toString();
        var unknown =
                mvc.perform(
                                get(path(UUID.randomUUID().toString(), start, "30"))
                                        .header(
                                                HttpHeaders.AUTHORIZATION,
                                                "Bearer " + employeeToken))
                        .andExpect(status().isNotFound())
                        .andReturn();
        var foreign =
                mvc.perform(
                                get(path(otherHub.toString(), start, "30"))
                                        .header(
                                                HttpHeaders.AUTHORIZATION,
                                                "Bearer " + employeeToken))
                        .andExpect(status().isNotFound())
                        .andExpect(jsonPath("$.code").value("HUB_NOT_FOUND"))
                        .andReturn();
        assertEquals(
                unknown.getResponse().getContentAsString(),
                foreign.getResponse().getContentAsString());
    }

    @Test
    void bookedVehicleIsFirstOfferedAtTheTurnaroundBoundary() throws Exception {
        var identifier = "WW-BUF-" + UUID.randomUUID().toString().substring(0, 8);
        fleet.registerIfAbsent(
                identifier, "ELECTRIC_BIKE", Map.of("model", "Model X"), org.id(), hub);
        var bookingStart =
                Instant.now().plusSeconds(7200).truncatedTo(java.time.temporal.ChronoUnit.MINUTES);
        mvc.perform(
                        post("/api/v1/bookings")
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + employeeToken)
                                .header("Idempotency-Key", UUID.randomUUID().toString())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        "{\"hubId\":\""
                                                + hub
                                                + "\",\"type\":\"ELECTRIC_BIKE\",\"start\":\""
                                                + bookingStart
                                                + "\",\"durationMinutes\":30}"))
                .andExpect(status().isCreated());
        mvc.perform(
                        get(path(
                                        hub.toString(),
                                        bookingStart.plusSeconds(39 * 60).toString(),
                                        "30"))
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + employeeToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.vehicles.length()").value(0))
                .andExpect(jsonPath("$.reason").value("NO_VEHICLE_AVAILABLE"))
                .andExpect(
                        jsonPath("$.alternatives.nextFreeStart.start")
                                .value(bookingStart.plusSeconds(40 * 60).toString()));
        mvc.perform(
                        get(path(
                                        hub.toString(),
                                        bookingStart.plusSeconds(40 * 60).toString(),
                                        "30"))
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + employeeToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.vehicles[0].identifier").value(identifier));
    }

    @Test
    void emptySearchSuggestsAnotherHubInTheSameOrganization() throws Exception {
        var firstIdentifier = "WW-ALT-" + UUID.randomUUID().toString().substring(0, 8);
        fleet.registerIfAbsent(
                firstIdentifier, "ELECTRIC_BIKE", Map.of("model", "Model X"), org.id(), hub);
        var otherHub = UUID.randomUUID();
        db.system(() -> {
            jdbc.sql(
                            "INSERT INTO hub (id, organization_id, name, location, latitude, longitude, physical_capacity, version) VALUES (?, ?, 'Other Hub', 'Aveiro', 40.6310, -8.6510, 10, 0)")
                    .params(otherHub, org.id())
                    .update();
            return null;
        });
        fleet.registerIfAbsent(
                "WW-ALT-" + UUID.randomUUID().toString().substring(0, 8),
                "ELECTRIC_BIKE",
                Map.of("model", "Model X"),
                org.id(),
                otherHub);
        var start =
                Instant.now().plusSeconds(7200).truncatedTo(java.time.temporal.ChronoUnit.MINUTES);
        mvc.perform(
                        post("/api/v1/bookings")
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + employeeToken)
                                .header("Idempotency-Key", UUID.randomUUID().toString())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        "{\"hubId\":\""
                                                + hub
                                                + "\",\"type\":\"ELECTRIC_BIKE\",\"start\":\""
                                                + start
                                                + "\",\"durationMinutes\":30}"))
                .andExpect(status().isCreated());
        mvc.perform(
                        get(path(hub.toString(), start.toString(), "30"))
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + employeeToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.reason").value("NO_VEHICLE_AVAILABLE"))
                .andExpect(
                        jsonPath("$.alternatives.otherHubs[0].hubId").value(otherHub.toString()));
    }

    @Test
    void staleBatteryIsUnknownForFutureAndExcludedForNow() throws Exception {
        var identifier = "WW-ST-" + UUID.randomUUID().toString().substring(0, 8);
        var vehicleId =
                fleet.registerIfAbsent(
                                identifier,
                                "ELECTRIC_BIKE",
                                Map.of("model", "Model X"),
                                org.id(),
                                hub)
                        .id();
        var staleAt = Instant.now().minusSeconds(120);
        var staleAtUtc = java.time.OffsetDateTime.ofInstant(staleAt, java.time.ZoneOffset.UTC);
        db.system(() -> {
            jdbc.sql(
                            "INSERT INTO vehicle_telemetry_state (vehicle_id, battery_percent, hub_id, locked, fault_codes, observed_at, received_at) VALUES (?, 80, ?, false, '{}', ?, ?)")
                    .params(vehicleId, hub.toString(), staleAtUtc, staleAtUtc)
                    .update();
            return null;
        });
        mvc.perform(
                        get(path(hub.toString(), Instant.now().plusSeconds(3600).toString(), "30"))
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + employeeToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.vehicles[0].identifier").value(identifier))
                .andExpect(jsonPath("$.vehicles[0].batteryUnknown").value(true))
                .andExpect(jsonPath("$.vehicles[0].batteryPercent").isEmpty());
        mvc.perform(
                        get(path(hub.toString(), "now", "30"))
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + employeeToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.vehicles.length()").value(0));
    }

    @Test
    void roleGateRejectsAnonymousAndNonEmployee() throws Exception {
        var start = Instant.now().plusSeconds(3600).toString();
        mvc.perform(get(path(hub.toString(), start, "30"))).andExpect(status().isUnauthorized());
        mvc.perform(
                        get(path(hub.toString(), start, "30"))
                                .header(
                                        HttpHeaders.AUTHORIZATION,
                                        "Bearer " + TestTokens.technician()))
                .andExpect(status().isForbidden());
    }
}
