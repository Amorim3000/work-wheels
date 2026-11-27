-- Latest telemetry per vehicle (ADR 0005). Own table, not columns of vehicle, so telemetry upserts never
-- race with vehicle edits. History (TimescaleDB) is a separate, not yet implemented writer.
CREATE TABLE vehicle_telemetry_state (
    vehicle_id      uuid PRIMARY KEY REFERENCES vehicle (id) ON DELETE CASCADE,
    battery_percent smallint    NOT NULL CHECK (battery_percent BETWEEN 0 AND 100),
    hub_id          varchar(64) NOT NULL,
    locked          boolean     NOT NULL,
    fault_codes     text[]      NOT NULL DEFAULT '{}',
    observed_at     timestamptz NOT NULL, -- device clock; the only ordering key
    received_at     timestamptz NOT NULL  -- server clock
);
