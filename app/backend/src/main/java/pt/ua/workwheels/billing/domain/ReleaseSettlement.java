package pt.ua.workwheels.billing.domain;

import java.util.Objects;

/** Durable ledger outcomes derived from the provider state before a release cancellation. */
public record ReleaseSettlement(String holdStatus, String releaseStatus) {
    public ReleaseSettlement {
        Objects.requireNonNull(holdStatus);
        Objects.requireNonNull(releaseStatus);
    }

    public static ReleaseSettlement fromProviderStatusBeforeCancel(String status) {
        Objects.requireNonNull(status);
        return switch (status) {
            case "requires_capture" -> new ReleaseSettlement("SUCCEEDED", "SUCCEEDED");
            case "canceled" -> new ReleaseSettlement("CLOSED", "CLOSED");
            case "requires_payment_method", "requires_confirmation", "requires_action" ->
                    new ReleaseSettlement("CLOSED", "SUCCEEDED");
            default -> throw new IllegalStateException("unclassified provider state");
        };
    }
}
