-- WW-28 (R-4, WW-107): latest GPS position of each vehicle and since when it has been there.
-- Additive: readings without a fix keep all three columns NULL (unknown, never 0,0; US07).
-- position_since is the device time of the first consecutive reading at this exact position
-- (6 decimals); a different position or a reading without a fix restarts it.
-- Numbered V26, after V19..V25 claimed by open PRs (#121 stack, #122, #162) on 18 Dec 2026, so no version is reused.
ALTER TABLE vehicle_telemetry_state
    ADD COLUMN latitude       numeric(8, 6) CHECK (latitude BETWEEN -90 AND 90),
    ADD COLUMN longitude      numeric(9, 6) CHECK (longitude BETWEEN -180 AND 180),
    ADD COLUMN position_since timestamptz,
    ADD CONSTRAINT vehicle_telemetry_position_complete
        CHECK ((latitude IS NULL) = (longitude IS NULL) AND (latitude IS NULL) = (position_since IS NULL));
