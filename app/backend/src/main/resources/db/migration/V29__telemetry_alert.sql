-- WW-28 AC6: operator alerts raised by telemetry (abnormal battery drop, movement without a trip). Thresholds are
-- configuration (work-wheels.telemetry.alerts.*), proposed by the owner on 2026-12-16 and pending the PO (W28-D3).
-- "Offline" is not stored: it is derived from the latest reading with the BR5 freshness rule when alerts are read.
-- One row per (vehicle, kind, reading): a redelivered reading never raises a second alert (AC3). Not tenant-owned,
-- like vehicle_telemetry_state: only operator roles read it. Numbered V29 because V28 is taken by WW-90 (#179);
-- renumber at merge if that order changes.
CREATE TABLE telemetry_alert (
    id           uuid         PRIMARY KEY,
    vehicle_id   uuid         NOT NULL REFERENCES vehicle (id) ON DELETE CASCADE,
    kind         varchar(32)  NOT NULL CHECK (kind IN ('BATTERY_DROP', 'MOVEMENT_WITHOUT_TRIP')),
    observed_at  timestamptz  NOT NULL, -- device clock of the reading that raised it
    detail       varchar(200) NOT NULL,
    raised_at    timestamptz  NOT NULL, -- server clock
    dismissed_at timestamptz,
    dismissed_by varchar(255),
    CONSTRAINT uq_telemetry_alert_reading UNIQUE (vehicle_id, kind, observed_at),
    CONSTRAINT ck_telemetry_alert_dismissal CHECK ((dismissed_at IS NULL) = (dismissed_by IS NULL))
);
CREATE INDEX ix_telemetry_alert_open ON telemetry_alert (raised_at DESC) WHERE dismissed_at IS NULL;
