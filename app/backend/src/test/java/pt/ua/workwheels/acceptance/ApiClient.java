package pt.ua.workwheels.acceptance;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import io.cucumber.spring.ScenarioScope;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

/** Thin HTTP driver for the running application. Holds the last response for the Then steps. */
@Component
@ScenarioScope
public class ApiClient {
    private final HttpClient http = HttpClient.newHttpClient();
    private final Environment environment;
    private String role;
    private HttpResponse<String> last;

    @Autowired
    ApiClient(Environment environment) {
        this.environment = environment;
    }

    /**
     * shortcut: no token is sent because authentication is not on main (gap G-05).
     * Upgrade: obtain a real token for the role here when the OIDC work merges.
     */
    void signInAs(String role) {
        this.role = role;
    }

    String role() {
        return role;
    }

    HttpResponse<String> send(String method, String path, String jsonBody) {
        String port = environment.getProperty("local.server.port");
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .header("Accept", "application/json");
        if (jsonBody == null) {
            request.method(method, HttpRequest.BodyPublishers.noBody());
        } else {
            request.header("Content-Type", "application/json")
                    .method(method, HttpRequest.BodyPublishers.ofString(jsonBody));
        }
        try {
            last = http.send(request.build(), HttpResponse.BodyHandlers.ofString());
            return last;
        } catch (IOException e) {
            throw new IllegalStateException("Request failed: " + method + " " + path, e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted: " + method + " " + path, e);
        }
    }

    HttpResponse<String> last() {
        return last;
    }
}
