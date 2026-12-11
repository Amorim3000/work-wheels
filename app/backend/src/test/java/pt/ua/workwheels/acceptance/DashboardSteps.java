package pt.ua.workwheels.acceptance;

import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.JsonPath;
import io.cucumber.datatable.DataTable;
import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.Environment;
import pt.ua.workwheels.maintenance.adapter.persistence.TicketEntity;
import pt.ua.workwheels.maintenance.adapter.persistence.TicketJpaRepository;
import pt.ua.workwheels.organization.api.TenantContext;
import pt.ua.workwheels.support.FleetTestConfiguration.VehicleFixtures;
import pt.ua.workwheels.support.TestTokens;

/**
 * Steps for WW-26. Every assertion reads the real HTTP response; vehicle state, active flag and
 * allocation are written through the repository because their own operations do not exist yet.
 * Client organizations are created through the real API with a unique name per scenario.
 */
public class DashboardSteps {
    private static final String FLEET = "/api/v1/dashboard/fleet";
    private static final String TICKETS = "/api/v1/dashboard/tickets";
    private final ApiClient api;
    private final VehicleFixtures vehicles;
    private final TicketJpaRepository storedTickets;
    private final Environment environment;
    private final Map<String, String> clients = new HashMap<>();
    private final Map<String, List<String>> vehiclesOfClient = new HashMap<>();
    private final List<String> concurrentReads = new ArrayList<>();
    private String before;

    @Autowired
    DashboardSteps(
            ApiClient api,
            VehicleFixtures vehicles,
            TicketJpaRepository storedTickets,
            Environment environment) {
        this.api = api;
        this.vehicles = vehicles;
        this.storedTickets = storedTickets;
        this.environment = environment;
    }

    @Given("a client organization {string}")
    public void clientOrganization(String alias) {
        String name = "Cucumber " + alias + " " + UUID.randomUUID().toString().substring(0, 8);
        HttpResponse<String> response =
                api.send("POST", "/api/v1/organizations", "{\"name\":\"" + name + "\"}");
        assertThat(response.statusCode()).as("precondition: %s", response.body()).isEqualTo(201);
        clients.put(alias, JsonPath.read(response.body(), "$.id"));
    }

    @Given("these vehicles:")
    public void theseVehicles(DataTable table) {
        for (Map<String, String> row : table.asMaps()) {
            String identifier = row.get("identifier");
            HttpResponse<String> response =
                    api.send(
                            "POST",
                            "/api/v1/vehicles",
                            "{\"identifier\":\""
                                    + identifier
                                    + "\",\"type\":\""
                                    + row.get("type")
                                    + "\",\"attributes\":{\"model\":\"Test-E1\"}}");
            assertThat(response.statusCode())
                    .as("precondition: registering %s: %s", identifier, response.body())
                    .isEqualTo(201);
            if (!"AVAILABLE".equals(row.get("state"))) {
                vehicles.setState(identifier, row.get("state"));
            }
            if ("yes".equals(row.get("active"))) {
                vehicles.setActive(identifier, true);
            }
            String client = row.get("client");
            if (!"none".equals(client)) {
                vehicles.allocate(identifier, UUID.fromString(clientId(client)));
                vehiclesOfClient.computeIfAbsent(client, c -> new ArrayList<>()).add(identifier);
            }
        }
    }

    private String clientId(String alias) {
        assertThat(clients).as("client organization %s was created", alias).containsKey(alias);
        return clients.get(alias);
    }

    @Given("I have read the fleet dashboard")
    public void readDashboardBefore() {
        before = okBody(api.send("GET", FLEET, null));
    }

    @Given("I have read the ticket panel")
    public void readTicketsBefore() {
        before = okBody(api.send("GET", TICKETS, null));
    }

    private static String okBody(HttpResponse<String> response) {
        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        return response.body();
    }

    @When("I open the fleet dashboard")
    public void openDashboard() {
        api.send("GET", FLEET, null);
    }

    @When("I open the fleet dashboard for client {string}")
    public void openForClient(String alias) {
        api.send("GET", FLEET + "?clientId=" + clientId(alias), null);
    }

    @When("I open the fleet dashboard for client {string} and type {string}")
    public void openForClientAndType(String alias, String type) {
        api.send("GET", FLEET + "?clientId=" + clientId(alias) + "&type=" + type, null);
    }

    @When("I open the ticket panel")
    public void openTickets() {
        api.send("GET", TICKETS, null);
    }

    private String body() {
        return api.last().body();
    }

    private static int number(String json, String path) {
        return ((Number) JsonPath.read(json, path)).intValue();
    }

    private static Map<String, Integer> states(String json) {
        Map<String, Integer> counts = new LinkedHashMap<>();
        List<Map<String, Object>> rows = JsonPath.read(json, "$.byState");
        rows.forEach(r -> counts.put((String) r.get("state"), (Integer) r.get("count")));
        return counts;
    }

    private Map<String, Object> clientRow(String alias) {
        List<Map<String, Object>> rows =
                JsonPath.read(body(), "$.clients[?(@.id == '" + clientId(alias) + "')]");
        assertThat(rows).as("row of client %s", alias).hasSize(1);
        return rows.get(0);
    }

    @Then("the dashboard counts {int} vehicles")
    public void total(int total) {
        assertThat(number(body(), "$.total")).isEqualTo(total);
    }

    @Then("the dashboard shows these state counts:")
    public void stateCounts(DataTable table) {
        Map<String, Integer> expected = new LinkedHashMap<>();
        table.asMaps().forEach(r -> expected.put(r.get("state"), Integer.valueOf(r.get("count"))));
        assertThat(states(body())).containsExactlyEntriesOf(expected);
    }

    @Then("the dashboard shows {int} active and {int} inactive vehicles")
    public void activeFlag(int active, int inactive) {
        assertThat(number(body(), "$.active")).isEqualTo(active);
        assertThat(number(body(), "$.inactive")).isEqualTo(inactive);
    }

    @Then("the dashboard shows {int} {string} and {int} {string} vehicles")
    public void types(int first, String firstType, int second, String secondType) {
        Map<String, Integer> counts = new HashMap<>();
        List<Map<String, Object>> rows = JsonPath.read(body(), "$.byType");
        rows.forEach(r -> counts.put((String) r.get("type"), (Integer) r.get("count")));
        assertThat(counts).containsEntry(firstType, first).containsEntry(secondType, second);
    }

    @Then("every lifecycle state is listed and the state counts add up to the total")
    public void statesAddUp() {
        Map<String, Integer> states = states(body());
        assertThat(states.keySet())
                .containsExactly("AVAILABLE", "RESERVED", "IN_USE", "MAINTENANCE", "RETIRED");
        assertThat(states.values().stream().mapToInt(Integer::intValue).sum())
                .isEqualTo(number(body(), "$.total"));
    }

    @Then("the active and inactive counts add up to the total")
    public void activeAddsUp() {
        assertThat(number(body(), "$.active") + number(body(), "$.inactive"))
                .isEqualTo(number(body(), "$.total"));
    }

    @Then("the dashboard lists only client {string}")
    public void onlyClient(String alias) {
        assertThat((List<String>) JsonPath.read(body(), "$.clients[*].id"))
                .containsExactly(clientId(alias));
    }

    @Then("unallocated vehicles are reported as excluded, not as 0")
    public void unallocatedExcluded() {
        assertThat((Object) JsonPath.read(body(), "$.unallocated")).isNull();
    }

    @Then("the unallocated count is {int} higher than before")
    public void unallocatedGrew(int delta) {
        assertThat(number(body(), "$.unallocated") - number(before, "$.unallocated"))
                .isEqualTo(delta);
    }

    @Then("the total is {int} higher than before")
    public void totalGrew(int delta) {
        assertThat(number(body(), "$.total") - number(before, "$.total")).isEqualTo(delta);
    }

    @Then("client {string} is highlighted as a shortage with {int} available vehicles")
    public void shortage(String alias, int available) {
        assertThat(clientRow(alias))
                .containsEntry("shortage", true)
                .containsEntry("available", available);
    }

    @Then("client {string} is not highlighted as a shortage")
    public void noShortage(String alias) {
        assertThat(clientRow(alias)).containsEntry("shortage", false);
    }

    // --- AC4 ---

    private TicketEntity ticketOf(String identifier) {
        UUID vehicleId = vehicles.stored(identifier).getId();
        return TenantContext.system(() ->
                storedTickets.findAll().stream()
                        .filter(t -> t.getVehicleId().equals(vehicleId))
                        .findFirst()
                        .orElseThrow());
    }

    @Given("the ticket of vehicle {string} has {int} minutes left of its {int} hour SLA")
    public void ticketAged(String identifier, int minutes, int hours) {
        UUID ticketId = ticketOf(identifier).getId();
        TenantContext.system(() -> {
            TicketEntity entity = storedTickets.findById(ticketId).orElseThrow();
            Instant deadline = Instant.now().plus(Duration.ofMinutes(minutes));
            entity.setDeadline(deadline);
            entity.setCreatedAt(deadline.minus(Duration.ofHours(hours)));
            return storedTickets.saveAndFlush(entity);
        });
    }

    @Given("the ticket of vehicle {string} is assigned to technician {string}")
    public void ticketAssigned(String identifier, String technician) {
        TicketEntity ticket = ticketOf(identifier);
        HttpResponse<String> response =
                api.send(
                        "PUT",
                        "/api/v1/tickets/" + ticket.getId() + "/assignee",
                        "{\"technician\":\""
                                + technician
                                + "\",\"version\":"
                                + ticket.getVersion()
                                + "}");
        assertThat(response.statusCode()).as("precondition: %s", response.body()).isEqualTo(200);
    }

    @Then(
            "the ticket panel shows {int} more open, {int} more unassigned and {int} more near-deadline tickets than before")
    public void ticketDeltas(int open, int unassigned, int near) {
        assertThat(number(body(), "$.open") - number(before, "$.open")).isEqualTo(open);
        assertThat(number(body(), "$.unassigned") - number(before, "$.unassigned"))
                .isEqualTo(unassigned);
        assertThat(number(body(), "$.nearDeadline") - number(before, "$.nearDeadline"))
                .isEqualTo(near);
    }

    // --- AC5 ---

    private HttpResponse<String> direct(HttpClient http, String method, String path, String json)
            throws IOException, InterruptedException {
        HttpRequest.Builder request =
                HttpRequest.newBuilder(
                                URI.create(
                                        "http://localhost:"
                                                + environment.getProperty("local.server.port")
                                                + path))
                        .header("Accept", "application/json")
                        .header("Authorization", "Bearer " + TestTokens.fleetManager());
        if (json == null) {
            request.GET();
        } else {
            request.header("Content-Type", "application/json")
                    .method(method, HttpRequest.BodyPublishers.ofString(json));
        }
        return http.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    @When(
            "blocking tickets are opened at the same time for every vehicle of client {string} while its dashboard is read")
    public void concurrentChanges(String alias) throws Exception {
        String path = FLEET + "?clientId=" + clientId(alias);
        HttpClient http = HttpClient.newHttpClient();
        List<String> identifiers = vehiclesOfClient.get(alias);
        ExecutorService pool = Executors.newFixedThreadPool(identifiers.size() + 2);
        CountDownLatch start = new CountDownLatch(1);
        AtomicBoolean writing = new AtomicBoolean(true);
        ConcurrentLinkedQueue<String> reads = new ConcurrentLinkedQueue<>();
        try {
            List<CompletableFuture<Integer>> writers = new ArrayList<>();
            for (String identifier : identifiers) {
                String vehicleId = vehicles.stored(identifier).getId().toString();
                writers.add(
                        CompletableFuture.supplyAsync(
                                () -> {
                                    try {
                                        start.await();
                                        return direct(
                                                        http,
                                                        "POST",
                                                        "/api/v1/tickets",
                                                        "{\"vehicleId\":\""
                                                                + vehicleId
                                                                + "\",\"kind\":\"REPAIR\",\"priority\":\"P1\","
                                                                + "\"blocking\":true,\"faultCategory\":\"BRAKES\","
                                                                + "\"description\":\"Concurrent\"}")
                                                .statusCode();
                                    } catch (Exception e) {
                                        throw new IllegalStateException(e);
                                    }
                                },
                                pool));
            }
            List<CompletableFuture<Void>> readers = new ArrayList<>();
            for (int r = 0; r < 2; r++) {
                readers.add(
                        CompletableFuture.runAsync(
                                () -> {
                                    try {
                                        start.await();
                                        do {
                                            reads.add(okBody(direct(http, "GET", path, null)));
                                        } while (writing.get());
                                    } catch (Exception e) {
                                        throw new IllegalStateException(e);
                                    }
                                },
                                pool));
            }
            start.countDown();
            for (CompletableFuture<Integer> writer : writers) {
                assertThat(writer.get(60, TimeUnit.SECONDS)).isEqualTo(201);
            }
            writing.set(false);
            for (CompletableFuture<Void> reader : readers) {
                reader.get(60, TimeUnit.SECONDS);
            }
        } finally {
            pool.shutdownNow();
        }
        concurrentReads.addAll(reads);
    }

    @Then("every read during the changes counted each of the {int} vehicles exactly once")
    public void everyReadCountedOnce(int count) {
        assertThat(concurrentReads).isNotEmpty();
        for (String json : concurrentReads) {
            Map<String, Integer> states = states(json);
            assertThat(number(json, "$.total")).isEqualTo(count);
            assertThat(states.get("AVAILABLE") + states.get("MAINTENANCE"))
                    .as("read %s", states)
                    .isEqualTo(count);
            assertThat(states.values().stream().mapToInt(Integer::intValue).sum()).isEqualTo(count);
        }
    }

    @Then("the dashboard for client {string} now shows {int} {string} and {int} {string} vehicles")
    public void nowShows(String alias, int first, String firstState, int second, String state2) {
        openForClient(alias);
        assertThat(api.last().statusCode()).isEqualTo(200);
        assertThat(states(body())).containsEntry(firstState, first).containsEntry(state2, second);
    }
}
