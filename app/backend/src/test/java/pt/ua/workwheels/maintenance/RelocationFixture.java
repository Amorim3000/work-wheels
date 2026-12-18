package pt.ua.workwheels.maintenance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import com.jayway.jsonpath.JsonPath;
import java.util.List;
import java.util.UUID;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.support.TransactionTemplate;
import pt.ua.workwheels.support.HubFixtures;
import pt.ua.workwheels.support.TestTokens;

/**
 * WW-33 test support: two client organizations' hubs written as rows, every operation through the
 * real HTTP API, every assertion on persisted rows.
 */
class RelocationFixture {
    static final String RELOCATIONS = "/api/v1/relocations";
    static final String MINE = "/api/v1/technician/tickets";

    final MockMvc mvc;
    final JdbcClient jdbc;
    final HubFixtures fx;
    final String manager = TestTokens.fleetManager(); // ines.duarte
    final String carlos = TestTokens.technician(); // carlos.mendes
    final String bruno = TestTokens.token("bruno.sousa", "work-wheels-technician");

    /** Organization with hubs north (origin) and south (destination), 10 places each. */
    final UUID org;

    final UUID north;
    final UUID south;

    RelocationFixture(MockMvc mvc, JdbcClient jdbc, TransactionTemplate tx) {
        this.mvc = mvc;
        this.jdbc = jdbc;
        this.fx = new HubFixtures(jdbc, tx);
        this.org = fx.clientOrganization("Relocation");
        this.north = fx.hub(org, "North", 10);
        this.south = fx.hub(org, "South", 10);
    }

    record Answer(int status, String body) {
        String code() {
            return JsonPath.read(body, "$.code");
        }

        <T> T read(String path) {
            return JsonPath.read(body, path);
        }
    }

    Answer send(MockHttpServletRequestBuilder request, String token, String body) {
        try {
            if (token != null) {
                request.header("Authorization", "Bearer " + token);
            }
            if (body != null) {
                request.contentType(MediaType.APPLICATION_JSON).content(body);
            }
            MockHttpServletResponse response = mvc.perform(request).andReturn().getResponse();
            return new Answer(response.getStatus(), response.getContentAsString());
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    /** An available, active vehicle of the organization parked at the origin. */
    UUID parked() {
        return fx.vehicle(org, "AVAILABLE", true, north);
    }

    static String body(UUID vehicle, UUID origin, UUID destination) {
        return "{\"vehicleId\":\""
                + vehicle
                + "\",\"originHubId\":\""
                + origin
                + "\",\"destinationHubId\":\""
                + destination
                + "\",\"priority\":\"P2\",\"description\":\"Move it\"}";
    }

    Answer create(UUID vehicle, UUID origin, UUID destination) {
        return send(post(RELOCATIONS), manager, body(vehicle, origin, destination));
    }

    Answer assign(String ticket, long version, String technician) {
        return send(
                put("/api/v1/tickets/" + ticket + "/assignee"),
                manager,
                "{\"technician\":\"" + technician + "\",\"version\":" + version + "}");
    }

    /** Created north to south and assigned to carlos; the ticket is at version 1. */
    String assigned(UUID vehicle) {
        Answer created = create(vehicle, north, south);
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        String ticket = created.read("$.ticketId");
        Answer done = assign(ticket, 0, "carlos.mendes");
        assertThat(done.status()).as(done.body()).isEqualTo(200);
        return ticket;
    }

    Answer status(String ticket, String token, String status, long version) {
        return send(
                put(MINE + "/" + ticket + "/status"),
                token,
                "{\"status\":\"" + status + "\",\"version\":" + version + "}");
    }

    Answer start(String ticket) {
        return status(ticket, carlos, "IN_PROGRESS", 1);
    }

    Answer complete(String ticket) {
        return status(ticket, carlos, "RESOLVED", 2);
    }

    /** Assigned, then started: the vehicle is in transit. */
    String inTransit(UUID vehicle) {
        String ticket = assigned(vehicle);
        Answer started = start(ticket);
        assertThat(started.status()).as(started.body()).isEqualTo(200);
        return ticket;
    }

    Answer read(String ticket, String token) {
        return send(get(RELOCATIONS + "/" + ticket), token, null);
    }

    record Row(String state, boolean active, UUID organization, UUID hub, UUID transit) {}

    Row row(UUID vehicle) {
        return fx.system(() ->
                jdbc.sql(
                                "SELECT state, active, organization_id, current_hub_id, relocating_to_hub_id"
                                        + " FROM vehicle WHERE id = ?")
                        .param(vehicle)
                        .query((rs, n) ->
                                new Row(
                                        rs.getString(1),
                                        rs.getBoolean(2),
                                        rs.getObject(3, UUID.class),
                                        rs.getObject(4, UUID.class),
                                        rs.getObject(5, UUID.class)))
                        .single());
    }

    String ticketStatus(String ticket) {
        return fx.system(() ->
                jdbc.sql("SELECT status FROM maintenance_ticket WHERE id = ?")
                        .param(UUID.fromString(ticket))
                        .query(String.class)
                        .single());
    }

    /** Event types of the ticket's history, in version order. */
    List<String> history(String ticket) {
        return fx.system(() ->
                jdbc.sql(
                                "SELECT event_type FROM ticket_event WHERE ticket_id = ? ORDER BY ticket_version")
                        .param(UUID.fromString(ticket))
                        .query(String.class)
                        .list());
    }

    long tickets(UUID vehicle) {
        return fx.system(() ->
                jdbc.sql("SELECT count(*) FROM maintenance_ticket WHERE vehicle_id = ?")
                        .param(vehicle)
                        .query(Long.class)
                        .single());
    }

    long routes(UUID vehicle) {
        return fx.system(() ->
                jdbc.sql(
                                "SELECT count(*) FROM relocation_route r JOIN maintenance_ticket t ON t.id = r.ticket_id"
                                        + " WHERE t.vehicle_id = ?")
                        .param(vehicle)
                        .query(Long.class)
                        .single());
    }

    void sql(String statement, Object... params) {
        fx.system(() -> jdbc.sql(statement).params(params).update());
    }
}
