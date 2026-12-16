package pt.ua.workwheels.booking;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import io.micrometer.core.instrument.MeterRegistry;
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
import pt.ua.workwheels.fleet.api.HubVehicles;
import pt.ua.workwheels.organization.api.Role;
import pt.ua.workwheels.organization.api.TenantContext;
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
    @Autowired HubVehicles hubVehicles;
    @Autowired MeterRegistry meters;
    private OrganizationFixtures db;
    private Org org;
    private UUID hub;
    private String employeeToken;
    private String clientManagerToken;

    @BeforeEach
    void setUp() {
        db = new OrganizationFixtures(jdbc, tx);
        org = db.client("Search Org");
        hub = UUID.randomUUID();
        employeeToken =
                TestTokens.token(
                        db.member(org.id(), org.defaultDepartment(), Role.EMPLOYEE),
                        "work-wheels-employee");
        clientManagerToken =
                TestTokens.token(
                        db.member(org.id(), org.defaultDepartment(), Role.CLIENT_MANAGER),
                        "work-wheels-client-manager");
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
        double before = outcomeCount("validation");
        mvc.perform(
                        get(path(UUID.randomUUID().toString(), "yesterday", "0"))
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + employeeToken))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.fields.length()").value(2))
                .andExpect(jsonPath("$.fields[0].field").value("durationMinutes"))
                .andExpect(jsonPath("$.fields[1].field").value("start"));
        assertEquals(before + 1, outcomeCount("validation"));
    }

    @Test
    void enforcesDurationAndStartBoundariesWithFieldErrors() throws Exception {
        var future = Instant.now().plusSeconds(3600).toString();
        mvc.perform(
                        get(path(hub.toString(), future, "120"))
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + employeeToken))
                .andExpect(status().isOk());
        mvc.perform(
                        get(path(hub.toString(), future, "0"))
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + employeeToken))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.fields[0].field").value("durationMinutes"));
        mvc.perform(
                        get(path(hub.toString(), future, "121"))
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + employeeToken))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("MAX_DURATION"))
                .andExpect(jsonPath("$.fields[0].field").value("durationMinutes"));
        mvc.perform(
                        get(path(hub.toString(), Instant.now().minusSeconds(10).toString(), "30"))
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + employeeToken))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.fields[0].field").value("start"));
        mvc.perform(
                        get(path(
                                        hub.toString(),
                                        Instant.now().plusSeconds(31L * 86_400).toString(),
                                        "30"))
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + employeeToken))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.fields[0].field").value("start"));
        mvc.perform(
                        get(path(
                                        hub.toString(),
                                        Instant.now()
                                                .plusSeconds(30L * 86_400)
                                                .minusSeconds(1)
                                                .toString(),
                                        "30"))
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + employeeToken))
                .andExpect(status().isOk());
        mvc.perform(
                        get(path(hub.toString(), "2030-01-01T12:00:00", "30"))
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + employeeToken))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.fields[0].field").value("start"));
    }

    @Test
    void unknownVehicleTypeReturnsFieldValidationErrorBeforeHubLookup() throws Exception {
        mvc.perform(
                        get("/api/v1/availability")
                                .param("hubId", UUID.randomUUID().toString())
                                .param("type", "UNKNOWN")
                                .param("start", Instant.now().plusSeconds(3600).toString())
                                .param("durationMinutes", "30")
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + employeeToken))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.fields[0].field").value("type"));
    }

    @Test
    void missingOrMalformedQueryParametersReturnFieldErrorsBeforeHubLookup() throws Exception {
        var start = Instant.now().plusSeconds(3600).toString();
        mvc.perform(
                        get("/api/v1/availability")
                                .param("type", "ELECTRIC_BIKE")
                                .param("start", start)
                                .param("durationMinutes", "30")
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + employeeToken))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.fields.length()").value(1))
                .andExpect(jsonPath("$.fields[0].field").value("hubId"));
        mvc.perform(
                        get("/api/v1/availability")
                                .param("hubId", UUID.randomUUID().toString())
                                .param("start", start)
                                .param("durationMinutes", "30")
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + employeeToken))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.fields.length()").value(1))
                .andExpect(jsonPath("$.fields[0].field").value("type"));
        mvc.perform(
                        get("/api/v1/availability")
                                .param("hubId", hub.toString())
                                .param("type", "ELECTRIC_BIKE")
                                .param("durationMinutes", "30")
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + employeeToken))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.fields.length()").value(1))
                .andExpect(jsonPath("$.fields[0].field").value("start"));
        mvc.perform(
                        get("/api/v1/availability")
                                .param("hubId", hub.toString())
                                .param("type", "ELECTRIC_BIKE")
                                .param("start", start)
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + employeeToken))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.fields.length()").value(1))
                .andExpect(jsonPath("$.fields[0].field").value("durationMinutes"));
        mvc.perform(
                        get(path(hub.toString(), start, "not-an-integer"))
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + employeeToken))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.fields[0].field").value("durationMinutes"));
    }

    @Test
    void unknownHubReturnsNotFound() throws Exception {
        double before = outcomeCount("hub_not_found");
        var start = Instant.now().plusSeconds(3600).toString();
        mvc.perform(
                        get(path(UUID.randomUUID().toString(), start, "30"))
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + employeeToken))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("HUB_NOT_FOUND"));
        assertEquals(before + 1, outcomeCount("hub_not_found"));
    }

    @Test
    void returnsQuotaLimitedAdvisoryResultWithoutCaching() throws Exception {
        double beforeQuotaOutcome = outcomeCount("quota");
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
        assertEquals(beforeQuotaOutcome + 1, outcomeCount("quota"));
    }

    @Test
    void listsOnlyBookableFutureVehicleAndHidesInternalId() throws Exception {
        double before = outcomeCount("found");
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
        assertEquals(before + 1, outcomeCount("found"));
    }

    @Test
    void searchAndBookingAgreeWhenThereAreNoConcurrentChanges() throws Exception {
        var identifier = "WW-AGREE-" + UUID.randomUUID().toString().substring(0, 8);
        fleet.registerIfAbsent(
                identifier, "ELECTRIC_BIKE", Map.of("model", "Model X"), org.id(), hub);
        var maintenanceVehicle =
                fleet.registerIfAbsent(
                                "WW-AGREE-MAINT-" + UUID.randomUUID().toString().substring(0, 8),
                                "ELECTRIC_BIKE",
                                Map.of("model", "Model X"),
                                org.id(),
                                hub)
                        .id();
        db.system(() -> {
            jdbc.sql("UPDATE vehicle SET state = 'MAINTENANCE' WHERE id = ?")
                    .param(maintenanceVehicle)
                    .update();
            return null;
        });
        var start = Instant.now().plusSeconds(10_800).toString();
        mvc.perform(
                        get(path(hub.toString(), start, "30"))
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + employeeToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.vehicles.length()").value(1))
                .andExpect(jsonPath("$.vehicles[0].identifier").value(identifier));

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
                        get(path(hub.toString(), start, "30"))
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + employeeToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.vehicles.length()").value(0))
                .andExpect(jsonPath("$.reason").value("NO_VEHICLE_AVAILABLE"));
    }

    @Test
    void knownVehicleTypeIsAvailableAcrossDepartmentsInTheMvp() throws Exception {
        var identifier = "WW-DEPT-" + UUID.randomUUID().toString().substring(0, 8);
        fleet.registerIfAbsent(
                identifier, "ELECTRIC_BIKE", Map.of("model", "Model X"), org.id(), hub);
        var anotherDepartment = db.department(org.id(), "No Type Eligibility");
        db.system(() -> {
            jdbc.sql("UPDATE department SET quota = 2 WHERE id = ?")
                    .param(anotherDepartment)
                    .update();
            return null;
        });
        var token =
                TestTokens.token(
                        db.member(org.id(), anotherDepartment, Role.EMPLOYEE),
                        "work-wheels-employee");

        mvc.perform(
                        get(path(hub.toString(), Instant.now().plusSeconds(3600).toString(), "30"))
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.vehicles[0].identifier").value(identifier));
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
    void searchNeverListsOrSuggestsVehiclesFromAnotherOrganization() throws Exception {
        db.system(() -> {
            jdbc.sql("UPDATE department SET quota = 100 WHERE id = ?")
                    .param(org.defaultDepartment())
                    .update();
            return null;
        });
        var localVehicle =
                fleet.registerIfAbsent(
                                "WW-LOCAL-" + UUID.randomUUID().toString().substring(0, 8),
                                "ELECTRIC_BIKE",
                                Map.of("model", "Local Model"),
                                org.id(),
                                hub)
                        .id();
        db.system(() -> {
            jdbc.sql("UPDATE vehicle SET state = 'MAINTENANCE' WHERE id = ?")
                    .param(localVehicle)
                    .update();
            return null;
        });
        var db = new OrganizationFixtures(jdbc, tx);
        var other = db.client("Foreign Availability Org");
        var foreignHub = UUID.randomUUID();
        db.system(() -> {
            jdbc.sql(
                            "INSERT INTO hub (id, organization_id, name, location, latitude, longitude, physical_capacity, version) VALUES (?, ?, 'Foreign Hub', 'Porto', 41.1496, -8.6109, 10, 0)")
                    .params(foreignHub, other.id())
                    .update();
            return null;
        });
        var foreignVehicle = "WW-FOREIGN-" + UUID.randomUUID().toString().substring(0, 8);
        fleet.registerIfAbsent(
                foreignVehicle,
                "ELECTRIC_BIKE",
                Map.of("model", "Foreign Model"),
                other.id(),
                foreignHub);

        var result =
                mvc.perform(
                                get(path(
                                                hub.toString(),
                                                Instant.now().plusSeconds(3600).toString(),
                                                "30"))
                                        .header(
                                                HttpHeaders.AUTHORIZATION,
                                                "Bearer " + employeeToken))
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.vehicles.length()").value(0))
                        .andExpect(jsonPath("$.reason").value("NO_VEHICLE_AVAILABLE"))
                        .andReturn()
                        .getResponse()
                        .getContentAsString();

        assertFalse(
                result.contains(foreignVehicle),
                "foreign organization vehicle leaked into search response");
        assertFalse(
                result.contains(foreignHub.toString()),
                "foreign organization hub leaked into alternatives");
    }

    @Test
    void availabilityFleetReadReturnsNoRowsWithoutTenantScope() {
        fleet.registerIfAbsent(
                "WW-RLS-" + UUID.randomUUID().toString().substring(0, 8),
                "ELECTRIC_BIKE",
                Map.of("model", "Scoped Model"),
                org.id(),
                hub);

        assertNull(TenantContext.current());
        Boolean bypassesRls =
                jdbc.sql(
                                "SELECT rolsuper OR rolbypassrls FROM pg_roles WHERE rolname = current_user")
                        .query(Boolean.class)
                        .single();
        assertFalse(bypassesRls, "availability tests must use an RLS-enforced database role");
        assertTrue(
                hubVehicles.candidates(hub, "ELECTRIC_BIKE").isEmpty(),
                "unscoped availability read must fail closed under row-level security");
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
        long alternativesBefore = alternativeTimerCount();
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
        mvc.perform(
                        get(path(otherHub.toString(), start.toString(), "30"))
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + employeeToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.vehicles.length()").value(1));
        assertTrue(
                alternativeTimerCount() > alternativesBefore,
                "the alternatives calculation must be timed");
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
        mvc.perform(
                        get(path(hub.toString(), start, "30"))
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + clientManagerToken))
                .andExpect(status().isForbidden());
        mvc.perform(
                        get(path(hub.toString(), start, "30"))
                                .header(
                                        HttpHeaders.AUTHORIZATION,
                                        "Bearer "
                                                + TestTokens.token(
                                                        "no-active-membership",
                                                        "work-wheels-employee")))
                .andExpect(status().isForbidden());
    }

    @Test
    void inventoryRouteIgnoresAvailabilitySearchParameters() throws Exception {
        var identifier = "WW-INV-" + UUID.randomUUID().toString().substring(0, 8);
        fleet.registerIfAbsent(
                identifier, "ELECTRIC_BIKE", Map.of("model", "Model X"), org.id(), hub);
        var start = Instant.now().plusSeconds(3600).toString();

        var inventory =
                mvc.perform(
                                get("/api/v1/vehicles")
                                        .header(
                                                HttpHeaders.AUTHORIZATION,
                                                "Bearer " + clientManagerToken))
                        .andExpect(status().isOk())
                        .andReturn()
                        .getResponse()
                        .getContentAsString();
        var withSearchParameters =
                mvc.perform(
                                get("/api/v1/vehicles")
                                        .param("hub", hub.toString())
                                        .param("type", "CARGO_BIKE")
                                        .param("start", start)
                                        .param("duration", "30")
                                        .header(
                                                HttpHeaders.AUTHORIZATION,
                                                "Bearer " + clientManagerToken))
                        .andExpect(status().isOk())
                        .andReturn()
                        .getResponse()
                        .getContentAsString();

        assertEquals(inventory, withSearchParameters);
    }

    private double outcomeCount(String outcome) {
        var counter =
                meters.find("workwheels.availability.searches").tag("outcome", outcome).counter();
        return counter == null ? 0 : counter.count();
    }

    private long alternativeTimerCount() {
        var timer =
                meters.find("workwheels.availability.alternatives").tag("outcome", "ok").timer();
        return timer == null ? 0 : timer.count();
    }
}
