> Status: Draft for review, not approved. Prepared 2026-12-07.

# Research: WW-23

Engineering choices are proposed, pending review. Product questions are in [review-questions.md](review-questions.md) and are not answered here.

## R1 — Where the quota lives and how WW-30 locks it
- **Decision (proposed):** a `quota` column on `department`; `UseRulesApi.lockQuota(departmentId)` runs `SELECT … FOR UPDATE` with `Propagation.MANDATORY`.
- **Rationale:** ADR 0003 names "the department row"; one module owns the row (Jira Design "that row stays in this module"); `MANDATORY` makes it impossible to call the lock outside the booking transaction (the lock would be released at once).
- **Alternatives:** separate `department_quota` table (needs its own RLS; same lock semantics) — kept as RQ-15 option 2; advisory locks (`pg_advisory_xact_lock`) — rejected: not tied to the row, easy to forget.

## R2 — Rules storage and snapshot
- **Decision (proposed):** one `use_rules` row per organization with a `version` counter; no history table. Consumers copy values into the booking (RQ-10).
- **Rationale:** AC2 needs only "new values for new bookings"; a copy in the booking is the simplest correct snapshot and survives later changes. History would only be needed if bookings stored a version id (RQ-10 option 3).
- **Alternatives:** append-only versions table — more code, only useful with RQ-10 option 3; key-value table per parameter — weak typing, harder validation.

## R3 — Defaults
- **Decision (proposed):** one `RuleDefaults` class in `organization.domain` holding the Table 3.1 values, with a unit test that reads `doc/content/requirements/product-baseline.md` and fails if they differ. The migration backfill uses the same numbers (SQL cannot import Java; the test covers the migration by reading a fresh organization's row).
- **Rationale:** Jira "Defaults from product-baseline.md; never hard-code other values".

## R4 — Eligibility representation
- **Decision (proposed):** rows `(department_id, vehicle_type)`; meaning (allow or deny) set by RQ-08. `eligibleTypes` returns the resolved set so consumers do not depend on the meaning.
- **Type codes:** strings matching `fleet.domain.VehicleType` names, checked by a DB constraint and a parity test (RQ-13 option 3).

## R5 — Hub rule capacity and BR23
- **Decision (proposed):** nullable `rule_capacity` on WW-105's `hub` table (RQ-11 storage a). WW-23's service validates `rule_capacity ≤ physical_capacity`, then calls WW-105's BR23 check inside WW-105's lock (F12) and saves, returning the warning if any.
- **Rationale:** effective capacity is computed by WW-105's hub query in the same module; one table avoids a join and a second RLS policy.
- **Dependency:** shape of the BR23 check and its result per WW-105 plan.

## R6 — Allocated vehicle count (BR2 bound)
- **Decision:** consume whatever WW-105 chooses for BR23 (RQ-14). Not designed here.

## R7 — HTTP shape and errors
- **Decision (proposed):** sub-resources under the existing `/api/v1/organizations` and new `/api/v1/departments/{id}`, `/api/v1/hubs/{id}` paths; 422 for rule violations (as the fleet API does for validation); 409 only for stale `version` (existing `Conflict` → 409 convention). See contracts/rules-http-api.md.

## R8 — Frontend
- **Decision (proposed):** one "Rules of use" page in the client area with three forms (rules, department quotas and types, hub rule capacities), reusing the existing page and form style in `Areas.tsx`; warnings shown as a status message (`role="status"`) and errors linked to fields (WCAG 2.2 AA).
- **Tooling gap:** axe is adopted by ADR 0017 but no axe package is in `app/e2e/package.json` yet; adding it is a test-tooling task here unless another story lands it first.
