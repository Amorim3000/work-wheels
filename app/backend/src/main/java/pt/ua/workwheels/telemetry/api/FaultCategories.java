package pt.ua.workwheels.telemetry.api;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import pt.ua.workwheels.telemetry.domain.FaultCatalog;

/**
 * Read-only view of the approved fault catalogue (telemetry-contract.md) for other modules, so a
 * maintenance ticket reuses the same categories and severity instead of keeping a second copy.
 * Unknown codes and the {@code UNKNOWN} category block (D-12, fail-safe).
 */
public final class FaultCategories {
    private static final FaultCategory UNKNOWN =
            new FaultCategory("UNKNOWN", FaultCatalog.UNKNOWN_CATEGORY, true);

    private FaultCategories() {}

    /** The six approved codes. */
    public static List<FaultCategory> all() {
        return FaultCatalog.entries().stream()
                .map(e -> new FaultCategory(e.code(), e.category(), e.blocking()))
                .toList();
    }

    /**
     * Each category key once, in catalogue order, with its severity, followed by {@code UNKNOWN}
     * (which blocks). Lets a screen offer the same options the backend accepts.
     */
    public static List<CategorySeverity> categories() {
        Map<String, Boolean> byKey = new LinkedHashMap<>();
        for (FaultCatalog.Entry e : FaultCatalog.entries()) {
            byKey.putIfAbsent(e.category(), e.blocking());
        }
        byKey.putIfAbsent(FaultCatalog.UNKNOWN_CATEGORY, true);
        return byKey.entrySet().stream()
                .map(e -> new CategorySeverity(e.getKey(), e.getValue()))
                .toList();
    }

    /** The category of a code; an unlisted code is {@code UNKNOWN} and blocks. */
    public static FaultCategory forCode(String faultCode) {
        return FaultCatalog.find(faultCode)
                .map(e -> new FaultCategory(e.code(), e.category(), e.blocking()))
                .orElse(UNKNOWN);
    }

    /** True for the category keys of the catalogue and {@code UNKNOWN}; case sensitive. */
    public static boolean isKnownCategory(String category) {
        return category != null && keys().contains(category);
    }

    /** Severity by category key; an unknown key blocks. */
    public static boolean isBlockingCategory(String category) {
        return FaultCatalog.entries().stream()
                .filter(e -> e.category().equals(category))
                .map(FaultCatalog.Entry::blocking)
                .findFirst()
                .orElse(true);
    }

    private static Set<String> keys() {
        Set<String> keys =
                FaultCatalog.entries().stream()
                        .map(FaultCatalog.Entry::category)
                        .collect(Collectors.toCollection(java.util.LinkedHashSet::new));
        keys.add(FaultCatalog.UNKNOWN_CATEGORY);
        return keys;
    }
}
