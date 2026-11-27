-- WW-25: one identity may hold several explicitly assigned roles (ADR 0014), so a membership is one row per (subject, role).
-- Existing rows are untouched: only the key widens, so every subject keeps the single role it already holds.
ALTER TABLE membership DROP CONSTRAINT membership_pkey;
ALTER TABLE membership ADD CONSTRAINT membership_pkey PRIMARY KEY (subject, role);
