> Status: Draft — review consolidated 2026-12-07; not approved. Pending: see [spec.md](spec.md) status line.

# Research: WW-23

Engineering choices are **Engineering recommendations** unless labelled otherwise. Product questions and their outcomes are in [review-questions.md](review-questions.md). Cross-cutting ids (XD-nn) refer to the register of 2026-12-07; this story depends on XD-01, XD-02, XD-03, XD-07, XD-09, XD-10, XD-14, XD-16, XD-17, XD-20.

## R1 — Where the quota lives, how it is validated and how WW-30 locks it
- **Decision:** a `quota` column (configured quota, NOT NULL, ≥ 0) on `department`. Effective quota = min(configured, F), computed on read, never stored (XD-07). `UseRulesApi.lockQuota(departmentId)` runs `SELECT … FOR UPDATE` on the department row with `Propagation.MANDATORY` and returns configured, F and effective.
- **Quota change:** organization `FOR SHARE` → department `FOR UPDATE` → F via WW-105's count port → refuse with `409 QUOTA_ABOVE_ALLOCATION` if configured > F → update (XD-17, XD-14). The share lock on organization serializes against WW-13 allocation/deallocation, which update the organization row first.
- **Booking path:** `lockQuota` does not lock the organization (XD-17 booking order is account → department → vehicle). A deallocation committing in parallel can make the booking use the F it read; that equals the serial order "booking, then deallocation", which BR2 allows. Accepted.
- **Rationale:** ADR 0003 names "the department row"; one module owns the row; `MANDATORY` makes it impossible to call the lock outside the booking transaction.
- **Alternatives:** separate `department_quota` table (needs its own RLS; same lock semantics) — rejected, adds a table for one column; advisory locks — rejected, not tied to the row; storing the effective quota — rejected, would need rewriting on every allocation change.

## R2 — Rules storage and snapshot
- **Decision:** one `use_rules` row per organization with a `version` counter; no history table. WW-30 copies the accepted conditions into the booking at acceptance (XD-09: department, vehicle type, maximum duration, minimum battery, turnaround, no-show, deposit; rules version as information only).
- **Rationale:** Jira AC2 "new values only apply to new bookings" is met by a copy in the booking; history would only be needed if bookings stored a version id and read it later.
- **Alternatives:** append-only versions table — more code, no consumer needs it; key-value table per parameter — weak typing.

## R3 — Defaults
- **Decision:** one `RuleDefaults` class in `organization.api` holding the Table 3.1 Organisation-scope defaults (120 min, 20 %, 10 min, 15 min, €10, 30 days, 10 min grace, €2 per 15 min, overdue factor 2, default A = 0.75), with a unit test that reads `doc/content/requirements/product-baseline.md` and fails if they differ. The migration backfill uses the same numbers; the test also reads a fresh organization's row.
- **Why `api`:** consumers in other modules (WW-29 horizon, WW-118 overtime) must read the same values and cannot reach `organization.domain`.
- **Margin A:** the value in use is WW-105's `organization.hub_margin` (per organization, default 0.75); `RuleDefaults` holds only the 0.75 default (coordinator decision 2026-12-07).
- **Not here:** staleness, SLA targets and the full-hub allowance (technical or contractual parameters; their owner stories keep them).

## R4 — Eligibility representation
- **Decision:** deny-list rows `(department_id, vehicle_type)` in `department_vehicle_type_restriction`. `eligibleTypes(departmentId)` returns catalogue minus restrictions, so consumers never interpret rows.
- **Type validation:** against the shared `VehicleType` enum (R8); no DB CHECK listing the values, so adding a type needs no migration and is allowed by default.

## R5 — Hub rule capacity and BR23
- **Decision:** nullable `rule_capacity` on WW-105's `hub` table, added by WW-105's migration (XD-03; coordinator resolution 2026-12-07). `HubRuleCapacityService` has no checks of its own: it calls WW-105's `HubCapacity.changeRuleCapacity(hubId, newRuleCapacityOrNull)` inside one transaction. That method locks organization → hub, checks rule ≤ physical (outcome `RULE_ABOVE_PHYSICAL`, plus a DB CHECK), occupancy and BR23, and writes the value itself. WW-23 maps the outcomes: `RULE_ABOVE_PHYSICAL` → `409 RULE_CAPACITY_ABOVE_PHYSICAL`, `BELOW_HUB_OCCUPANCY` → `409 HUB_CAPACITY_BELOW_OCCUPANCY`, `BELOW_ALLOCATED_FLEET` → `409 HUB_CAPACITY_BELOW_FLEET`, `ACCEPTED_WITH_MARGIN_WARNING` → saved with warning `HUB_MARGIN_LOW`, `HUB_NOT_FOUND` → 404 (WW-105 contracts/capacity-check.md; Developer contract with WW-105).
- **Rationale:** effective capacity is computed by WW-105's hub query in the same module; one table avoids a join and a second RLS policy; BR11/BR23 exist once (XD-01).

## R6 — Allocated vehicle count (F)
- **Decision:** consume WW-105's count port (XD-02). Every vehicle with `organization_id` = the organization counts, whatever its state or `active` flag.

## R7 — HTTP shape and errors
- **Decision:** sub-resources under `/api/v1/organizations/{orgId}`, `/api/v1/departments/{id}` and `/api/v1/hubs/{id}`. Codes per XD-14: 422 `VALIDATION_FAILED` only for malformed or out-of-domain input; 409 for refusals that depend on current state (`QUOTA_ABOVE_ALLOCATION`, `RULE_CAPACITY_ABOVE_PHYSICAL`, `HUB_CAPACITY_BELOW_OCCUPANCY`, `HUB_CAPACITY_BELOW_FLEET`, `USE_RULES_VERSION_CONFLICT`); 404 for unknown or other-tenant ids. See contracts/rules-http-api.md.

## R8 — Vehicle-type catalogue across modules
- **Decision:** move `VehicleType` from `fleet.domain` to `organization.api` (Developer contract with the fleet owner). Table 4.4 allows fleet → organization; organization needs no fleet import; existing ArchUnit rules already allow it.
- **Alternatives:** strings in organization plus a parity test against fleet's enum (two catalogues; rejected, duplication); organization → `fleet.api` (reverses Table 4.4; rejected); shared-kernel package (acceptable fallback).

## R9 — Frontend
- **Decision:** one "Rules of use" page in the client area with three forms (rules, department quotas and restrictions, hub rule capacities), reusing the existing page and form style in `Areas.tsx`; warnings shown as a status message (`role="status"`), errors linked to fields (WCAG 2.2 AA). The quota form shows configured and effective quota when they differ.
- **Tooling gap:** axe is adopted by ADR 0017 but no axe package is in `app/e2e/package.json` yet; adding it is a test-tooling task here unless another story lands it first.
