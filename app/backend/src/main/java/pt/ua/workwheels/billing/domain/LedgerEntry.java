package pt.ua.workwheels.billing.domain;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/** Immutable domain view of one idempotent billing operation. */
public record LedgerEntry(
        UUID id,
        UUID organizationId,
        UUID departmentId,
        UUID tripId,
        EntryKind kind,
        String idempotencyKey,
        long amountCents,
        String currency,
        String paymentMethodRef,
        EntryStatus status,
        String providerRef,
        String providerStatus,
        Instant confirmRequestedAt,
        Instant settledAt) {

    public LedgerEntry {
        Objects.requireNonNull(id);
        Objects.requireNonNull(organizationId);
        Objects.requireNonNull(departmentId);
        Objects.requireNonNull(tripId);
        Objects.requireNonNull(kind);
        Objects.requireNonNull(status);
        if (amountCents <= 0) throw new IllegalArgumentException("amountCents must be positive");
        if (currency == null || !currency.matches("[A-Z]{3}"))
            throw new IllegalArgumentException("invalid currency");
        if (paymentMethodRef == null || paymentMethodRef.isBlank())
            throw new IllegalArgumentException("paymentMethodRef is required");
        if (!idempotencyKey.equals("trip:" + tripId + ":" + kind))
            throw new IllegalArgumentException("unexpected idempotency key");
        if (status == EntryStatus.SUCCEEDED && providerRef == null)
            throw new IllegalArgumentException("success requires providerRef");
        if (confirmRequestedAt != null && providerRef == null)
            throw new IllegalArgumentException("confirmation requires providerRef");
    }

    public static LedgerEntry pending(
            UUID id,
            UUID organizationId,
            UUID departmentId,
            UUID tripId,
            EntryKind kind,
            long amountCents,
            String currency,
            String paymentMethodRef) {
        String key = "trip:" + tripId + ":" + kind;
        return new LedgerEntry(
                id,
                organizationId,
                departmentId,
                tripId,
                kind,
                key,
                amountCents,
                currency,
                paymentMethodRef,
                EntryStatus.PENDING,
                null,
                null,
                null,
                null);
    }

    public LedgerEntry providerIntentCreated(String intentId, String providerState) {
        ensurePending();
        if (intentId == null || intentId.isBlank())
            throw new IllegalArgumentException("intentId is required");
        return copy(EntryStatus.PENDING, intentId, providerState, confirmRequestedAt, null);
    }

    public LedgerEntry confirmationRequested(Instant now) {
        ensurePending();
        Objects.requireNonNull(now);
        if (providerRef == null)
            throw new IllegalStateException("cannot confirm without provider intent");
        if (confirmRequestedAt != null) return this;
        return copy(status, providerRef, providerStatus, now, null);
    }

    public LedgerEntry succeed(String providerState, Instant now) {
        ensurePending();
        if (providerRef == null)
            throw new IllegalStateException("cannot settle success without provider intent");
        return copy(
                EntryStatus.SUCCEEDED,
                providerRef,
                providerState,
                confirmRequestedAt,
                Objects.requireNonNull(now));
    }

    public LedgerEntry fail(String providerState, Instant now) {
        ensurePending();
        return copy(
                EntryStatus.FAILED,
                providerRef,
                providerState,
                confirmRequestedAt,
                Objects.requireNonNull(now));
    }

    public LedgerEntry close(String providerState, Instant now) {
        ensurePending();
        return copy(
                EntryStatus.CLOSED,
                providerRef,
                providerState,
                confirmRequestedAt,
                Objects.requireNonNull(now));
    }

    private void ensurePending() {
        if (status != EntryStatus.PENDING)
            throw new IllegalStateException("ledger entry is terminal");
    }

    private LedgerEntry copy(
            EntryStatus next,
            String ref,
            String providerState,
            Instant confirmAt,
            Instant settled) {
        return new LedgerEntry(
                id,
                organizationId,
                departmentId,
                tripId,
                kind,
                idempotencyKey,
                amountCents,
                currency,
                paymentMethodRef,
                next,
                ref,
                providerState,
                confirmAt,
                settled);
    }
}
