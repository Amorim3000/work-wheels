-- WW-28, decision E2 (PR #106): telemetry never writes a maintenance ticket. The reading, the vehicle block and one row
-- per reported fault category commit together; maintenance turns each row into a ticket later and deletes it.
-- One row per (vehicle, category): a newer reading replaces the waiting row, so a fault reported every few seconds
-- never grows the table. Not tenant-owned (like vehicle_telemetry_state), so no row-level security.
CREATE TABLE telemetry_fault_outbox (
    vehicle_id     uuid        NOT NULL REFERENCES vehicle (id) ON DELETE CASCADE,
    fault_category varchar(40) NOT NULL,
    fault_code     varchar(40) NOT NULL,
    blocking       boolean     NOT NULL,
    hub_id         varchar(64) NOT NULL,
    observed_at    timestamptz NOT NULL, -- device clock of the reading that reported the fault
    enqueued_at    timestamptz NOT NULL, -- server clock
    attempts       integer     NOT NULL DEFAULT 0,
    last_error     varchar(500),
    PRIMARY KEY (vehicle_id, fault_category)
);
