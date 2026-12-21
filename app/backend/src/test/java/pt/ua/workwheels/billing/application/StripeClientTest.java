package pt.ua.workwheels.billing.application;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static org.junit.jupiter.api.Assertions.*;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.client.WireMock;
import com.github.tomakehurst.wiremock.core.WireMockConfiguration;
import java.time.Duration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClientResponseException;

class StripeClientTest {
    private WireMockServer server;
    private StripeClient client;

    @BeforeEach
    void startStub() {
        server = new WireMockServer(WireMockConfiguration.options().dynamicPort());
        server.start();
        WireMock.configureFor("localhost", server.port());
        client =
                new StripeClient(
                        "sk_test_unit",
                        server.baseUrl(),
                        "2026-11-18.endive",
                        true,
                        Duration.ofSeconds(3),
                        Duration.ofSeconds(10));
    }

    @AfterEach
    void stopStub() {
        server.stop();
    }

    @Test
    void createsManualCaptureIntentWithStableWireIdempotencyKeyAndMetadata() {
        server.stubFor(
                post(urlEqualTo("/v1/payment_intents"))
                        .willReturn(
                                okJson(
                                        "{\"id\":\"pi_123\",\"status\":\"requires_payment_method\",\"amount\":2500}")));

        StripeClient.Intent result =
                client.create(2500, "EUR", "trip-1", "ledger-1", "trip:trip-1:DEPOSIT_HOLD");

        assertEquals(
                new StripeClient.Intent("pi_123", "requires_payment_method", 2500, false), result);
        server.verify(
                postRequestedFor(urlEqualTo("/v1/payment_intents"))
                        .withHeader("Authorization", equalTo("Bearer sk_test_unit"))
                        .withHeader("Stripe-Version", equalTo("2026-11-18.endive"))
                        .withHeader("Idempotency-Key", equalTo("trip:trip-1:DEPOSIT_HOLD/create"))
                        .withRequestBody(containing("capture_method=manual"))
                        .withRequestBody(containing("automatic_payment_methods%5Benabled%5D=true"))
                        .withRequestBody(
                                containing("automatic_payment_methods%5Ballow_redirects%5D=never"))
                        .withRequestBody(notContaining("payment_method_types"))
                        .withRequestBody(containing("currency=eur"))
                        .withRequestBody(containing("metadata%5Btrip_id%5D=trip-1"))
                        .withRequestBody(containing("metadata%5Bkind%5D=DEPOSIT_HOLD"))
                        .withRequestBody(containing("metadata%5Bledger_entry_id%5D=ledger-1")));
    }

    @Test
    void createsOvertimeChargeWithAutomaticPaymentMethodsAndNoLegacyPaymentMethodTypes() {
        server.stubFor(
                post(urlEqualTo("/v1/payment_intents"))
                        .willReturn(
                                okJson(
                                        "{\"id\":\"pi_ot\",\"status\":\"requires_payment_method\",\"amount\":500}")));

        StripeClient.Intent result =
                client.createCharge(500, "EUR", "trip-1", "ledger-2", "trip:trip-1:OVERTIME");

        assertEquals(
                new StripeClient.Intent("pi_ot", "requires_payment_method", 500, false), result);
        server.verify(
                postRequestedFor(urlEqualTo("/v1/payment_intents"))
                        .withHeader("Stripe-Version", equalTo("2026-11-18.endive"))
                        .withHeader("Idempotency-Key", equalTo("trip:trip-1:OVERTIME/create"))
                        .withRequestBody(containing("capture_method=automatic"))
                        .withRequestBody(containing("automatic_payment_methods%5Benabled%5D=true"))
                        .withRequestBody(
                                containing("automatic_payment_methods%5Ballow_redirects%5D=never"))
                        .withRequestBody(notContaining("payment_method_types"))
                        .withRequestBody(containing("metadata%5Bkind%5D=OVERTIME")));
    }

    @Test
    void confirmUsesStoredMethodAndRequiresActionAsAnError() {
        server.stubFor(
                post(urlEqualTo("/v1/payment_intents/pi_123/confirm"))
                        .willReturn(
                                okJson(
                                        "{\"id\":\"pi_123\",\"status\":\"requires_capture\",\"amount\":2500}")));

        client.confirm("pi_123", "pm_card_visa", "trip:trip-1:DEPOSIT_HOLD");

        server.verify(
                postRequestedFor(urlEqualTo("/v1/payment_intents/pi_123/confirm"))
                        .withHeader("Idempotency-Key", equalTo("trip:trip-1:DEPOSIT_HOLD/confirm"))
                        .withRequestBody(containing("payment_method=pm_card_visa"))
                        .withRequestBody(containing("error_on_requires_action=true")));
    }

    @Test
    void retrieveAndCancelUseProviderIntentAndReleaseKey() {
        server.stubFor(
                get(urlEqualTo("/v1/payment_intents/pi_123"))
                        .willReturn(
                                okJson(
                                        "{\"id\":\"pi_123\",\"status\":\"requires_capture\",\"amount\":2500}")));
        server.stubFor(
                post(urlEqualTo("/v1/payment_intents/pi_123/cancel"))
                        .willReturn(
                                okJson(
                                        "{\"id\":\"pi_123\",\"status\":\"canceled\",\"amount\":2500}")));

        assertEquals("requires_capture", client.retrieve("pi_123").status());
        assertEquals("canceled", client.cancel("pi_123", "trip:trip-1:DEPOSIT_RELEASE").status());

        server.verify(
                getRequestedFor(urlEqualTo("/v1/payment_intents/pi_123"))
                        .withHeader("Stripe-Version", equalTo("2026-11-18.endive")));
        server.verify(
                postRequestedFor(urlEqualTo("/v1/payment_intents/pi_123/cancel"))
                        .withHeader("Idempotency-Key", equalTo("trip:trip-1:DEPOSIT_RELEASE")));
    }

    @Test
    void refusesLiveKeysAndDoesNotEnableArbitraryHostsWithoutExplicitStubMode() {
        assertThrows(
                IllegalStateException.class,
                () ->
                        new StripeClient(
                                "sk_live_secret",
                                "https://api.stripe.com",
                                "v",
                                false,
                                Duration.ofSeconds(3),
                                Duration.ofSeconds(10)));
        StripeClient disabled =
                new StripeClient(
                        "sk_test_unit",
                        server.baseUrl(),
                        "v",
                        false,
                        Duration.ofSeconds(3),
                        Duration.ofSeconds(10));
        assertFalse(disabled.configured());
    }

    @Test
    void propagatesProviderStatusForCallerClassification() {
        server.stubFor(
                post(urlEqualTo("/v1/payment_intents"))
                        .willReturn(
                                aResponse()
                                        .withStatus(429)
                                        .withBody("provider detail must not be logged")));

        assertThrows(
                RestClientResponseException.class,
                () -> client.create(2500, "EUR", "trip-1", "ledger-1", "trip:trip-1:DEPOSIT_HOLD"));
    }

    @Test
    void rejectsUnknownProviderIntentStatus() {
        server.stubFor(
                post(urlEqualTo("/v1/payment_intents"))
                        .willReturn(
                                okJson(
                                        "{\"id\":\"pi_123\",\"status\":\"not_a_stripe_state\",\"amount\":2500}")));

        assertThrows(
                IllegalStateException.class,
                () -> client.create(2500, "EUR", "trip-1", "ledger-1", "trip:trip-1:DEPOSIT_HOLD"));
    }

    @Test
    void rejectsCreateResponseWhoseAmountDoesNotMatchTheFrozenLedgerAmount() {
        server.stubFor(
                post(urlEqualTo("/v1/payment_intents"))
                        .willReturn(
                                okJson(
                                        "{\"id\":\"pi_123\",\"status\":\"requires_payment_method\",\"amount\":2499}")));

        assertThrows(
                IllegalStateException.class,
                () -> client.create(2500, "EUR", "trip-1", "ledger-1", "trip:trip-1:DEPOSIT_HOLD"));
    }

    @Test
    void rejectsProviderIntentResponseWithoutAnAmount() {
        server.stubFor(
                get(urlEqualTo("/v1/payment_intents/pi_123"))
                        .willReturn(okJson("{\"id\":\"pi_123\",\"status\":\"requires_capture\"}")));

        assertThrows(IllegalStateException.class, () -> client.retrieve("pi_123"));
    }
}
