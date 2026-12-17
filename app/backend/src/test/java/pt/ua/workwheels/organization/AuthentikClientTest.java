package pt.ua.workwheels.organization;

import static org.assertj.core.api.Assertions.assertThat;

import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * The Authentik client against a local HTTP server: wire format, authentication, and the
 * best-effort compensation call.
 */
class AuthentikClientTest {
    private final List<String> requests = new CopyOnWriteArrayList<>();
    private final List<String> bodies = new CopyOnWriteArrayList<>();
    private final AtomicInteger deleteStatus = new AtomicInteger(204);
    private final UUID invitation = UUID.randomUUID();
    private HttpServer server;
    private AuthentikClient client;

    @BeforeEach
    void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext(
                "/",
                exchange -> {
                    String path = exchange.getRequestURI().toString();
                    requests.add(
                            exchange.getRequestMethod()
                                    + " "
                                    + path
                                    + " auth="
                                    + exchange.getRequestHeaders().getFirst("Authorization"));
                    bodies.add(
                            new String(
                                    exchange.getRequestBody().readAllBytes(),
                                    StandardCharsets.UTF_8));
                    String json = "{}";
                    int status = 200;
                    if (path.startsWith("/api/v3/flows/instances/")) {
                        json = "{\"pk\":\"flow-pk\"}";
                    } else if (exchange.getRequestMethod().equals("POST")
                            && path.startsWith("/api/v3/stages/invitation/invitations/")) {
                        json = "{\"pk\":\"" + invitation + "\"}";
                        status = 201;
                    } else if (path.startsWith(
                            "/api/v3/stages/invitation/invitations/?name=ww-lost")) {
                        json = "{\"results\":[{\"pk\":\"" + invitation + "\"}]}";
                    } else if (path.startsWith("/api/v3/stages/invitation/invitations/?name=")) {
                        json = "{\"results\":[]}";
                    } else if (exchange.getRequestMethod().equals("DELETE")) {
                        status = deleteStatus.get();
                        json = "";
                    } else if (path.contains("uuid=sub-known")) {
                        json =
                                "{\"results\":[{\"uuid\":\"sub-known\",\"name\":\"Ana Known\",\"username\":\"known\"}]}";
                    } else if (path.contains("uuid=sub-ignored-filter")) {
                        json =
                                "{\"results\":[{\"uuid\":\"someone-else\",\"name\":\"Wrong Person\",\"username\":\"wrong\"}]}";
                    } else if (path.contains("uuid=sub-nameless")) {
                        json =
                                "{\"results\":[{\"uuid\":\"sub-nameless\",\"name\":\" \",\"username\":\"nameless\"}]}";
                    } else if (path.contains("email=known@example.test")
                            || path.contains("username=known")) {
                        json = "{\"results\":[{\"uuid\":\"sub-known\"}]}";
                    } else if (path.equals("/api/v3/core/users/?uuid=sub-active")) {
                        json =
                                "{\"results\":[{\"pk\":7,\"uuid\":\"sub-active\",\"is_active\":true}]}";
                    } else if (path.equals("/api/v3/core/users/?uuid=sub-off")) {
                        json =
                                "{\"results\":[{\"pk\":8,\"uuid\":\"sub-off\",\"is_active\":false}]}";
                    } else if (path.equals("/api/v3/core/users/?uuid=sub-unfiltered")) {
                        // An Authentik that ignored the filter: the first page of every user.
                        json =
                                "{\"results\":[{\"pk\":9,\"uuid\":\"someone-else\",\"is_active\":true}]}";
                    } else if (path.equals("/api/v3/core/users/?uuid=sub-not-a-list")) {
                        json = "{}";
                    } else if (path.startsWith("/api/v3/core/users/")) {
                        json = "{\"results\":[]}";
                    }
                    byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
                    exchange.getResponseHeaders().add("Content-Type", "application/json");
                    exchange.sendResponseHeaders(status, status == 204 ? -1 : bytes.length);
                    if (status != 204) {
                        exchange.getResponseBody().write(bytes);
                    }
                    exchange.close();
                });
        server.start();
        client =
                new AuthentikClient(
                        "http://127.0.0.1:" + server.getAddress().getPort(), "service-token");
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    @Test
    void createInvitationPostsTheFixedDataToTheEnrollmentFlowAndReturnsItsId() {
        UUID created =
                client.createInvitation(
                        "ww-1",
                        Instant.parse("2030-01-01T00:00:00Z"),
                        Map.of("email", "a@example.test"));

        assertThat(created).isEqualTo(invitation);
        assertThat(requests)
                .containsExactly(
                        "GET /api/v3/flows/instances/ww-invitation-enrollment/ auth=Bearer service-token",
                        "POST /api/v3/stages/invitation/invitations/ auth=Bearer service-token");
        assertThat(bodies.get(1))
                .contains(
                        "\"name\":\"ww-1\"",
                        "\"single_use\":true",
                        "\"flow\":\"flow-pk\"",
                        "a@example.test",
                        "2030-01-01T00:00:00Z");
    }

    @Test
    void disableUserFindsTheUserByUuidAndPatchesOnlyIsActive() {
        assertThat(client.disableUser("sub-active"))
                .isEqualTo(AuthentikClient.DisableResult.DISABLED);

        assertThat(requests)
                .containsExactly(
                        "GET /api/v3/core/users/?uuid=sub-active auth=Bearer service-token",
                        "PATCH /api/v3/core/users/7/ auth=Bearer service-token");
        assertThat(bodies.get(1)).isEqualTo("{\"is_active\":false}");
    }

    @Test
    void disableUserIsIdempotentAndReportsAUserThatDoesNotExist() {
        assertThat(client.disableUser("sub-off")).isEqualTo(AuthentikClient.DisableResult.DISABLED);
        assertThat(client.disableUser("sub-gone"))
                .isEqualTo(AuthentikClient.DisableResult.NO_SUCH_USER);
        assertThat(requests).noneMatch(r -> r.startsWith("PATCH"));
    }

    @Test
    void disableUserFailsClosedWhenTheUuidFilterIsIgnored() {
        // Security review 2026-12-12: never report "no such user" (sync DONE) for a user that
        // may still be active.
        org.assertj.core.api.Assertions.assertThatThrownBy(
                        () -> client.disableUser("sub-unfiltered"))
                .isInstanceOf(IllegalStateException.class);
        assertThat(requests).noneMatch(r -> r.startsWith("PATCH"));
    }

    @Test
    void disableUserKeepsTheSynchronizationPendingWhenTheAnswerIsNotAUserList() {
        org.assertj.core.api.Assertions.assertThatThrownBy(
                        () -> client.disableUser("sub-not-a-list"))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void deleteInvitationCallsTheInvitationEndpoint() {
        client.deleteInvitation(invitation);

        assertThat(requests)
                .containsExactly(
                        "DELETE /api/v3/stages/invitation/invitations/"
                                + invitation
                                + "/ auth=Bearer service-token");
    }

    @Test
    void aFailedDeletionNeverEscapesBecauseItIsOnlyACompensation() {
        deleteStatus.set(500);
        client.deleteInvitation(
                invitation); // already gone (404) or Authentik failing (500): the caller's outcome
        // must not change
        deleteStatus.set(404);
        client.deleteInvitation(invitation);
        server.stop(0);
        client.deleteInvitation(invitation); // Authentik unreachable

        assertThat(requests).hasSize(2);
    }

    @Test
    void deleteInvitationNamedFindsTheInvitationByNameAndDeletesIt() {
        client.deleteInvitationNamed("ww-lost");
        client.deleteInvitationNamed("ww-none");
        server.stop(0);
        client.deleteInvitationNamed("ww-lost"); // Authentik unreachable: never escapes

        assertThat(requests)
                .containsExactly(
                        "GET /api/v3/stages/invitation/invitations/?name=ww-lost auth=Bearer service-token",
                        "DELETE /api/v3/stages/invitation/invitations/"
                                + invitation
                                + "/ auth=Bearer service-token",
                        "GET /api/v3/stages/invitation/invitations/?name=ww-none auth=Bearer service-token");
    }

    @Test
    void userExistsChecksEmailAndUsername() {
        assertThat(client.userExists("known@example.test")).isTrue();
        assertThat(client.userExists("unknown@example.test")).isFalse();
        assertThat(requests)
                .anyMatch(r -> r.contains("email=unknown@example.test"))
                .anyMatch(r -> r.contains("username=unknown@example.test"));
    }

    @Test
    void userUuidReturnsTheImmutableSubjectOrNothing() {
        assertThat(client.userUuid("known")).isEqualTo(Optional.of("sub-known"));
        assertThat(client.userUuid("nobody")).isEmpty();
    }

    @Test
    void displayNameReadsTheNameOfTheUserWithThatUuid() {
        assertThat(client.displayName("sub-known")).contains("Ana Known");
        assertThat(requests)
                .containsExactly(
                        "GET /api/v3/core/users/?uuid=sub-known auth=Bearer service-token");
    }

    @Test
    void displayNameFallsBackToTheUsernameWhenTheNameIsBlankAndIsEmptyForAnUnknownUser() {
        assertThat(client.displayName("sub-nameless")).contains("nameless");
        assertThat(client.displayName("sub-missing")).isEmpty();
    }

    @Test
    void displayNameIgnoresAnAnswerForAnotherUserSoAnIgnoredFilterNeverGivesTheWrongName() {
        assertThat(client.displayName("sub-ignored-filter")).isEmpty();
    }
}
