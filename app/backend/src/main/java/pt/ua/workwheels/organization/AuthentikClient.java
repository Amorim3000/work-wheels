package pt.ua.workwheels.organization;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/** Backend-only Authentik admin API access. The service token never leaves the backend (and is never logged). */
@Component
public class AuthentikClient {
    private final RestClient http;

    AuthentikClient(@Value("${work-wheels.authentik.url}") String baseUrl, @Value("${work-wheels.authentik.token}") String token) {
        this.http = RestClient.builder().baseUrl(baseUrl).defaultHeader("Authorization", "Bearer " + token).build();
    }

    @SuppressWarnings("unchecked")
    public UUID createInvitation(String name, Instant expires, Map<String, Object> fixedData) {
        Map<String, Object> flow = http.get().uri("/api/v3/flows/instances/ww-invitation-enrollment/").retrieve().body(Map.class);
        Map<String, Object> created = http.post().uri("/api/v3/stages/invitation/invitations/").body(Map.of(
                "name", name, "single_use", true, "expires", expires.toString(), "flow", flow.get("pk"), "fixed_data", fixedData))
                .retrieve().body(Map.class);
        return UUID.fromString((String) created.get("pk"));
    }

    @SuppressWarnings("unchecked")
    public boolean userExists(String emailOrUsername) {
        for (String field : List.of("email", "username")) {
            Map<String, Object> page = http.get().uri(b -> b.path("/api/v3/core/users/").queryParam(field, emailOrUsername).build())
                    .retrieve().body(Map.class);
            if (!((List<?>) page.get("results")).isEmpty()) {
                return true;
            }
        }
        return false;
    }

    /** The user's immutable UUID (the token `sub`), looked up by username; used only to seed demonstration identities. */
    @SuppressWarnings("unchecked")
    public Optional<String> userUuid(String username) {
        Map<String, Object> page = http.get().uri(b -> b.path("/api/v3/core/users/").queryParam("username", username).build())
                .retrieve().body(Map.class);
        return ((List<Map<String, Object>>) page.get("results")).stream().findFirst().map(user -> (String) user.get("uuid"));
    }
}
