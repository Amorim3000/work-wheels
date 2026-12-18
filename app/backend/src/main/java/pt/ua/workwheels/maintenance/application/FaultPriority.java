package pt.ua.workwheels.maintenance.application;

/**
 * Priority of a ticket opened from a fault category, the same for telemetry (WW-28) and for an
 * employee's report (WW-32), so one fault gets one priority whoever reports it. Proposal W28-D1 of
 * the owner (2026-12-11), pending the Product Owner: brakes, safety and unknown faults are P1 (4
 * h); battery and motor P2 (24 h); cosmetic P3 (72 h). A category this table does not know is P1.
 */
public final class FaultPriority {
    private FaultPriority() {}

    public static String forCategory(String category) {
        if (category == null) {
            return "P1";
        }
        return switch (category) {
            case "BATTERY", "MOTOR" -> "P2";
            case "COSMETIC_BODY", "COSMETIC_SADDLE" -> "P3";
            default -> "P1";
        };
    }
}
