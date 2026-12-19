-- WW-118 slices 2 and 3 (overdue trips). Numbered V30 because V28 is WW-90 (#179) and V29 is WW-28 AC6; renumber at
-- merge if that order changes.
-- FR-004a: the fault-stop instant S of R-4, written once by the overdue job and never moved or cleared.
ALTER TABLE trip ADD COLUMN overtime_stopped_at timestamptz;

-- FR-005: a RECOVERY ticket names its trip, so a later trip on the same vehicle never touches it. One per trip, ever.
ALTER TABLE maintenance_ticket ADD COLUMN trip_id uuid;
CREATE UNIQUE INDEX uq_ticket_recovery_trip ON maintenance_ticket (trip_id) WHERE kind = 'RECOVERY' AND trip_id IS NOT NULL;

-- SC-007: a trip's deposit is either released or captured, never both. The ledger is the only authority, so the
-- exclusion is an index, not a check in code (replaces the trip.deposit_outcome column of the plan).
CREATE UNIQUE INDEX uq_ledger_deposit_outcome ON ledger_entry (trip_id) WHERE kind IN ('DEPOSIT_RELEASE', 'DEPOSIT_CAPTURE');
