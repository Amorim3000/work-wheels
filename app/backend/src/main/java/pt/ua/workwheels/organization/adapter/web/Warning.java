package pt.ua.workwheels.organization.adapter.web;

import java.util.List;
import pt.ua.workwheels.organization.api.CapacityDecision;

/**
 * A non-blocking warning in a capacity response (WW-105 and WW-23 share it). Today only {@code
 * HUB_MARGIN_LOW}: the change was saved, but fewer than the margin of places would stay free.
 */
record Warning(String code, String detail, long sumEffectiveCapacity, int allocatedVehicles) {
    /** The warnings a capacity decision carries; none when there is no decision. */
    static List<Warning> of(CapacityDecision decision) {
        if (decision == null || !decision.marginWarning()) {
            return List.of();
        }
        return List.of(
                new Warning(
                        "HUB_MARGIN_LOW",
                        "Fewer than the margin of places would stay free: "
                                + decision.sumEffectiveCapacity()
                                + " effective places for "
                                + decision.allocatedVehicles()
                                + " allocated vehicles",
                        decision.sumEffectiveCapacity(),
                        decision.allocatedVehicles()));
    }
}
