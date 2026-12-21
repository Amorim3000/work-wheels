package pt.ua.workwheels.billing.application;

import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;

/** Direct Stripe test-mode HTTP client. Provider errors are deliberately not exposed to callers. */
@Component
public class StripeClient {
    private static final java.util.Set<String> INTENT_STATUSES =
            java.util.Set.of(
                    "requires_payment_method",
                    "requires_confirmation",
                    "requires_action",
                    "processing",
                    "requires_capture",
                    "canceled",
                    "succeeded");

    public record Intent(String id, String status, long amountCents, boolean declined) {
        /** WW-118: a charge captured on confirmation has been paid. */
        boolean charged() {
            return "succeeded".equals(status);
        }

        /** Funds are authorised: the hold exists whatever happened to the answer that said so. */
        boolean held() {
            return "requires_capture".equals(status) || "succeeded".equals(status);
        }

        /** The intent can no longer hold funds under this attempt's keys. */
        boolean refused() {
            return declined || "requires_action".equals(status) || "canceled".equals(status);
        }

        /** Nothing was authorised and nothing is running: the confirmation had no effect. */
        boolean unconfirmed() {
            return !declined
                    && ("requires_payment_method".equals(status)
                            || "requires_confirmation".equals(status));
        }
    }

    private final String secretKey;
    private final RestClient rest;
    private final String apiVersion;
    private final boolean configured;

    public StripeClient(
            @Value("${work-wheels.billing.stripe.secret-key:}") String secretKey,
            @Value("${work-wheels.billing.stripe.base-url:https://api.stripe.com}") String baseUrl,
            @Value("${work-wheels.billing.stripe.api-version:2026-11-18.endive}") String apiVersion,
            @Value("${work-wheels.billing.stub:false}") boolean stubMode,
            @Value("${work-wheels.billing.stripe.connect-timeout:PT3S}") Duration connectTimeout,
            @Value("${work-wheels.billing.stripe.read-timeout:PT10S}") Duration readTimeout) {
        this.secretKey = secretKey == null ? "" : secretKey.trim();
        if (!this.secretKey.isEmpty()
                && !(this.secretKey.startsWith("sk_test_")
                        || this.secretKey.startsWith("rk_test_"))) {
            throw new IllegalStateException("Stripe payment client requires a test-mode key");
        }
        boolean officialHost = "api.stripe.com".equalsIgnoreCase(URI.create(baseUrl).getHost());
        this.configured = !this.secretKey.isEmpty() && (officialHost || stubMode);
        this.apiVersion = apiVersion;
        JdkClientHttpRequestFactory requests =
                new JdkClientHttpRequestFactory(
                        HttpClient.newBuilder().connectTimeout(connectTimeout).build());
        requests.setReadTimeout(readTimeout);
        this.rest = RestClient.builder().requestFactory(requests).baseUrl(baseUrl).build();
    }

    public boolean configured() {
        return configured;
    }

    public Intent create(
            long amountCents, String currency, String tripId, String ledgerEntryId, String key) {
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("amount", Long.toString(amountCents));
        form.add("currency", currency.toLowerCase(java.util.Locale.ROOT));
        form.add("capture_method", "manual");
        form.add("automatic_payment_methods[enabled]", "true");
        form.add("automatic_payment_methods[allow_redirects]", "never");
        form.add("metadata[trip_id]", tripId);
        form.add("metadata[kind]", "DEPOSIT_HOLD");
        form.add("metadata[ledger_entry_id]", ledgerEntryId);
        return post("/v1/payment_intents", form, key + "/create", amountCents);
    }

    /**
     * WW-118: the OVERTIME charge, captured when confirmed. One PaymentIntent per trip, keyed by
     * the ledger key, so a retried creation returns the same intent.
     */
    public Intent createCharge(
            long amountCents, String currency, String tripId, String ledgerEntryId, String key) {
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("amount", Long.toString(amountCents));
        form.add("currency", currency.toLowerCase(java.util.Locale.ROOT));
        form.add("capture_method", "automatic");
        form.add("automatic_payment_methods[enabled]", "true");
        form.add("automatic_payment_methods[allow_redirects]", "never");
        form.add("metadata[trip_id]", tripId);
        form.add("metadata[kind]", "OVERTIME");
        form.add("metadata[ledger_entry_id]", ledgerEntryId);
        return post("/v1/payment_intents", form, key + "/create", amountCents);
    }

    public Intent confirm(String id, String paymentMethod, String key) {
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("payment_method", paymentMethod);
        form.add("error_on_requires_action", "true");
        return post("/v1/payment_intents/" + id + "/confirm", form, key + "/confirm");
    }

    /** WW-118: captures an authorised hold (the deposit of an unreturned vehicle). */
    public Intent capture(String id, String key) {
        return post(
                "/v1/payment_intents/" + id + "/capture",
                new LinkedMultiValueMap<>(),
                key + "/capture");
    }

    public Intent cancel(String id, String key) {
        return post("/v1/payment_intents/" + id + "/cancel", new LinkedMultiValueMap<>(), key);
    }

    @SuppressWarnings("unchecked")
    public Intent retrieve(String id) {
        Map<String, Object> response =
                rest.get()
                        .uri("/v1/payment_intents/{id}", id)
                        .header("Authorization", "Bearer " + secretKey)
                        .header("Stripe-Version", apiVersion)
                        .retrieve()
                        .body(Map.class);
        return intent(response);
    }

    @SuppressWarnings("unchecked")
    private Intent post(String path, MultiValueMap<String, String> form, String key) {
        return post(path, form, key, null);
    }

    private Intent post(
            String path, MultiValueMap<String, String> form, String key, Long expectedAmountCents) {
        Map<String, Object> response =
                rest.post()
                        .uri(path)
                        .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                        .header("Authorization", "Bearer " + secretKey)
                        .header("Stripe-Version", apiVersion)
                        .header("Idempotency-Key", key)
                        .body(form)
                        .retrieve()
                        .body(Map.class);
        if (expectedAmountCents != null) {
            Object amount = response == null ? null : response.get("amount");
            if (!(amount instanceof Number number)
                    || number.longValue() != expectedAmountCents.longValue()) {
                throw new IllegalStateException("Stripe response amount did not match ledger");
            }
        }
        return intent(response);
    }

    private static Intent intent(Map<String, Object> body) {
        if (body == null
                || !(body.get("id") instanceof String id)
                || !id.startsWith("pi_")
                || !(body.get("status") instanceof String status)
                || !INTENT_STATUSES.contains(status)) {
            throw new IllegalStateException("Stripe response was incomplete");
        }
        if (!(body.get("amount") instanceof Number amount) || amount.longValue() <= 0) {
            throw new IllegalStateException("Stripe response amount was incomplete");
        }
        boolean declined =
                "requires_payment_method".equals(status) && body.get("last_payment_error") != null;
        return new Intent(id, status, amount.longValue(), declined);
    }
}
