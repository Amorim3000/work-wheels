package pt.ua.workwheels.booking.support;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * The SLO7 oracles O-1 and O-2 as pure functions over what was committed and what the provider
 * counted, so they can be shown to fail on synthetic duplicates (NC-1).
 */
public final class PaymentOracles {
    public record LedgerRow(String trip, String kind) {}

    private PaymentOracles() {}

    /** O-1: one entry per trip and charge kind. */
    public static List<String> duplicateEntries(List<LedgerRow> ledger) {
        Map<String, Integer> counts = new TreeMap<>();
        ledger.forEach(row -> counts.merge(row.trip() + " " + row.kind(), 1, Integer::sum));
        return above(counts, 1, "ledger entries");
    }

    /** O-2: one PaymentIntent per trip; one executed confirmation and cancellation per intent. */
    public static List<String> duplicateOperations(
            Map<String, Integer> intentsPerTrip,
            Map<String, Integer> confirmationsPerIntent,
            Map<String, Integer> cancellationsPerIntent) {
        List<String> found = new ArrayList<>(above(intentsPerTrip, 1, "PaymentIntents"));
        found.addAll(above(confirmationsPerIntent, 1, "executed confirmations"));
        found.addAll(above(cancellationsPerIntent, 1, "executed cancellations"));
        return found;
    }

    /** INV-3: funds authorised more than once for the same booking (or trip). */
    public static List<String> duplicateHolds(List<String> owners) {
        Map<String, Integer> counts = new TreeMap<>();
        owners.forEach(owner -> counts.merge(owner, 1, Integer::sum));
        return above(counts, 1, "holds");
    }

    private static List<String> above(Map<String, Integer> counts, int limit, String what) {
        return counts.entrySet().stream()
                .filter(e -> e.getValue() > limit)
                .map(e -> e.getKey() + ": " + e.getValue() + " " + what)
                .toList();
    }
}
