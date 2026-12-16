package pt.ua.workwheels.booking.domain;

import java.util.List;
import pt.ua.workwheels.telemetry.api.FaultCategories;

/** Shared BR18 rule for placing a returned vehicle into maintenance. */
public final class BlockedDecision {
    private BlockedDecision() {}

    public static boolean blocks(boolean unresolvedBlockingTicket, List<String> faultCodes) {
        return unresolvedBlockingTicket
                || faultCodes.stream().anyMatch(code -> FaultCategories.forCode(code).blocking());
    }
}
