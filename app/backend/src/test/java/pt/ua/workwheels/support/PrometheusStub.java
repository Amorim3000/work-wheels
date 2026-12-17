package pt.ua.workwheels.support;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.containing;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.options;

import com.github.tomakehurst.wiremock.WireMockServer;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;

/**
 * A stand-in for the Prometheus HTTP API (WW-117, RQ8), shared by the test JVM. It proves the HTTP
 * behaviour and the mapping to states, never PromQL (promtool does).
 */
public final class PrometheusStub {
    public static final WireMockServer SERVER = new WireMockServer(options().dynamicPort());

    static {
        SERVER.start();
        warmUp();
    }

    /**
     * The first exchange of a cold WireMock can take longer than the product's source timeout,
     * which would be read as an unavailable source.
     */
    private static void warmUp() {
        healthy();
        try (HttpClient client = HttpClient.newHttpClient()) {
            client.send(
                    HttpRequest.newBuilder(URI.create(SERVER.baseUrl() + "/api/v1/query?query=up"))
                            .build(),
                    HttpResponse.BodyHandlers.discarding());
        } catch (IOException e) {
            throw new IllegalStateException("The Prometheus stub does not answer", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private PrometheusStub() {}

    public static String baseUrl() {
        return SERVER.baseUrl();
    }

    /** Every reading with enough samples and coverage. */
    public static void healthy() {
        SERVER.resetAll();
        answer("", "1000");
        answer("histogram_quantile", "0.25");
        answer("server_error", "0.01");
        answer("clamp_max", "1");
    }

    /** Queries containing {@code fragment} get this value; a later answer wins. */
    public static void answer(String fragment, String value) {
        SERVER.stubFor(
                get(urlPathEqualTo("/api/v1/query"))
                        .withQueryParam("query", containing(fragment))
                        .willReturn(
                                aResponse()
                                        .withHeader("Content-Type", "application/json")
                                        .withBody(
                                                "{\"status\":\"success\",\"data\":{\"resultType\":"
                                                        + "\"vector\",\"result\":[{\"metric\":{},"
                                                        + "\"value\":[0,\""
                                                        + value
                                                        + "\"]}]}}")));
    }

    public static void down() {
        SERVER.resetAll();
        SERVER.stubFor(
                get(urlPathEqualTo("/api/v1/query")).willReturn(aResponse().withStatus(503)));
    }

    public static List<String> queries() {
        return SERVER.getAllServeEvents().stream()
                .map(event -> event.getRequest().queryParameter("query").firstValue())
                .toList();
    }
}
