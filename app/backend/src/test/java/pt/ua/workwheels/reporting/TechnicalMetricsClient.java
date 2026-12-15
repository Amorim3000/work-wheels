package pt.ua.workwheels.reporting;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

/** Real HTTP against the running application, so that every servlet filter takes part. */
final class TechnicalMetricsClient {
    static final String METRICS = "/api/v1/reporting/technical-metrics";
    private static final HttpClient HTTP = HttpClient.newHttpClient();

    private TechnicalMetricsClient() {}

    static HttpResponse<String> get(int port, String path, String token) throws Exception {
        HttpRequest.Builder request =
                HttpRequest.newBuilder(URI.create("http://localhost:" + port + path));
        if (token != null) {
            request.header("Authorization", "Bearer " + token);
        }
        return HTTP.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }
}
