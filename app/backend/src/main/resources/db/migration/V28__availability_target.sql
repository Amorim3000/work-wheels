-- WW-90, PO decision Q-03 (19 Dec 2026, #175): the availability target is a term of each client's contract, so it is stored
-- per organization; 90 % is the initial default. NULL means no target is configured, which the KPI page shows as
-- "target unavailable" (never as 0 % or as a miss). Adding the column with a default fills every existing row with 90.
-- Who edits it, and where, is not decided yet (WW-90 Q-06); until then it is set by migration or by an operator in SQL.
ALTER TABLE use_rules ADD COLUMN availability_target_percent numeric(5, 2) DEFAULT 90;
ALTER TABLE use_rules ADD CONSTRAINT ck_use_rules_availability_target
    CHECK (availability_target_percent IS NULL OR availability_target_percent BETWEEN 0 AND 100);
