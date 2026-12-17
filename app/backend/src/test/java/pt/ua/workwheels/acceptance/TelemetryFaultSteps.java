package pt.ua.workwheels.acceptance;

import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.JsonPath;
import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;
import pt.ua.workwheels.acceptance.ApiClient.Persona;
import pt.ua.workwheels.maintenance.application.TelemetryFaultTickets;
import pt.ua.workwheels.organization.api.TenantContext;
import pt.ua.workwheels.support.FleetTestConfiguration.VehicleFixtures;
import pt.ua.workwheels.telemetry.api.LatestTelemetryQuery;
import pt.ua.workwheels.telemetry.domain.IngestOutcome;
import pt.ua.workwheels.telemetry.domain.TelemetryIngestion;
import pt.ua.workwheels.telemetry.domain.VehicleObservation;

/**
 * Steps for WW-28. Readings enter through the telemetry ingestion port (the one every source uses,
 * ADR 0006); maintenance turns the waiting faults into tickets when the scenario says so (the
 * background runner is off in tests); the ticket is worked through the real API. Times are seconds
 * after a base instant one minute in the past, so "second 10" is the same instant for every step.
 */
public class TelemetryFaultSteps {
    private final ApiClient api;
    private final VehicleFixtures vehicles;
    private final TelemetryIngestion ingestion;
    private final TelemetryFaultTickets faults;
    private final LatestTelemetryQuery latest;
    private final JdbcClient jdbc;
    private final TransactionTemplate tx;
    private final Instant base = Instant.now().minusSeconds(60).truncatedTo(ChronoUnit.MILLIS);
    private VehicleObservation lastReading;
    private IngestOutcome lastOutcome;
    private Map<String, Object> ticket;

    @Autowired
    TelemetryFaultSteps(
            ApiClient api,
            VehicleFixtures vehicles,
            TelemetryIngestion ingestion,
            TelemetryFaultTickets faults,
            LatestTelemetryQuery latest,
            JdbcClient jdbc,
            TransactionTemplate tx) {
        this.api = api;
        this.vehicles = vehicles;
        this.ingestion = ingestion;
        this.faults = faults;
        this.latest = latest;
        this.jdbc = jdbc;
        this.tx = tx;
    }

    private IngestOutcome deliver(String identifier, int second, int battery, List<String> codes) {
        lastReading =
                new VehicleObservation(
                        identifier, base.plusSeconds(second), battery, "hub-001", true, codes);
        return ingestion.ingest(lastReading);
    }

    private static List<String> codes(String codes) {
        return Arrays.stream(codes.split(",")).map(String::strip).toList();
    }

    // --- readings ---

    @Given("telemetry reports fault codes {string} for vehicle {string} at second {int}")
    public void reportsFaults(String codes, String identifier, int second) {
        assertThat(deliver(identifier, second, 80, codes(codes))).isEqualTo(IngestOutcome.APPLIED);
    }

    @When(
            "a second telemetry source delivers fault codes {string} for vehicle {string} at second {int}")
    public void secondSource(String codes, String identifier, int second) {
        // An in-process adapter: it builds the observation and calls the same inbound port as MQTT.
        reportsFaults(codes, identifier, second);
    }

    @Given("telemetry reports vehicle {string} without faults at second {int}")
    public void reportsHealthy(String identifier, int second) {
        assertThat(deliver(identifier, second, 80, List.of())).isEqualTo(IngestOutcome.APPLIED);
    }

    @When("the same reading is delivered again")
    public void again() {
        ingestion.ingest(lastReading);
    }

    @When(
            "another reading at second {int} with a different battery reports fault codes {string} for vehicle {string}")
    public void sameTimestamp(int second, String codes, String identifier) {
        deliver(identifier, second, 50, codes(codes));
    }

    @When("an older reading at second {int} with fault codes {string} arrives for vehicle {string}")
    public void older(int second, String codes, String identifier) {
        lastOutcome = deliver(identifier, second, 80, codes(codes));
    }

    @Then("the reading is ignored as older than the stored one")
    public void ignoredAsStale() {
        assertThat(lastOutcome).isEqualTo(IngestOutcome.STALE);
    }

    @When("maintenance picks up the waiting telemetry faults")
    public void pickUp() {
        faults.processPending();
    }

    // --- tickets ---

    private List<Map<String, Object>> tickets(String identifier) {
        UUID id = vehicles.stored(identifier).getId();
        return TenantContext.system(() ->
                tx.execute(s ->
                        jdbc.sql(
                                        "SELECT id, priority, blocking, fault_category, status, created_by, created_at, deadline"
                                                + " FROM maintenance_ticket WHERE vehicle_id = :v")
                                .param("v", id)
                                .query()
                                .listOfRows()));
    }

    @Then("no ticket exists for vehicle {string}")
    public void noTicket(String identifier) {
        assertThat(tickets(identifier)).isEmpty();
    }

    @Then("vehicle {string} has exactly one unresolved ticket, opened by telemetry")
    public void oneTicket(String identifier) {
        List<Map<String, Object>> all = tickets(identifier);
        assertThat(all).hasSize(1);
        ticket = all.get(0);
        assertThat(ticket).containsEntry("created_by", "telemetry").containsEntry("status", "OPEN");
    }

    @Then(
            "that ticket has category {string}, priority {string}, blocking {word} and a deadline {int} hours after it was opened")
    public void ticketDetails(String category, String priority, String blocking, int hours) {
        assertThat(ticket)
                .containsEntry("fault_category", category)
                .containsEntry("priority", priority)
                .containsEntry("blocking", Boolean.parseBoolean(blocking));
        Instant opened = ((Timestamp) ticket.get("created_at")).toInstant();
        Instant deadline = ((Timestamp) ticket.get("deadline")).toInstant();
        assertThat(Duration.between(opened, deadline)).isEqualTo(Duration.ofHours(hours));
    }

    @When(
            "technician {string} is assigned the telemetry ticket of vehicle {string} and resolves it")
    public void assignAndResolve(String subject, String identifier) {
        oneTicket(identifier);
        String id = ticket.get("id").toString();
        api.signInAs(Persona.FLEET_MANAGER);
        api.send(
                "PUT",
                "/api/v1/tickets/" + id + "/assignee",
                "{\"technician\":\"" + subject + "\",\"version\":0}");
        assertThat(api.last().statusCode()).as(api.last().body()).isEqualTo(200);
        assertThat(subject).isEqualTo("carlos.mendes");
        api.signInAs(Persona.TECHNICIAN);
        api.send(
                "PUT",
                "/api/v1/technician/tickets/" + id + "/status",
                "{\"status\":\"IN_PROGRESS\",\"version\":1}");
        assertThat(api.last().statusCode()).as(api.last().body()).isEqualTo(200);
        long version = ((Number) JsonPath.read(api.last().body(), "$.ticket.version")).longValue();
        api.send(
                "PUT",
                "/api/v1/technician/tickets/" + id + "/status",
                "{\"status\":\"RESOLVED\",\"version\":" + version + "}");
        assertThat(api.last().statusCode()).as(api.last().body()).isEqualTo(200);
    }

    // --- stored reading ---

    @Then(
            "the stored reading of vehicle {string} is the one at second {int} with fault codes {string}")
    public void storedReading(String identifier, int second, String codes) {
        assertStored(identifier, second, codes(codes));
    }

    @Then("the stored reading of vehicle {string} is the one at second {int} with no fault codes")
    public void storedHealthy(String identifier, int second) {
        assertStored(identifier, second, List.of());
    }

    private void assertStored(String identifier, int second, List<String> codes) {
        UUID id = vehicles.stored(identifier).getId();
        var reading = TenantContext.system(() -> latest.findByVehicleId(id)).orElseThrow();
        assertThat(reading.observedAt()).isEqualTo(base.plusSeconds(second));
        assertThat(reading.faultCodes()).containsExactlyElementsOf(codes);
    }
}
