package pt.ua.workwheels.telemetry.domain;

/**
 * Inbound port and the single integration boundary of ADR 0006: any source (the MQTT adapter, an
 * in-memory replay, another team's simulator adapter) turns its messages into observations and
 * calls this.
 */
public interface TelemetryIngestion {
    IngestOutcome ingest(VehicleObservation observation);
}
