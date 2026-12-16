package pt.ua.workwheels.organization;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/**
 * Backend-only Authentik admin API access. The service token never leaves the backend (and is never
 * logged).
 */
@Component
public class AuthentikClient {
    private static final tools.jackson.databind.json.JsonMapper JSON =
            tools.jackson.databind.json.JsonMapper.builder().build();
    private static final org.slf4j.Logger LOG =
            org.slf4j.LoggerFactory.getLogger(AuthentikClient.class);
    private final RestClient http;
    // PATCH (disable a user) only: HttpURLConnection has no PATCH. The JDK client is pinned to
    // HTTP/1.1 (no h2c upgrade) and gets a byte[] body, so it sends a fixed Content-Length.
    private final RestClient patch;

    AuthentikClient(
            @Value("${work-wheels.authentik.url}") String baseUrl,
            @Value("${work-wheels.authentik.token}") String token) {
        // HttpURLConnection: plain HTTP/1.1 with Content-Length. The JDK HttpClient's h2c
        // upgrade/chunked POST is rejected by Authentik.
        var factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(5));
        factory.setReadTimeout(Duration.ofSeconds(10));
        this.http =
                RestClient.builder()
                        .requestFactory(factory)
                        .baseUrl(baseUrl)
                        .defaultHeader("Authorization", "Bearer " + token)
                        .build();
        var jdk =
                new org.springframework.http.client.JdkClientHttpRequestFactory(
                        java.net.http.HttpClient.newBuilder()
                                .version(java.net.http.HttpClient.Version.HTTP_1_1)
                                .connectTimeout(Duration.ofSeconds(5))
                                .build());
        jdk.setReadTimeout(Duration.ofSeconds(10));
        this.patch =
                RestClient.builder()
                        .requestFactory(jdk)
                        .baseUrl(baseUrl)
                        .defaultHeader("Authorization", "Bearer " + token)
                        .build();
    }

    @SuppressWarnings("unchecked")
    public UUID createInvitation(String name, Instant expires, Map<String, Object> fixedData) {
        Map<String, Object> flow =
                http.get()
                        .uri("/api/v3/flows/instances/ww-invitation-enrollment/")
                        .retrieve()
                        .body(Map.class);
        Map<String, Object> created =
                http.post()
                        .uri("/api/v3/stages/invitation/invitations/")
                        .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                        .body(
                                JSON.writeValueAsString(
                                        Map.of(
                                                "name",
                                                name,
                                                "single_use",
                                                true,
                                                "expires",
                                                expires.toString(),
                                                "flow",
                                                flow.get("pk"),
                                                "fixed_data",
                                                fixedData)))
                        .retrieve()
                        .body(Map.class);
        return UUID.fromString((String) created.get("pk"));
    }

    /**
     * Best effort: used for expired invitations (unusable anyway) and to withdraw one whose local
     * row rolled back.
     */
    public void deleteInvitation(UUID invitation) {
        try {
            http.delete()
                    .uri("/api/v3/stages/invitation/invitations/{id}/", invitation)
                    .retrieve()
                    .toBodilessEntity();
        } catch (RuntimeException e) {
            // Already gone or Authentik unavailable. Best effort, but recorded: it is also the
            // rollback compensation, so a
            // failure here can leave a live invitation behind.
            LOG.warn("Could not delete Authentik invitation {}: {}", invitation, e.toString());
        }
    }

    /**
     * Best effort, for a create call whose response was lost: the invitation name is unique per
     * local invitation id.
     */
    @SuppressWarnings("unchecked")
    public void deleteInvitationNamed(String name) {
        try {
            Map<String, Object> page =
                    http.get()
                            .uri(b ->
                                    b.path("/api/v3/stages/invitation/invitations/")
                                            .queryParam("name", name)
                                            .build())
                            .retrieve()
                            .body(Map.class);
            for (Map<String, Object> found : (List<Map<String, Object>>) page.get("results")) {
                deleteInvitation(UUID.fromString((String) found.get("pk")));
            }
        } catch (RuntimeException e) {
            LOG.warn(
                    "Could not look up Authentik invitation {} to withdraw it: {}",
                    name,
                    e.toString());
        }
    }

    @SuppressWarnings("unchecked")
    public boolean userExists(String emailOrUsername) {
        for (String field : List.of("email", "username")) {
            Map<String, Object> page =
                    http.get()
                            .uri(b ->
                                    b.path("/api/v3/core/users/")
                                            .queryParam(field, emailOrUsername)
                                            .build())
                            .retrieve()
                            .body(Map.class);
            if (!((List<?>) page.get("results")).isEmpty()) {
                return true;
            }
        }
        return false;
    }

    /**
     * The user's immutable UUID (the token `sub`), looked up by username; used only to seed
     * demonstration identities.
     */
    @SuppressWarnings("unchecked")
    public Optional<String> userUuid(String username) {
        Map<String, Object> page =
                http.get()
                        .uri(b ->
                                b.path("/api/v3/core/users/")
                                        .queryParam("username", username)
                                        .build())
                        .retrieve()
                        .body(Map.class);
        return ((List<Map<String, Object>>) page.get("results"))
                .stream().findFirst().map(user -> (String) user.get("uuid"));
    }

    /** Outcome of a disable call, for the persistent synchronization state (WW-86 FR-012). */
    public enum DisableResult {
        /** The user is now (or already was) inactive in Authentik. */
        DISABLED,
        /** No Authentik user has this UUID: nobody can sign in with it, nothing left to do. */
        NO_SUCH_USER
    }

    /**
     * WW-86 FR-012: marks the user with this immutable UUID (the token {@code sub}) inactive, so it
     * can no longer sign in. Looked up by UUID, never by e-mail or username; idempotent (a second
     * call PATCHes the same value). Any HTTP or network failure propagates: the caller keeps the
     * synchronization pending and retries. Needs {@code authentik_core.view_user} and {@code
     * authentik_core.change_user} on the service account (blueprint).
     */
    @SuppressWarnings("unchecked")
    public DisableResult disableUser(String subject) {
        Map<String, Object> page =
                http.get()
                        .uri(b -> b.path("/api/v3/core/users/").queryParam("uuid", subject).build())
                        .retrieve()
                        .body(Map.class);
        List<Map<String, Object>> users =
                page == null ? null : (List<Map<String, Object>>) page.get("results");
        if (users == null) {
            // Not a user list: unknown is not "gone", so the synchronization stays pending.
            throw new IllegalStateException("Authentik sent no result list");
        }
        Optional<Map<String, Object>> user =
                users.stream().filter(u -> subject.equals(u.get("uuid"))).findFirst();
        if (user.isEmpty()) {
            if (!users.isEmpty()) {
                // Results that do not match mean the uuid filter was not applied: never report
                // the user as gone, keep the synchronization pending (fail closed).
                throw new IllegalStateException("Authentik ignored the uuid filter");
            }
            return DisableResult.NO_SUCH_USER;
        }
        if (Boolean.FALSE.equals(user.get().get("is_active"))) {
            return DisableResult.DISABLED;
        }
        patch.patch()
                .uri("/api/v3/core/users/{pk}/", user.get().get("pk"))
                .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                .body(
                        JSON.writeValueAsString(Map.of("is_active", false))
                                .getBytes(java.nio.charset.StandardCharsets.UTF_8))
                .retrieve()
                .toBodilessEntity();
        return DisableResult.DISABLED;
    }

    /**
     * The display name of the user with this immutable UUID (the token `sub`), or the username when
     * the name is blank; empty when no such user exists.
     */
    @SuppressWarnings("unchecked")
    public Optional<String> displayName(String uuid) {
        Map<String, Object> page =
                http.get()
                        .uri(b -> b.path("/api/v3/core/users/").queryParam("uuid", uuid).build())
                        .retrieve()
                        .body(Map.class);
        return ((List<Map<String, Object>>) page.get("results"))
                .stream()
                        // Only the user that was asked for: an answer for anyone else (for example
                        // a filter that the server ignored) must never give another person's name.
                        .filter(user -> uuid.equals(user.get("uuid")))
                        .findFirst()
                        .map(user -> {
                            Object name = user.get("name");
                            return name instanceof String n && !n.isBlank()
                                    ? n.strip()
                                    : (String) user.get("username");
                        });
    }
}
