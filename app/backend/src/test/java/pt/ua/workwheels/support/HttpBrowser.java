package pt.ua.workwheels.support;

import com.jayway.jsonpath.JsonPath;
import java.net.HttpCookie;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * A browser reduced to what a session test needs: it keeps the cookies the server sets (and drops
 * the ones it expires), never follows a redirect by itself and sends no bearer token. Cookies are
 * explicit so that a test can read, keep and replay an old value.
 */
public final class HttpBrowser {
    private static final HttpClient HTTP =
            HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build();

    private final String base;
    private final Map<String, String> cookies = new HashMap<>();

    public HttpBrowser(int port) {
        this.base = "http://localhost:" + port;
    }

    /** The value of the session cookie, or null when the browser holds none. */
    public String session() {
        return cookies.get("ww_session");
    }

    public HttpBrowser withSession(String value) {
        cookies.put("ww_session", value);
        return this;
    }

    public HttpResponse<String> get(String path) {
        return send("GET", path, null, Map.of());
    }

    public HttpResponse<String> send(
            String method, String path, String json, Map<String, String> headers) {
        HttpRequest.Builder request =
                HttpRequest.newBuilder(URI.create(base + path))
                        .method(
                                method,
                                json == null
                                        ? HttpRequest.BodyPublishers.noBody()
                                        : HttpRequest.BodyPublishers.ofString(json));
        if (json != null) {
            request.header("Content-Type", "application/json");
        }
        headers.forEach(request::header);
        if (!cookies.isEmpty()) {
            request.header(
                    "Cookie",
                    String.join(
                            "; ",
                            cookies.entrySet().stream()
                                    .map(c -> c.getKey() + "=" + c.getValue())
                                    .toList()));
        }
        try {
            HttpResponse<String> response =
                    HTTP.send(request.build(), HttpResponse.BodyHandlers.ofString());
            store(response.headers().allValues("Set-Cookie"));
            return response;
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    private void store(List<String> setCookies) {
        for (String header : setCookies) {
            for (HttpCookie cookie : HttpCookie.parse(header)) {
                if (cookie.getMaxAge() == 0) {
                    cookies.remove(cookie.getName());
                } else {
                    cookies.put(cookie.getName(), cookie.getValue());
                }
            }
        }
    }

    public String csrfToken() {
        return JsonPath.read(get("/api/v1/csrf").body(), "$.token");
    }

    /** The whole sign-in, up to and including the callback; returns the callback's answer. */
    public HttpResponse<String> signIn(
            StubIdentityProvider idp,
            String subject,
            Instant signedInAt,
            Map<String, Object> claims) {
        String query = idp.authenticate(startSignIn(), subject, signedInAt, claims);
        return callback(query);
    }

    public String startSignIn() {
        return get("/oauth2/authorization/authentik")
                .headers()
                .firstValue("Location")
                .orElseThrow();
    }

    public HttpResponse<String> callback(String query) {
        return get("/login/oauth2/code/authentik?" + query);
    }
}
