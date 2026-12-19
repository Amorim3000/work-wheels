package pt.ua.workwheels.support;

import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jwt.JWTClaimsSet;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import org.springframework.test.context.DynamicPropertyRegistry;

/**
 * The two endpoints of an OpenID provider the backend calls during a browser sign-in: the token
 * endpoint (single-use codes, PKCE checked) and the key set. It lets an integration test drive the
 * real callback of the running server, with a sign-in time the test chooses. It proves nothing
 * about Authentik; the Playwright suite does that.
 */
public final class StubIdentityProvider {
    private record Grant(
            String nonce, String challenge, Instant signedInAt, Map<String, Object> claims) {}

    private final HttpServer server;
    private final Map<String, Grant> codes = new ConcurrentHashMap<>();

    public StubIdentityProvider() {
        try {
            server =
                    HttpServer.create(
                            new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        server.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
        server.createContext("/jwks", StubIdentityProvider::keys);
        server.createContext("/token", this::token);
        server.start();
    }

    public void register(DynamicPropertyRegistry registry) {
        String base = "http://localhost:" + server.getAddress().getPort();
        registry.add("work-wheels.security.issuer-uri", () -> TestTokens.ISSUER);
        registry.add("work-wheels.security.token-uri", () -> base + "/token");
        registry.add("work-wheels.security.jwk-set-uri", () -> base + "/jwks");
    }

    /**
     * The person typed the right password: returns the query of the redirect to the callback.
     *
     * @param authorizationUrl the address the application sent the browser to
     */
    public String authenticate(
            String authorizationUrl,
            String subject,
            Instant signedInAt,
            Map<String, Object> claims) {
        Map<String, String> query = parameters(URI.create(authorizationUrl).getRawQuery());
        String code = UUID.randomUUID().toString();
        codes.put(
                code,
                new Grant(
                        query.get("nonce"),
                        query.get("code_challenge"),
                        signedInAt,
                        withSubject(claims, subject)));
        return "code="
                + code
                + "&state="
                + java.net.URLEncoder.encode(query.get("state"), StandardCharsets.UTF_8);
    }

    private static Map<String, Object> withSubject(Map<String, Object> claims, String subject) {
        Map<String, Object> all = new HashMap<>(claims);
        all.put("sub", subject);
        return all;
    }

    private static void keys(HttpExchange exchange) throws IOException {
        answer(
                exchange,
                200,
                new JWKSet(new RSAKey.Builder(TestTokens.PUBLIC_KEY).build()).toString());
    }

    private void token(HttpExchange exchange) throws IOException {
        Map<String, String> form =
                parameters(
                        new String(
                                exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
        Grant grant = codes.remove(form.getOrDefault("code", ""));
        if (grant == null
                || !challengeOf(form.getOrDefault("code_verifier", "")).equals(grant.challenge())) {
            answer(exchange, 400, "{\"error\":\"invalid_grant\"}");
            return;
        }
        Instant expiry = Instant.now().plusSeconds(300);
        JWTClaimsSet.Builder id =
                new JWTClaimsSet.Builder()
                        .issuer(TestTokens.ISSUER)
                        .audience(TestTokens.AUDIENCE)
                        .issueTime(Date.from(grant.signedInAt()))
                        .expirationTime(Date.from(expiry))
                        .claim("nonce", grant.nonce());
        grant.claims().forEach(id::claim);
        answer(
                exchange,
                200,
                "{\"access_token\":\"opaque-access-token\",\"token_type\":\"Bearer\",\"expires_in\":300,"
                        + "\"id_token\":\""
                        + TestTokens.sign(id.build())
                        + "\"}");
    }

    private static String challengeOf(String verifier) {
        try {
            return Base64.getUrlEncoder()
                    .withoutPadding()
                    .encodeToString(
                            MessageDigest.getInstance("SHA-256")
                                    .digest(verifier.getBytes(StandardCharsets.US_ASCII)));
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static Map<String, String> parameters(String encoded) {
        Map<String, String> result = new HashMap<>();
        for (String pair : encoded.split("&")) {
            int at = pair.indexOf('=');
            if (at > 0) {
                result.put(
                        pair.substring(0, at),
                        URLDecoder.decode(pair.substring(at + 1), StandardCharsets.UTF_8));
            }
        }
        return result;
    }

    private static void answer(HttpExchange exchange, int status, String json) throws IOException {
        byte[] body = json.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, body.length);
        try (var out = exchange.getResponseBody()) {
            out.write(body);
        }
    }
}
