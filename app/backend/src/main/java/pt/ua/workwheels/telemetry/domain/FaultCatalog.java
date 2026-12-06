package pt.ua.workwheels.telemetry.domain;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * ADR 0013 fault severity: a blocking category (brakes, battery, motor, anything safety-related)
 * makes the vehicle unavailable; a cosmetic one does not. The code table below was approved by the
 * product owner on 2026-11-27 (doc/content/architecture/telemetry-contract.md). Unknown codes
 * block: fail-safe, a new safety code must never be ignored. shortcut: in-code table, move to
 * configuration or reference data when the simulator and the product owner agree a real code list.
 */
public final class FaultCatalog {
    /** One approved code: its category key (shared with maintenance tickets) and its severity. */
    public record Entry(String code, String category, boolean blocking) {}

    /** Category key of a code that is not in the table; it blocks (fail-safe). */
    public static final String UNKNOWN_CATEGORY = "UNKNOWN";

    private static final List<Entry> ENTRIES =
            List.of(
                    new Entry("E10", "BRAKES", true),
                    new Entry("E20", "BATTERY", true),
                    new Entry("E30", "MOTOR", true),
                    new Entry("E42", "SAFETY", true), // generic safety fault (simulator default)
                    new Entry("C01", "COSMETIC_BODY", false), // paint or body
                    new Entry("C02", "COSMETIC_SADDLE", false)); // saddle, grip or accessory wear

    private static final Map<String, Entry> BY_CODE =
            ENTRIES.stream().collect(Collectors.toUnmodifiableMap(Entry::code, e -> e));

    private FaultCatalog() {}

    /** The approved table, in code order. */
    public static List<Entry> entries() {
        return ENTRIES;
    }

    /** The approved entry of a code, ignoring case and surrounding space; empty when unknown. */
    public static Optional<Entry> find(String faultCode) {
        if (faultCode == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(BY_CODE.get(faultCode.trim().toUpperCase(Locale.ROOT)));
    }

    /** True when any code is blocking or unknown; false for no codes or only cosmetic ones. */
    public static boolean blocks(List<String> faultCodes) {
        return faultCodes.stream().anyMatch(code -> find(code).map(Entry::blocking).orElse(true));
    }
}
