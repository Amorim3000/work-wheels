package pt.ua.workwheels.acceptance;

import io.cucumber.spring.ScenarioScope;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;
import pt.ua.workwheels.support.FleetTestConfiguration;
import pt.ua.workwheels.support.TestTokens;

/** Thin HTTP driver for the running application. Holds the last response for the Then steps. */
@Component
@ScenarioScope
public class ApiClient {
    private final HttpClient http = HttpClient.newHttpClient();
    private final Environment environment;
    private Persona persona;
    private String token;
    private HttpResponse<String> last;

    @Autowired
    ApiClient(Environment environment) {
        this.environment = environment;
    }

    /**
     * Test identities: real RS256-signed tokens minted by {@link TestTokens} and validated by the
     * production issuer/audience rules. They prove the API's authorization, not Authentik itself.
     */
    enum Persona {
        FLEET_MANAGER,
        EMPLOYEE,
        TECHNICIAN,
        OTHER_TECHNICIAN,
        CLIENT_MANAGER_OF_UNRELATED_ORGANIZATION,
        CLIENT_MANAGER_OF_OTHER_ORGANIZATION;

        String token() {
            return switch (this) {
                case FLEET_MANAGER -> TestTokens.fleetManager();
                case EMPLOYEE -> TestTokens.employee();
                case TECHNICIAN -> TestTokens.technician();
                case OTHER_TECHNICIAN -> TestTokens.token("bruno.sousa", "work-wheels-technician");
                case CLIENT_MANAGER_OF_UNRELATED_ORGANIZATION -> TestTokens.clientManager();
                case CLIENT_MANAGER_OF_OTHER_ORGANIZATION ->
                        FleetTestConfiguration.otherClientManagerToken();
            };
        }
    }

    void signInAs(Persona persona) {
        this.persona = persona;
        this.token = null;
    }

    /** Any signed test token (WW-105 personas of per-scenario organizations); null = anonymous. */
    void signInWithToken(String token) {
        this.persona = null;
        this.token = token;
    }

    /** {@code headers}: extra name and value pairs. */
    HttpResponse<String> send(String method, String path, String jsonBody, String... headers) {
        String port = environment.getProperty("local.server.port");
        HttpRequest.Builder request =
                HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                        .header("Accept", "application/json");
        if (token != null) {
            request.header("Authorization", "Bearer " + token);
        } else if (persona != null) {
            request.header("Authorization", "Bearer " + persona.token());
        }
        if (headers.length > 0) request.headers(headers);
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

    /** The response later Then steps read, when a step sent several requests (WW-23). */
    void setLast(HttpResponse<String> response) {
        this.last = response;
    }

    /** The bearer token of the signed-in caller, or null when anonymous. */
    String currentToken() {
        return persona != null ? persona.token() : token;
    }

    /**
     * A separate driver with the same server and the given token (concurrent calls, side reads).
     */
    ApiClient copyWithToken(String token) {
        ApiClient copy = new ApiClient(environment);
        copy.signInWithToken(token);
        return copy;
    }
}
