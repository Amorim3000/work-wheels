package pt.ua.workwheels.reporting.domain;

/** The three technical numbers of WW-117, each with the unit it is reported in. */
public enum MetricKind {
    API_LATENCY_P95("ms"),
    ERROR_RATE("ratio"),
    TELEMETRY_LAG_P95("ms");

    private final String unit;

    MetricKind(String unit) {
        this.unit = unit;
    }

    public String unit() {
        return unit;
    }
}
