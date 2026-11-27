-- WW-25 / ADR 0013: "active" is a flag separate from state. Existing rows become inactive (DEFAULT false):
-- they were created before the flag existed and no activation operation exists yet (own story), so the
-- conservative reading is "not yet activated"; their state is untouched.
ALTER TABLE vehicle ADD COLUMN active boolean NOT NULL DEFAULT false;

-- Identifiers are unique case-insensitively (PROPOSED H6): WW-1 and ww-1 are the same vehicle. The unique
-- index is the only authority. If existing rows already differ only by case this migration fails on purpose
-- rather than picking a winner.
ALTER TABLE vehicle DROP CONSTRAINT uq_vehicle_identifier;
CREATE UNIQUE INDEX uq_vehicle_identifier_ci ON vehicle (lower(identifier));
