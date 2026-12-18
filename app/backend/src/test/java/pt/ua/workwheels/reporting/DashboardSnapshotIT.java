package pt.ua.workwheels.reporting;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.jayway.jsonpath.JsonPath;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;
import pt.ua.workwheels.organization.Organizations;
import pt.ua.workwheels.organization.api.ClientDirectory;
import pt.ua.workwheels.organization.api.ClientOrganization;
import pt.ua.workwheels.support.FleetTestConfiguration;
import pt.ua.workwheels.support.FleetTestConfiguration.VehicleFixtures;
import pt.ua.workwheels.support.OrganizationFixtures;
import pt.ua.workwheels.support.PostgresTestConfiguration;
import pt.ua.workwheels.support.TestJwtConfiguration;
import pt.ua.workwheels.support.TestTokens;

/**
 * Jira AC5 for the whole answer (review finding W26-F-12): the client list and the vehicles are
 * read in one snapshot. A change committed by another transaction after the client list was read
 * and before the vehicles are read must not be half visible. Deterministic: the change is made at
 * exactly that point by a hook in the client directory, on another thread, and committed before the
 * dashboard goes on.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({
    PostgresTestConfiguration.class,
    TestJwtConfiguration.class,
    FleetTestConfiguration.class,
    DashboardSnapshotIT.Hook.class
})
class DashboardSnapshotIT {
    /** Runs, on another thread and to completion, right after the client list was read. */
    static final AtomicReference<Runnable> BETWEEN_READS = new AtomicReference<>();

    @TestConfiguration(proxyBeanMethods = false)
    static class Hook {
        @Bean
        @Primary
        ClientDirectory hookedDirectory(Organizations organizations) {
            return () -> {
                List<ClientOrganization> clients = organizations.clients();
                Runnable change = BETWEEN_READS.getAndSet(null);
                if (change != null) {
                    ExecutorService other = Executors.newSingleThreadExecutor();
                    try {
                        other.submit(change).get(30, TimeUnit.SECONDS);
                    } catch (Exception e) {
                        throw new IllegalStateException(e);
                    } finally {
                        other.shutdownNow();
                    }
                }
                return clients;
            };
        }
    }

    @Autowired private org.springframework.transaction.support.TransactionTemplate transaction;
    @Autowired private MockMvc mvc;
    @Autowired private VehicleFixtures vehicles;
    @Autowired private JdbcClient jdbcClient;
    @Autowired private TransactionTemplate tx;

    private final String fleet = TestTokens.fleetManager();

    private String dashboard() throws Exception {
        MockHttpServletResponse response =
                mvc.perform(get(DashboardApiIT.FLEET).header("Authorization", "Bearer " + fleet))
                        .andReturn()
                        .getResponse();
        assertThat(response.getStatus()).as(response.getContentAsString()).isEqualTo(200);
        return response.getContentAsString();
    }

    private static int number(String json, String path) {
        return ((Number) JsonPath.read(json, path)).intValue();
    }

    @Test
    void ac5AClientCreatedAndGivenAVehicleBetweenTheTwoReadsIsNotHalfCounted() throws Exception {
        String identifier = DashboardApiIT.unique("IT-SNAP");
        MockHttpServletResponse registered =
                mvc.perform(
                                post("/api/v1/vehicles")
                                        .header("Authorization", "Bearer " + fleet)
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(
                                                "{\"identifier\":\""
                                                        + identifier
                                                        + "\",\"type\":\"ELECTRIC_BIKE\",\"attributes\":{\"model\":\"M\"}}"))
                        .andReturn()
                        .getResponse();
        assertThat(registered.getStatus()).isEqualTo(201);
        String before = dashboard();
        // The organization tables have row-level security since V16, so the client is created in
        // the explicit system scope, as every other organization fixture is.
        AtomicReference<UUID> created = new AtomicReference<>();
        BETWEEN_READS.set(() -> {
            UUID id = new OrganizationFixtures(jdbcClient, tx).client("IT Snapshot").id();
            created.set(id);
            vehicles.allocate(identifier, id);
        });

        String during = dashboard();
        String after = dashboard();

        assertThat(BETWEEN_READS.get()).as("the hook ran").isNull();
        UUID client = created.get();
        // One snapshot from before the change: the vehicle is still unallocated, and it never
        // appears under an organization the answer does not list.
        assertThat(number(during, "$.total")).isEqualTo(number(before, "$.total"));
        assertThat(number(during, "$.unallocated")).isEqualTo(number(before, "$.unallocated"));
        assertThat(number(during, "$.otherOrganizations"))
                .isEqualTo(number(before, "$.otherOrganizations"));
        // The next answer sees the committed change as a whole.
        assertThat(DashboardApiIT.clientRow(after, client.toString())).containsEntry("total", 1);
        assertThat(number(after, "$.unallocated")).isEqualTo(number(before, "$.unallocated") - 1);
        assertThat(number(after, "$.otherOrganizations"))
                .isEqualTo(number(before, "$.otherOrganizations"));
    }
}
