package pt.ua.workwheels.reporting.domain;

import java.util.ArrayList;
import java.util.List;

/**
 * WW-89: one line of what a finished trip cost its department (ADR 0012 "always shows charges,
 * minimally"; PO decisions Q-02 and Q-03 of 17 Dec). Holds and releases never become a line.
 *
 * @param departmentName the department of the trip's booking, which is the one billed (BR19); null
 *     when it can no longer be read
 */
public record ChargeLine(Kind kind, long amountCents, String currency, String departmentName) {
    public enum Kind {
        /** Overtime the provider confirmed as paid. */
        OVERTIME_PAID,
        /** Overtime recorded, payment not confirmed yet. */
        OVERTIME_PROCESSING,
        /** Overtime due whose payment failed (terminal): never shown as paid or in progress. */
        OVERTIME_FAILED,
        /** The provider confirmed the capture. */
        DEPOSIT_KEPT,
        /** Requested, not confirmed: never shown as kept (SC-005). */
        DEPOSIT_CAPTURE_IN_PROGRESS
    }

    /**
     * The lines of one trip. An empty list is the "No charge" line: only a trip with neither an
     * overtime operation nor a deposit capture reads "No charge".
     *
     * @param overtimePayment PAID, PROCESSING or FAILED; ignored without overtime
     * @param captureKept whether the provider confirmed the capture; ignored without a capture
     */
    public static List<ChargeLine> of(
            Long overtimeCents,
            String overtimePayment,
            Long depositCaptureCents,
            boolean captureKept,
            String currency,
            String departmentName) {
        List<ChargeLine> lines = new ArrayList<>(2);
        if (overtimeCents != null && overtimeCents > 0)
            lines.add(
                    new ChargeLine(
                            switch (overtimePayment == null ? "PROCESSING" : overtimePayment) {
                                case "PAID" -> Kind.OVERTIME_PAID;
                                case "FAILED" -> Kind.OVERTIME_FAILED;
                                default -> Kind.OVERTIME_PROCESSING;
                            },
                            overtimeCents,
                            currency,
                            departmentName));
        if (depositCaptureCents != null && depositCaptureCents > 0)
            lines.add(
                    new ChargeLine(
                            captureKept ? Kind.DEPOSIT_KEPT : Kind.DEPOSIT_CAPTURE_IN_PROGRESS,
                            depositCaptureCents,
                            currency,
                            departmentName));
        return List.copyOf(lines);
    }
}
