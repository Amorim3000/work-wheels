package pt.ua.workwheels.reporting;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.jayway.jsonpath.JsonPath;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;
import pt.ua.workwheels.fleet.adapter.persistence.VehicleEntity;
import pt.ua.workwheels.fleet.adapter.persistence.VehicleJpaRepository;
import pt.ua.workwheels.organization.api.TenantContext;
import pt.ua.workwheels.support.FleetTestConfiguration;
import pt.ua.workwheels.support.FleetTestConfiguration.VehicleFixtures;
import pt.ua.workwheels.support.PostgresTestConfiguration;
import pt.ua.workwheels.support.TestJwtConfiguration;
import pt.ua.workwheels.support.TestTokens;

/**
 * Jira AC5 (US06 AC7): counts reflect the committed state after concurrent changes. Real
 * PostgreSQL, real HTTP stack, real ticket opening moving vehicles to maintenance while the
 * dashboard is read.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({PostgresTestConfiguration.class, TestJwtConfiguration.class, FleetTestConfiguration.class})
class DashboardConcurrencyIT {
    private static final int VEHICLES = 12;

    @Autowired private MockMvc mvc;
    @Autowired private VehicleFixtures vehicles;
    @Autowired private VehicleJpaRepository vehicleRows;
    @Autowired private TransactionTemplate transaction;

    private final String fleet = TestTokens.fleetManager();

    private MockHttpServletResponse send(String method, String path, String body) throws Exception {
        var request =
                "POST".equals(method)
                        ? post(path).contentType(MediaType.APPLICATION_JSON).content(body)
                        : get(path);
        return mvc.perform(request.header("Authorization", "Bearer " + fleet))
                .andReturn()
                .getResponse();
    }

    private String client() throws Exception {
        MockHttpServletResponse response =
                send(
                        "POST",
                        "/api/v1/organizations",
                        "{\"name\":\"" + DashboardApiIT.unique("IT Concurrency") + "\"}");
        assertThat(response.getStatus()).as(response.getContentAsString()).isEqualTo(201);
        return JsonPath.read(response.getContentAsString(), "$.id");
    }

    private String availableVehicle(String client) throws Exception {
        String identifier = DashboardApiIT.unique("IT-CON");
        MockHttpServletResponse response =
                send(
                        "POST",
                        "/api/v1/vehicles",
                        "{\"identifier\":\""
                                + identifier
                                + "\",\"type\":\"ELECTRIC_BIKE\",\"attributes\":{\"model\":\"M\"}}");
        assertThat(response.getStatus()).as(response.getContentAsString()).isEqualTo(201);
        vehicles.allocate(identifier, UUID.fromString(client));
        return identifier;
    }

    private String read(String client) throws Exception {
        MockHttpServletResponse response =
                send("GET", DashboardApiIT.FLEET + "?clientId=" + client, null);
        assertThat(response.getStatus()).as(response.getContentAsString()).isEqualTo(200);
        return response.getContentAsString();
    }

    @Test
    void ac5EveryReadDuringConcurrentChangesCountsEachVehicleOnceAndTheLastReadShowsTheChanges()
            throws Exception {
        String client = client();
        List<String> identifiers = new ArrayList<>();
        for (int i = 0; i < VEHICLES; i++) {
            identifiers.add(availableVehicle(client));
        }
        String ticketsBefore = send("GET", DashboardApiIT.TICKETS, null).getContentAsString();

        ExecutorService pool = Executors.newFixedThreadPool(VEHICLES + 4);
        CountDownLatch start = new CountDownLatch(1);
        AtomicBoolean writing = new AtomicBoolean(true);
        try {
            List<Future<Integer>> writers = new ArrayList<>();
            for (String identifier : identifiers) {
                String vehicleId = vehicles.stored(identifier).getId().toString();
                Callable<Integer> open =
                        () -> {
                            start.await();
                            return send(
                                            "POST",
                                            "/api/v1/tickets",
                                            "{\"vehicleId\":\""
                                                    + vehicleId
                                                    + "\",\"kind\":\"REPAIR\",\"priority\":\"P1\","
                                                    + "\"blocking\":true,\"faultCategory\":\"BRAKES\","
                                                    + "\"description\":\"Concurrent\"}")
                                    .getStatus();
                        };
                writers.add(pool.submit(open));
            }
            List<Future<List<Map<String, Integer>>>> readers = new ArrayList<>();
            for (int r = 0; r < 4; r++) {
                readers.add(
                        pool.submit(() -> {
                            start.await();
                            List<Map<String, Integer>> seen = new ArrayList<>();
                            do {
                                String json = read(client);
                                assertThat(((Number) JsonPath.read(json, "$.total")).intValue())
                                        .isEqualTo(VEHICLES);
                                seen.add(DashboardApiIT.byState(json));
                            } while (writing.get());
                            return seen;
                        }));
            }
            start.countDown();
            for (Future<Integer> writer : writers) {
                assertThat(writer.get(60, TimeUnit.SECONDS)).isEqualTo(201);
            }
            writing.set(false);
            int reads = 0;
            for (Future<List<Map<String, Integer>>> reader : readers) {
                for (Map<String, Integer> counts : reader.get(60, TimeUnit.SECONDS)) {
                    reads++;
                    // Each vehicle is in exactly one state: available or maintenance, never both or
                    // neither.
                    assertThat(counts.get("AVAILABLE") + counts.get("MAINTENANCE"))
                            .as("read %s", counts)
                            .isEqualTo(VEHICLES);
                    assertThat(counts.values().stream().mapToInt(Integer::intValue).sum())
                            .isEqualTo(VEHICLES);
                }
            }
            assertThat(reads).isPositive();
        } finally {
            pool.shutdownNow();
        }

        String after = read(client);
        assertThat(DashboardApiIT.byState(after))
                .containsEntry("AVAILABLE", 0)
                .containsEntry("MAINTENANCE", VEHICLES);
        assertThat(DashboardApiIT.clientRow(after, client)).containsEntry("shortage", true);
        String ticketsAfter = send("GET", DashboardApiIT.TICKETS, null).getContentAsString();
        assertThat(
                        ((Number) JsonPath.read(ticketsAfter, "$.open")).intValue()
                                - ((Number) JsonPath.read(ticketsBefore, "$.open")).intValue())
                .isEqualTo(VEHICLES);
    }

    @Test
    void ac5AnUncommittedChangeIsNotCountedAndTheCommittedOneIs() throws Exception {
        String client = client();
        String identifier = availableVehicle(client);
        CountDownLatch updated = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        ExecutorService other = Executors.newSingleThreadExecutor();
        try {
            Future<?> change =
                    other.submit(() ->
                            TenantContext.system(() ->
                                    transaction.execute(status -> {
                                        VehicleEntity row =
                                                vehicleRows
                                                        .findByIdentifier(identifier)
                                                        .orElseThrow();
                                        row.setState("MAINTENANCE");
                                        vehicleRows.saveAndFlush(row);
                                        updated.countDown();
                                        try {
                                            assertThat(release.await(30, TimeUnit.SECONDS))
                                                    .isTrue();
                                        } catch (InterruptedException e) {
                                            Thread.currentThread().interrupt();
                                            throw new IllegalStateException(e);
                                        }
                                        return null;
                                    })));
            assertThat(updated.await(30, TimeUnit.SECONDS)).isTrue();

            String during = read(client);
            release.countDown();
            change.get(30, TimeUnit.SECONDS);
            String afterCommit = read(client);

            assertThat(DashboardApiIT.byState(during))
                    .as("the open transaction is not visible")
                    .containsEntry("AVAILABLE", 1)
                    .containsEntry("MAINTENANCE", 0);
            assertThat(DashboardApiIT.byState(afterCommit))
                    .containsEntry("AVAILABLE", 0)
                    .containsEntry("MAINTENANCE", 1);
            assertThat(DashboardApiIT.clientRow(afterCommit, client))
                    .containsEntry("shortage", true);
        } finally {
            release.countDown();
            other.shutdownNow();
        }
    }

    /** A vehicle in a state, allocated to the client; returns its identifier. */
    private String vehicleIn(String client, String state) throws Exception {
        String identifier = availableVehicle(client);
        if (!"AVAILABLE".equals(state)) {
            vehicles.setState(identifier, state);
        }
        return identifier;
    }

    /**
     * Review finding W26-F-13: a check that a multi-statement read could fail. One writer swaps the
     * states of two vehicles inside one transaction, over and over, so at every committed point the
     * client has exactly 3 available, 3 in maintenance, 2 reserved and 2 in use. A read made of
     * several statements (per state, per client, or clients then vehicles) can see one half of a
     * swap and count 4 and 2; a one-snapshot read never does.
     */
    @Test
    void ac5EveryReadMatchesACommittedStateWhileStatesAreSwappedInTransactions() throws Exception {
        String client = client();
        List<String> available = new ArrayList<>();
        List<String> maintenance = new ArrayList<>();
        List<String> reserved = new ArrayList<>();
        List<String> inUse = new ArrayList<>();
        for (int i = 0; i < 3; i++) {
            available.add(vehicleIn(client, "AVAILABLE"));
            maintenance.add(vehicleIn(client, "MAINTENANCE"));
        }
        for (int i = 0; i < 2; i++) {
            reserved.add(vehicleIn(client, "RESERVED"));
            inUse.add(vehicleIn(client, "IN_USE"));
        }
        Map<String, Integer> expected =
                Map.of("AVAILABLE", 3, "RESERVED", 2, "IN_USE", 2, "MAINTENANCE", 3, "RETIRED", 0);

        AtomicBoolean writing = new AtomicBoolean(true);
        ExecutorService pool = Executors.newFixedThreadPool(4);
        try {
            Future<Integer> writer =
                    pool.submit(() -> {
                        int swaps = 0;
                        try {
                            for (int n = 0; n < 60; n++) {
                                int k = n % 3;
                                List<String> a = n % 2 == 0 ? available : reserved;
                                List<String> b = n % 2 == 0 ? maintenance : inUse;
                                String first = a.get(k % a.size());
                                String second = b.get(k % b.size());
                                TenantContext.system(() ->
                                        transaction.execute(status -> {
                                            VehicleEntity x =
                                                    vehicleRows
                                                            .findByIdentifier(first)
                                                            .orElseThrow();
                                            VehicleEntity y =
                                                    vehicleRows
                                                            .findByIdentifier(second)
                                                            .orElseThrow();
                                            String state = x.getState();
                                            x.setState(y.getState());
                                            vehicleRows.saveAndFlush(x);
                                            y.setState(state);
                                            vehicleRows.saveAndFlush(y);
                                            return null;
                                        }));
                                a.set(k % a.size(), second);
                                b.set(k % b.size(), first);
                                swaps++;
                            }
                        } finally {
                            writing.set(false);
                        }
                        return swaps;
                    });
            List<Future<List<Map<String, Integer>>>> readers = new ArrayList<>();
            for (int r = 0; r < 3; r++) {
                readers.add(
                        pool.submit(() -> {
                            List<Map<String, Integer>> seen = new ArrayList<>();
                            do {
                                seen.add(DashboardApiIT.byState(read(client)));
                            } while (writing.get());
                            return seen;
                        }));
            }
            assertThat(writer.get(60, TimeUnit.SECONDS)).isEqualTo(60);
            int reads = 0;
            for (Future<List<Map<String, Integer>>> reader : readers) {
                for (Map<String, Integer> counts : reader.get(60, TimeUnit.SECONDS)) {
                    reads++;
                    assertThat(counts)
                            .as("read %d", reads)
                            .containsExactlyInAnyOrderEntriesOf(expected);
                }
            }
            assertThat(reads).isPositive();
        } finally {
            pool.shutdownNow();
        }
    }
}
