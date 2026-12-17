package pt.ua.workwheels.booking;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.core.WireMockConfiguration;
import com.github.tomakehurst.wiremock.http.Fault;
import com.github.tomakehurst.wiremock.stubbing.Scenario;
import com.jayway.jsonpath.JsonPath;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.support.TransactionTemplate;
import pt.ua.workwheels.organization.api.Role;
import pt.ua.workwheels.support.HubFixtures;
import pt.ua.workwheels.support.OrganizationFixtures;
import pt.ua.workwheels.support.OrganizationFixtures.Org;
import pt.ua.workwheels.support.PostgresTestConfiguration;
import pt.ua.workwheels.support.TestJwtConfiguration;
import pt.ua.workwheels.support.TestTokens;

/** Same-booking start requests compete through the real API, PostgreSQL and Stripe HTTP client. */
@SpringBootTest(properties = "workwheels.booking.clock.interval-ms=3600000")
@AutoConfigureMockMvc
@Import({PostgresTestConfiguration.class, TestJwtConfiguration.class})
class StartConcurrencyIT {
    private static final WireMockServer STRIPE_STUB;

    static {
        STRIPE_STUB = new WireMockServer(WireMockConfiguration.options().dynamicPort());
        STRIPE_STUB.start();
    }

    @DynamicPropertySource
    static void stripeProperties(DynamicPropertyRegistry registry) {
        registry.add("work-wheels.billing.stripe.secret-key", () -> "sk_test_start_race");
        registry.add("work-wheels.billing.stripe.base-url", STRIPE_STUB::baseUrl);
        registry.add("work-wheels.billing.stub", () -> "true");
    }

    private record Response(int status, String body) {}

    @Autowired private MockMvc mvc;
    @Autowired private JdbcClient jdbc;
    @Autowired private TransactionTemplate tx;
    private OrganizationFixtures organizations;
    private Org org;
    private UUID hubId;
    private UUID vehicleId;
    private UUID bookingId;
    private String subject;
    private String token;

    @BeforeEach
    void setUp() {
        STRIPE_STUB.resetAll();
        organizations = new OrganizationFixtures(jdbc, tx);
        HubFixtures fixtures = new HubFixtures(jdbc, tx);
        org = organizations.client("WW-87 concurrent start");
        hubId = fixtures.hub(org.id(), "Start hub", 2);
        vehicleId = fixtures.vehicle(org.id(), "AVAILABLE", true, hubId);
        subject = organizations.member(org.id(), org.defaultDepartment(), Role.EMPLOYEE);
        token = TestTokens.token(subject, "work-wheels-employee");
        bookingId = UUID.randomUUID();
        Instant now = Instant.now().truncatedTo(ChronoUnit.MICROS);
        organizations.system(() -> {
            jdbc.sql(
                            "INSERT INTO vehicle_telemetry_state (vehicle_id, battery_percent, hub_id, locked, fault_codes, observed_at, received_at)"
                                    + " VALUES (?, 80, ?, false, '{}', ?, ?)")
                    .params(
                            vehicleId,
                            hubId.toString(),
                            Timestamp.from(now.minusSeconds(5)),
                            Timestamp.from(now.minusSeconds(5)))
                    .update();
            jdbc.sql(
                            "INSERT INTO booking (id, organization_id, department_id, subject, hub_id, vehicle_id, vehicle_type,"
                                    + " status, start_at, end_at, quota_end, blocked_until, no_show_deadline, rules_version,"
                                    + " max_duration_min, min_battery_pct, no_show_min, deposit_cents, deposit_currency, status_changed_at)"
                                    + " VALUES (?, ?, ?, ?, ?, ?, 'ELECTRIC_BIKE', 'CONFIRMED', ?, ?, ?, ?, ?, 0,"
                                    + " 120, 20, 15, 2500, 'EUR', NULL)")
                    .params(
                            bookingId,
                            org.id(),
                            org.defaultDepartment(),
                            subject,
                            hubId,
                            vehicleId,
                            Timestamp.from(now.minusSeconds(60)),
                            Timestamp.from(now.plusSeconds(1800)),
                            Timestamp.from(now.plusSeconds(1800)),
                            Timestamp.from(now.plusSeconds(1860)),
                            Timestamp.from(now.plusSeconds(900)))
                    .update();
            return null;
        });
        STRIPE_STUB.stubFor(
                com.github.tomakehurst.wiremock.client.WireMock.post(
                                urlEqualTo("/v1/payment_intents"))
                        .willReturn(
                                okJson(
                                        "{\"id\":\"pi_start_race\",\"status\":\"requires_payment_method\",\"amount\":2500}")));
        STRIPE_STUB.stubFor(
                com.github.tomakehurst.wiremock.client.WireMock.post(
                                urlEqualTo("/v1/payment_intents/pi_start_race/confirm"))
                        .willReturn(
                                okJson(
                                        "{\"id\":\"pi_start_race\",\"status\":\"requires_capture\",\"amount\":2500}")));
    }

    @Test
    void simultaneousStartsForOneBookingCreateOneTripAndOneProviderHold() throws Exception {
        ExecutorService callers = Executors.newFixedThreadPool(2);
        try {
            CyclicBarrier start = new CyclicBarrier(2);
            Future<Response> first = callers.submit(() -> requestStart(start));
            Future<Response> second = callers.submit(() -> requestStart(start));
            Response[] responses = {
                first.get(20, TimeUnit.SECONDS), second.get(20, TimeUnit.SECONDS)
            };

            long created =
                    java.util.Arrays.stream(responses).filter(r -> r.status() == 201).count();
            assertThat(created).isEqualTo(1);
            assertThat(java.util.Arrays.stream(responses).map(Response::status).toList())
                    .allSatisfy(status -> assertThat(status).isIn(200, 201, 409));
            for (Response response : responses) {
                if (response.status() == 409)
                    assertThat((String) JsonPath.read(response.body(), "$.code"))
                            .isIn("PAYMENT_PENDING", "ACTIVE_TRIP_EXISTS");
            }

            String[] committed =
                    organizations.system(() ->
                            new String[] {
                                jdbc.sql(
                                                "SELECT count(*)::text FROM trip WHERE booking_id=? AND status='IN_PROGRESS'")
                                        .param(bookingId)
                                        .query(String.class)
                                        .single(),
                                jdbc.sql("SELECT status FROM booking WHERE id=?")
                                        .param(bookingId)
                                        .query(String.class)
                                        .single(),
                                jdbc.sql("SELECT state FROM vehicle WHERE id=?")
                                        .param(vehicleId)
                                        .query(String.class)
                                        .single(),
                                jdbc.sql(
                                                "SELECT count(*)::text FROM ledger_entry l JOIN trip t ON t.id=l.trip_id WHERE t.booking_id=? AND l.kind='DEPOSIT_HOLD'")
                                        .param(bookingId)
                                        .query(String.class)
                                        .single()
                            });
            assertThat(committed).containsExactly("1", "STARTED", "IN_USE", "1");
            STRIPE_STUB.verify(1, postRequestedFor(urlEqualTo("/v1/payment_intents")));
            STRIPE_STUB.verify(
                    1, postRequestedFor(urlEqualTo("/v1/payment_intents/pi_start_race/confirm")));
        } finally {
            callers.shutdownNow();
        }
    }

    @Test
    void startRetryAfterLostProviderCreateResponseUsesTheSameKeyAndOneHold() throws Exception {
        STRIPE_STUB.stubFor(
                post(urlEqualTo("/v1/payment_intents"))
                        .inScenario("lost start create response")
                        .whenScenarioStateIs(Scenario.STARTED)
                        .willReturn(aResponse().withFault(Fault.CONNECTION_RESET_BY_PEER))
                        .willSetStateTo("provider recovered"));
        STRIPE_STUB.stubFor(
                post(urlEqualTo("/v1/payment_intents"))
                        .inScenario("lost start create response")
                        .whenScenarioStateIs("provider recovered")
                        .willReturn(
                                okJson(
                                        "{\"id\":\"pi_start_recovery\",\"status\":\"requires_payment_method\",\"amount\":2500}")));
        STRIPE_STUB.stubFor(
                post(urlEqualTo("/v1/payment_intents/pi_start_recovery/confirm"))
                        .willReturn(
                                okJson(
                                        "{\"id\":\"pi_start_recovery\",\"status\":\"requires_capture\",\"amount\":2500}")));

        Response first = requestStart();
        Response retry = requestStart();

        assertThat(first.status()).isEqualTo(409);
        assertThat((String) JsonPath.read(first.body(), "$.code")).isEqualTo("PAYMENT_PENDING");
        assertThat(first.body()).doesNotContain("provider-internal-detail");
        assertThat(retry.status()).isEqualTo(201);
        String tripId =
                organizations.system(() ->
                        jdbc.sql("SELECT id::text FROM trip WHERE booking_id=?")
                                .param(bookingId)
                                .query(String.class)
                                .single());
        String[] committed =
                organizations.system(() ->
                        new String[] {
                            jdbc.sql("SELECT status FROM booking WHERE id=?")
                                    .param(bookingId)
                                    .query(String.class)
                                    .single(),
                            jdbc.sql(
                                            "SELECT status FROM trip WHERE booking_id=? AND status='IN_PROGRESS'")
                                    .param(bookingId)
                                    .query(String.class)
                                    .single(),
                            jdbc.sql(
                                            "SELECT count(*)::text FROM ledger_entry l JOIN trip t ON t.id=l.trip_id WHERE t.booking_id=? AND l.kind='DEPOSIT_HOLD'")
                                    .param(bookingId)
                                    .query(String.class)
                                    .single()
                        });
        assertThat(committed).containsExactly("STARTED", "IN_PROGRESS", "1");
        STRIPE_STUB.verify(
                2,
                postRequestedFor(urlEqualTo("/v1/payment_intents"))
                        .withHeader(
                                "Idempotency-Key",
                                equalTo("trip:" + tripId + ":DEPOSIT_HOLD/create")));
        STRIPE_STUB.verify(
                1,
                postRequestedFor(urlEqualTo("/v1/payment_intents/pi_start_recovery/confirm"))
                        .withHeader(
                                "Idempotency-Key",
                                equalTo("trip:" + tripId + ":DEPOSIT_HOLD/confirm")));
    }

    @AfterEach
    void cleanup() {
        if (bookingId == null) return;
        organizations.system(() -> {
            jdbc.sql(
                            "DELETE FROM ledger_entry WHERE trip_id IN (SELECT id FROM trip WHERE booking_id=?)")
                    .param(bookingId)
                    .update();
            jdbc.sql("DELETE FROM trip WHERE booking_id=?").param(bookingId).update();
            jdbc.sql("DELETE FROM booking WHERE id=?").param(bookingId).update();
            return null;
        });
        STRIPE_STUB.resetAll();
    }

    private Response requestStart(CyclicBarrier barrier) throws Exception {
        barrier.await(5, TimeUnit.SECONDS);
        MvcResult result =
                mvc.perform(
                                post("/api/v1/bookings/{id}/trip", bookingId)
                                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                        .andReturn();
        return new Response(
                result.getResponse().getStatus(), result.getResponse().getContentAsString());
    }

    private Response requestStart() throws Exception {
        MvcResult result =
                mvc.perform(
                                post("/api/v1/bookings/{id}/trip", bookingId)
                                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                        .andReturn();
        return new Response(
                result.getResponse().getStatus(), result.getResponse().getContentAsString());
    }
}
