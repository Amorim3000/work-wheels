package pt.ua.workwheels.telemetry.domain;

import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * ADR 0013 fault severity: a blocking category (brakes, battery, motor, anything safety-related)
 * makes the vehicle unavailable; a cosmetic one does not. The code table below was approved by the
 * product owner on 2026-11-27 (doc/content/architecture/telemetry-contract.md). Unknown codes
 * block: fail-safe, a new safety code must never be ignored. shortcut: in-code table, move to
 * configuration or reference data when the simulator and the product owner agree a real code list.
 */
public final class FaultCatalog {
    private static final Map<String, Boolean> BLOCKING_BY_CODE =
            Map.of(
                    "E10", true, // brakes
                    "E20", true, // battery
                    "E30", true, // motor
                    "E42", true, // generic safety fault (simulator default)
                    "C01", false, // cosmetic: paint or body
                    "C02", false); // cosmetic: saddle, grip or accessory wear

    private FaultCatalog() {}

    /** True when any code is blocking or unknown; false for no codes or only cosmetic ones. */
    public static boolean blocks(List<String> faultCodes) {
        return faultCodes.stream()
                .anyMatch(code ->
                        BLOCKING_BY_CODE.getOrDefault(code.trim().toUpperCase(Locale.ROOT), true));
    }
}
