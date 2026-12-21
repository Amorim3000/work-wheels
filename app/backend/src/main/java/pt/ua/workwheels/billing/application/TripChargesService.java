package pt.ua.workwheels.billing.application;

import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pt.ua.workwheels.billing.api.TripCharges;
import pt.ua.workwheels.billing.api.TripCharges.PaymentState;

/**
 * WW-89 read of the ledger. A {@code CLOSED} row was abandoned and is not shown. An {@code
 * OVERTIME} row is the amount due by the department, shown with its payment state: paid, in
 * progress or failed (PO, W89-F-05, 20 Dec). A capture is "kept" only once the provider confirmed
 * it, "in progress" while pending, and a failed capture (terminal) is not shown: no deposit was
 * kept.
 */
@Service
public class TripChargesService implements TripCharges {
    private static final int MAX_TRIPS = 100;

    private final JdbcClient jdbc;

    public TripChargesService(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    private record Row(
            UUID tripId, String kind, long amountCents, String currency, String status) {}

    @Override
    @Transactional(readOnly = true)
    public Map<UUID, Summary> summaryOf(Collection<UUID> tripIds) {
        if (tripIds.isEmpty()) return Map.of();
        if (tripIds.size() > MAX_TRIPS)
            throw new IllegalArgumentException("at most " + MAX_TRIPS + " trips per read");
        List<Row> rows =
                jdbc.sql(
                                "SELECT trip_id, kind, amount_cents, currency, status FROM ledger_entry"
                                        + " WHERE trip_id = ANY(?) AND kind IN ('OVERTIME','DEPOSIT_CAPTURE')"
                                        + " AND status <> 'CLOSED'"
                                        + " AND NOT (kind = 'DEPOSIT_CAPTURE' AND status = 'FAILED')")
                        .param(tripIds.toArray(UUID[]::new))
                        .query((rs, n) ->
                                new Row(
                                        rs.getObject("trip_id", UUID.class),
                                        rs.getString("kind"),
                                        rs.getLong("amount_cents"),
                                        rs.getString("currency"),
                                        rs.getString("status")))
                        .list();
        Map<UUID, Summary> result = new HashMap<>();
        for (Row row : rows) {
            Summary before =
                    result.getOrDefault(
                            row.tripId(),
                            new Summary(row.tripId(), row.currency(), null, null, null, null));
            Summary after =
                    "OVERTIME".equals(row.kind())
                            ? new Summary(
                                    row.tripId(),
                                    row.currency(),
                                    row.amountCents(),
                                    payment(row.status()),
                                    before.depositCaptureCents(),
                                    before.capture())
                            : new Summary(
                                    row.tripId(),
                                    row.currency(),
                                    before.overtimeCents(),
                                    before.overtime(),
                                    row.amountCents(),
                                    "SUCCEEDED".equals(row.status())
                                            ? CaptureState.KEPT
                                            : CaptureState.IN_PROGRESS);
            result.put(row.tripId(), after);
        }
        return Map.copyOf(result);
    }

    private static PaymentState payment(String status) {
        return switch (status) {
            case "SUCCEEDED" -> PaymentState.PAID;
            case "FAILED" -> PaymentState.FAILED;
            default -> PaymentState.PROCESSING;
        };
    }
}
