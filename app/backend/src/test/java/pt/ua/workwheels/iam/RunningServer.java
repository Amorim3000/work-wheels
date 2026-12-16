package pt.ua.workwheels.iam;

import java.net.http.HttpResponse;
import java.time.Instant;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.support.TransactionTemplate;
import pt.ua.workwheels.organization.api.Role;
import pt.ua.workwheels.support.HttpBrowser;
import pt.ua.workwheels.support.HubFixtures;
import pt.ua.workwheels.support.OrganizationFixtures;
import pt.ua.workwheels.support.OrganizationFixtures.Org;
import pt.ua.workwheels.support.PostgresTestConfiguration;
import pt.ua.workwheels.support.StubIdentityProvider;
import pt.ua.workwheels.support.TestJwtConfiguration;
import pt.ua.workwheels.support.TestTokens;

/**
 * The running server with one person per role, each signed in twice: in a browser (the real
 * callback, cookie and CSRF token) and as a machine client (bearer token). Real HTTP, so paths
 * reach Tomcat and the firewall exactly as written.
 */
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        // No mail server here; the health route itself is under test, not the mail server.
        properties = "management.health.mail.enabled=false")
@Import({PostgresTestConfiguration.class, TestJwtConfiguration.class})
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
abstract class RunningServer {
    private static final UUID OPERATOR = UUID.fromString("bf1e5b18-4b4e-42df-874e-899838608531");
    private static final UUID OPERATIONS = UUID.fromString("b9d0a4dd-3527-4fdd-88e9-9291c503a0f1");
    private static final StubIdentityProvider IDP = new StubIdentityProvider();

    enum Mode {
        COOKIE,
        BEARER
    }

    /** Someone who is signed in both ways. */
    record Person(String subject, HttpBrowser browser, String csrf, String bearer) {}

    @DynamicPropertySource
    static void server(DynamicPropertyRegistry registry) {
        IDP.register(registry);
        PostgresTestConfiguration.register(registry);
    }

    @LocalServerPort private int port;
    @Autowired JdbcClient jdbc;
    @Autowired private TransactionTemplate tx;

    OrganizationFixtures db;
    HubFixtures hubs;
    Org orgA;
    Org orgB;
    final Map<Role, Person> people = new EnumMap<>(Role.class);

    @BeforeAll
    void everyRoleSignsIn() {
        db = new OrganizationFixtures(jdbc, tx);
        hubs = new HubFixtures(jdbc, tx);
        orgA = db.client("Access A");
        orgB = db.client("Access B");
        for (Role role : Role.values()) {
            String subject = role.name().toLowerCase() + "-" + UUID.randomUUID();
            switch (role) {
                case ADMIN -> db.admin(subject);
                case FLEET_MANAGER, TECHNICIAN -> db.member(subject, OPERATOR, OPERATIONS, role);
                default -> db.member(subject, orgA.id(), orgA.defaultDepartment(), role);
            }
            people.put(role, signIn(subject, role));
        }
    }

    Person signIn(String subject, Role... roles) {
        return signIn(anonymous(), subject, roles);
    }

    Person signIn(HttpBrowser browser, String subject, Role... roles) {
        String[] groups =
                java.util.Arrays.stream(roles)
                        .map(r -> "work-wheels-" + r.name().toLowerCase().replace('_', '-'))
                        .toArray(String[]::new);
        browser.signIn(IDP, subject, Instant.now(), Map.of("groups", List.of(groups)));
        return new Person(subject, browser, browser.csrfToken(), TestTokens.token(subject, groups));
    }

    HttpBrowser anonymous() {
        return new HttpBrowser(port);
    }

    /** A well-formed request of this person: the cookie mode sends the CSRF token. */
    HttpResponse<String> as(Person person, Mode mode, String method, String path, String body) {
        return as(person, mode, method, path, body, Map.of());
    }

    HttpResponse<String> as(
            Person person,
            Mode mode,
            String method,
            String path,
            String body,
            Map<String, String> extra) {
        Map<String, String> headers = new HashMap<>(extra);
        if (mode == Mode.BEARER) {
            headers.put("Authorization", "Bearer " + person.bearer());
            return anonymous().send(method, path, body, headers);
        }
        if (!method.equals("GET") && !method.equals("HEAD")) {
            headers.put("X-XSRF-TOKEN", person.csrf());
        }
        return person.browser().send(method, path, body, headers);
    }
}
