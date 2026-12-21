# Handoff: WW-90 — Business KPIs for client managers

Author handoff following [qa/handoff-contract.md](../../qa/handoff-contract.md). Facts only. The independent human review and QA verification are **pending**; nothing here is an approval.

## Process deviation (recorded, not resolved)

The spec and plan are **not formally approved** (QA Manual §2.3; T005 is open). On 2026-12-19 Nuno Costa, the story's assignee, authorized the agent to implement WW-90 before that approval, following the WW-117 and WW-89 precedent. The same day the PO (Afonso, #175) decided Q-01 to Q-05 and asked to advance what does not depend on the formal approval; the code follows those decisions. The PO's comment approves decisions, not files. The PR stays a **draft** until the spec and plan are approved and someone other than the implementer has checked the fixture by hand (T004, D16).

## 1. Input and scope

- **Jira key / branch / PR:** WW-90 / `WW-90-implementation` / draft PR. Base: `main` at `2691e726`. The spec folder is the #175 version with the PO decisions.
- **Input:** `spec.md`, `plan.md`, `test-design/README.md` (hand-computed fixture), PO decisions of 19 Dec (Q-01 B serviceable, Q-02 A history + consistency test, Q-03 A per-organization target with 90 % default, Q-04 366 days, Q-05 resolved repairs).
- **Implemented:**
  - reporting domain: `StateChange`, `VehicleTime`, `RepairSpan`, `AvailabilityRule` (`SERVICEABLE` default, `LITERAL` kept and tested), `BusinessKpis` (fractions 4 dp, uses/day 2 dp, MTTR hours 1 dp; reasons `NO_ACTIVE_TIME`, `NO_RESOLVED_REPAIR`, `SOURCE_UNAVAILABLE`, `TRIPS_NOT_RECORDED`).
  - reporting application: `BusinessKpiQuery`, one snapshot section per source (history, repairs, target), so a failing source makes only its KPIs unavailable.
  - maintenance: `maintenance.api.RepairTimes` + `JdbcRepairTimes` (`REPAIR` tickets with a `RESOLVED` event in `[from, to)`).
  - organization: V28 `use_rules.availability_target_percent` (default 90, NULL or 0–100), read by `organization.api.AvailabilityTargets` (the published `UseRules` record is unchanged).
  - web: `GET /api/v1/business-kpis?from=&to=` (`CLIENT_MANAGER`, managed organization from `TenantContextFilter`, 422 `VALIDATION_FAILED`).
  - iam: `TenantContextFilter` resolves the managed organization for both reporting routes (defect W90-F-01).
  - frontend: `BusinessKpisPanel` in the client area; `businessKpiFormat.ts`.
  - config: `work-wheels.reporting.business-kpis.trips-recorded-since`. Unset, it is the instant the V24 migration (trip table) ran in the deployment's database, so it is never earlier than the first trip (review of 20 Dec, W90-F-04 closed by design).
- **Left out:** T004 (independent hand check of the fixture), T005 (approval), T012 (k6 SLO5). Q-06 is answered (PO, 20 Dec): the operator edits the target (FR-008).

## 2. Verification (19 Dec 2026, local, Testcontainers)

| Command | Result |
|---|---|
| `./mvnw -o test -Dtest='BusinessKpi*Test,…ArchitectureTest'` | 46/46 (BusinessKpisTest 14 incl. jqwik, BusinessKpiQueryTest 4, Reporting 7, Maintenance 5, ArchitectureTest 16) |
| `BusinessKpiApiIT` | 8/8 (A: 0.0694 / 0.9167 SERVICEABLE, target 0.9 met / 1.00 / 14.3 h; B isolated; target 95 → not met, NULL → unavailable; RLS-only source; FR-006; no active time; 403/401; 422) |
| `BusinessKpiTripConsistencyIT` | 1/1 (3 real trips through the API: history trip starts and time in use equal the trip table, ±0.01 h) |
| `AcceptanceIT` (all Cucumber) | 579/579 after renaming one step that clashed with `AllocationSteps` |
| `AccessMatrixIT`, `ExistenceHidingIT`, `RouteCoverageIT`, `TenantContextFilterTest`, `TripDeadlineRaceIT` | 1449, 179, 1, 6, 8 — all pass |
| Full `./mvnw -o verify` (before the PO changes) | unit all pass; IT 3521/3523: the Cucumber step clash (fixed above) and one `TripDeadlineRaceIT` failure under load that passed 8/8 alone (same flake as W89-F-06) |
| frontend `vitest`, `lint`, `tsc -b` | pass |
| `make e2e BASE_PROJECT=ww90 PORT_OFFSET=80` | 180/180 (first run 177/178: my keyboard test pressed ArrowDown from "Last month", which selects "Custom"; Custom waits for the date form by design, so the test was wrong, not the page; fixed to ArrowUp as in WW-24) |

**Negative controls** (each applied, run, reverted): counting inactive time → 5 unit + 3 IT failures; counting `RELOCATION` tickets → MTTR assertions fail; removing the application's organization filter → IT still green (RLS alone isolates; kept as defence in depth).

- **Q-06 follow-up (20 Dec):**
  - `AvailabilityTargetIT` 11/11, with a negative control on the two-decimal rule;
  - `AccessMatrixIT`, `ExistenceHidingIT` and `RouteCoverageIT` pass;
  - unit tests 1428/1428 and vitest 323/323;
  - `make e2e BASE_PROJECT=ww90 PORT_OFFSET=85`: 182 passed, including both `availability-target.spec.ts` tests.

## 3. Open for humans
- T004: someone other than the implementer recomputes `test-design/README.md` by hand.
- W90-F-02: "no active time" takes precedence over "trips not recorded". Confirmed by the PO in the review of 20 Dec.
- W90-F-04: closed by design (default from the V24 migration instant); DevOps may set a later instant.
