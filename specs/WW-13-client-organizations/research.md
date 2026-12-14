> Status: Draft — review consolidated 2026-12-07; not approved. Pending: XD-06, XD-07, XD-04 (PO); XD-01/XD-02/XD-17 (WW-105 developer contract).

# WW-13 — Research

Engineering findings behind plan.md, and the decision register for this story. Product questions and their outcomes are in [review-questions.md](review-questions.md).

## Decision register (2026-12-07)

| ID | Decision | Provenance | Source |
| --- | --- | --- | --- |
| W13-01 | Create organization, register hubs, allocate, place, activate are independent operations. | Reviewer decision | XD-06; RQ-1 |
| W13-01b | Rewording of AC1, AC2, AC3, AC6 for the staged flow. | Pending PO approval | XD-06; spec.md AC table |
| W13-02 | Reuse organization creation unchanged, including "General" (V8). | Reviewer decision | XD-06; Organizations.java |
| W13-03a | Organizations without hubs and vehicles are valid. | Reviewer decision | XD-06 |
| W13-03b | Any positive allocation that breaks BR23 is refused. | Official requirement | BR23, ADR 0011, XD-01 |
| W13-04 | New operation: allocate a positive whole number to an existing organization. | Reviewer decision | RQ-1, RQ-2 |
| W13-05 | All or nothing; on shortage show the eligible count; organizations and hubs untouched. | Official requirement | Jira AC2, AC5; RQ-5 |
| W13-06 | Eligible = `organization_id IS NULL` and state `AVAILABLE`, any `active` flag. | Reviewer decision | RQ-3; ADR 0013 |
| W13-07 | Deterministic automatic pick (ascending maintenance lock key, then id; amended 2026-12-13, FR-006); no manual pick, no per-type quotas, no optimisation. | Reviewer decision | RQ-8 |
| W13-08 | Allocation changes only the organization (and version); `currentHub`, state and `active` kept. | Reviewer decision, consistent with D-05 (WW-107, PR #80 not merged yet) and ADR 0013 | XD-13 |
| W13-09 | First client administrator = `CLIENT_MANAGER`, invited through the existing flow, separate step, no Authentik/SMTP in the allocation transaction. | Reviewer decision | RQ-4; XD-15 |
| W13-10 | `ADMIN` keeps the read-only organization metadata list; no creation, allocation or business data. | Reviewer decision | RQ-6; ADR 0014; XD-15 |
| W13-11 | Organization name validation unchanged (case-sensitive unique). | Reviewer decision | RQ-7 |
| W13-12 | "Q10" removed; references are Appendix B, D-05 and BR23 (Jira text fix requested from the PO). | Reviewer decision | RQ-2 |
| W13-13 | WW-13 stays in I4. | PO decision D-14 (WW-107, PR #80 not merged yet) | — |
| W13-14 | BR23 only through WW-105's `HubCapacity.admitAllocation`; no WW-13 counter; F per XD-02. | Developer contract with WW-105 | BR23; XD-01, XD-02 |
| W13-15 | Allocation lives in `fleet`, not in an organization orchestrator. | Engineering recommendation | Table 4.4 (R2) |
| W13-16 | Lock order organization → maintenance locks → vehicle rows, ascending lock key (amended 2026-12-13); plain `FOR UPDATE`, no `SKIP LOCKED`. | Engineering recommendation | XD-17 (agreed with WW-105/WW-23 as part of their contracts); R3 |
| W13-17 | HTTP: 409 `INSUFFICIENT_VEHICLES`, 409 `HUB_CAPACITY_BELOW_FLEET`, 422 `VALIDATION_FAILED`, 404 unknown organization, warnings array with `HUB_MARGIN_LOW`. | Engineering recommendation | ADR 0016; XD-14 |
| W13-18 | Optional `expectedAllocatedCount` guard against accidental double submit. | Engineering recommendation | R8 |
| W13-19 | General quota after allocation: option (a) keep / (b) raise to new F when still equal to old F; WW-13 does not touch department quotas until decided. | Pending PO approval | XD-07 |
| W13-20 | No migration; any future one named by purpose, next free number at rebase. | Engineering recommendation | XD-20 |

## R1 — How "unallocated" is represented today

- **As found:** `vehicle.organization_id IS NULL`. Nothing to migrate.
- **Evidence:** V1__vehicle.sql ("organization_id is the allocation (US01) and is independent of state", nullable, no FK); V7__tenant_row_level_security.sql ("NULL for unallocated vehicles: only operator scope sees them"); fleet/domain/Vehicle.java (new vehicles unallocated); organization/SyntheticDataset.java (null = "operator pool"). The operator organization (V4) never owns a vehicle.
- **Rejected:** allocating the pool to the operator organization (makes the operator a tenant of its own vehicles; contradicts V7, the seed and D-05, where "operator's location" is a place, not an allocation).

## R2 — Where allocation lives

- **Recommendation:** in `fleet` (owner of `vehicle`). Table 4.4 lets fleet depend on organization and not the reverse; fleet already imports `organization.api`. Fleet calls WW-105's `HubCapacity.admitAllocation` and updates its own rows.
- **Withdrawn:** the earlier design (organization orchestrator calling a new `fleet.api.allocateUnallocated`, plus `countAllocated`) would make organization depend on fleet while fleet implements `organization.api.HubOccupancy`: a package cycle against Table 4.4. WW-105 flags the same problem for `SyntheticDataLoader` and moves it to an application-level package (XD-16).
- **Rejected:** organization updating `vehicle` with JdbcClient (crosses into another module's table).

## R3 — Locking and "never the same vehicle twice"

- **Recommendation:** organization lock (by `admitAllocation`) → `SELECT … ORDER BY id LIMIT k FOR UPDATE` → conditional `UPDATE … WHERE organization_id IS NULL AND state = 'AVAILABLE'` with `version = version + 1`, row count must be k. Correctness comes from the database (ADR 0003).
- **Why plain `FOR UPDATE`, not `SKIP LOCKED`:** an administrative, rare operation; waiting is fine and gives no false shortages from rows another transaction later releases (report decision).
- **PostgreSQL detail (to be verified by concurrency test 5, not assumed):** at READ COMMITTED, a row the query waited on is re-checked after the other transaction commits and skipped if it no longer matches. In the plain form `SELECT … ORDER BY id LIMIT k FOR UPDATE` the lock is applied before the limit, so the scan should continue to the next eligible row and return k rows when enough exist. Fewer rows are a known effect only when the `LIMIT` sits in a subquery or CTE beneath the lock; that form is not used. If test 5 still shows a short result, add one re-pick after a recount; otherwise no retry code.
- **Alternatives:** optimistic only with `@Version` retries (more code); advisory or distributed locks (not used in the codebase; rejected, KISS); locking a "pool" row (adds a lock not in XD-17; rejected).

## R4 — BR23 coupling (XD-01, XD-02, F12 option A)

- WW-105 publishes `organization.api.HubCapacity.admitAllocation(organizationId, additionalVehicles)` returning `CapacityDecision(outcome, sumEffectiveCapacity, allocatedVehicles)`; it is `Propagation.MANDATORY`, locks the organization row, counts F through `HubOccupancy.vehiclesAllocatedTo` (implemented by fleet) and applies the BR23 rule with margin A from `organization.hub_margin` (rule as stated in WW-105 `contracts/capacity-check.md`; not restated here).
- WW-13 calls it **before** updating vehicles, so the count is F (before) + k: no double counting.
- F counts every allocated vehicle whatever its state or `active` flag (XD-02); WW-13 does not define which vehicles count.
- Worked numbers (oracle for WW-13's tests, derived from XD-01): C = 80, F = 50: +10 → 60 silent; +11 → 61 warning; +30 → 80 warning; +31 → 81 refused. C = 0 (new organization): +1 refused.

## R5 — First client administrator

The existing flow covers it: `FLEET_MANAGER` → `CLIENT_MANAGER` invitation into the client organization's "General" department (organization/InvitationService.java), Authentik compensated on rollback; the Fleet area already has the form (Areas.tsx). No backend change; only UI preselection of the new organization. Identity-provider or mail outages affect only the invitation step (existing `502 IDENTITY_PROVIDER_UNAVAILABLE` / `MAIL_UNAVAILABLE`), never organization or allocation.

## R6 — Lost update with vehicle edits

`PostgresVehicleRepository.update` copies `organizationId` from the domain object built from an earlier read and relies on `@Version` (VehicleEntity.java). A bulk SQL update that does not bump `version` would let a concurrent edit restore NULL. Hence the version bump and a regression IT.

## R7 — HTTP codes (XD-14)

- New allocation endpoint: 401/403 at the gate; 404 `ORGANIZATION_NOT_FOUND` for an unknown id or the operator organization; 409 `HUB_CAPACITY_BELOW_FLEET`; 409 `INSUFFICIENT_VEHICLES` with `available`; 409 `ALLOCATION_CHANGED` (optional guard, R8); 422 `VALIDATION_FAILED` with `fields`; success 200 with `warnings: [{code: "HUB_MARGIN_LOW", detail}]` when below the margin.
- Existing `POST /api/v1/organizations` answers `400 INVALID_REQUEST` for validation today. WW-13 reuses that endpoint unchanged, so the difference with XD-14 (422 `VALIDATION_FAILED`) stays; recorded as an escalation, not fixed here.

## R8 — Accidental double submit

An additive operation cannot be made idempotent without remembering requests. Proposal: optional `expectedAllocatedCount` (the F the operator saw); compared after the organization lock; mismatch → 409 `ALLOCATION_CHANGED` with the current F. No table, no key store. Needs developer agreement; XD-14's "idempotent repeat → 200" does not apply to this operation (escalated).

## R9 — Quota consequence (XD-07)

"General" is created with quota = F at creation = 0. Allocation does not touch departments, so after allocating 20 vehicles General's effective quota is min(0, 20) = 0 and nobody can book until the Client Manager raises it (WW-23). PO alternatives (a) keep, (b) raise General to the new F only when its configured quota still equals the old F. If (b) is chosen, WW-13's transaction would also lock the "General" department after the organization (XD-17 order organization → department → vehicle) and write WW-23's quota column: developer contract with WW-23. Not decided here.
