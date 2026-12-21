# Feature Specification: WW-90 — Business KPIs for client managers

**Feature branch:** `WW-90-business-kpis`
**Created:** 2026-12-18 | **Updated:** 2026-12-19 (dependencies checked against `main` at `2691e726`) | **Status:** Draft for approval (not approved); the PO decided Q-01 to Q-05 on 19 Dec 2026 (below), formal approval of this file and the independent check of the fixture are still pending | **Assignee:** Nuno Costa
**Input:** [WW-90](https://work-wheels-tqs.atlassian.net/browse/WW-90) (read 2026-12-18, last updated 2026-12-16): description, six acceptance criteria and *Implementation details*. Requirements: [product baseline](../../doc/content/requirements/product-baseline.md) FR-C4, FR-O5, BR17, SLO5; gap N6. Definitions: [ADR 0013](../../doc/content/architecture/decisions/0013-vehicle-availability-faults-and-maintenance.md) (KPI formulas, active-time denominators). Product Specification §4.2 Table 4.3 is cited by Jira; check the numbering against the Google Doc before quoting it.

Drafted by Claude Code at Nuno's request (2026-12-18). It needs human approval of this spec and of [plan.md](plan.md) before `/speckit-implement` (QA Manual §2.3, D01/D05/D16). Jira asks for an independent oracle: a hand-computed fixture reviewed by QA ([test design](test-design/README.md)), reviewed by someone other than the implementer.

**Scope.** A client manager sees four KPIs for their organization over a chosen period: utilization, availability next to the contract target, uses per active vehicle per day, and mean time to repair. Technical metrics are WW-117; department quota usage is WW-24; the operator dashboard is WW-26.

**Not in scope:** an operator view across organizations, export, alerts on the KPIs, and any change to how states are recorded.

**Depends on (state on 2026-12-19, `main` at `2691e726`):**
- WW-91 vehicle lifecycle history: on `main` (#114). `fleet.api.VehicleLifecycleHistory` ("C3: read-only history for WW-90").
- WW-116/WW-35 tickets with their `RESOLVED` events: on `main`.
- WW-87/WW-88 trips: on `main` since #162. A trip start now records an `IN_USE` transition with cause `TRIP_STARTED` and a trip end one with `TRIP_ENDED` (`fleet.application.VehiclePlacementService`), so the history has `IN_USE` intervals from the first trip on. Periods before trip recording started still have none; FR-006 shows them as unavailable, never as 0 (Q-02).
- WW-24 reporting conventions (period, access, "unavailable"): on `main` (#115).

## Terms

| Term | Meaning (source) |
|---|---|
| Period | `from` (inclusive) to `to` (exclusive), Europe/Lisbon dates, both or neither; default last calendar month. Same rule as WW-24 |
| Active time | per vehicle, the time inside the period during which it was allocated to my organization **and** `active = true`, from the WW-91 history (ADR 0013: inactive time is excluded) |
| Time in use | active time spent in state `IN_USE` |
| Time available | active time **not in `MAINTENANCE`**: `AVAILABLE`, `RESERVED` and `IN_USE` count (PO decision Q-01, option B, 19 Dec 2026; ADR 0013 amended) |
| Trip start | a history entry whose `toState` is `IN_USE` and `fromState` is not (source: the lifecycle history, PO decision Q-02, with a consistency test against the trip records) |
| Active vehicle-days | total active time ÷ 24 h |
| Fault ticket | a `REPAIR` ticket (not `RELOCATION`, not `RECOVERY`) of my organization (ADR 0013 "only real faults") |
| Repair time | ticket `created_at` → its `RESOLVED` event, for tickets **resolved inside the period** |

## Acceptance criteria (Jira, 2026-12-18)

| Id | Criterion | Xray |
|---|---|---|
| AC1 | Utilization = time in use ÷ time active, for my organization and the selected period | umbrella WW-97, split per criterion (T002) |
| AC2 | Availability = time available ÷ time active, shown next to the contract SLA target | idem |
| AC3 | Uses per active vehicle per day and mean time to repair (fault tickets, opened to resolved) are shown | idem |
| AC4 | With a known test dataset, each value matches its formula | idem |
| AC5 | If source data is missing, the value shows "unavailable", never 0 | idem |
| AC6 | Managers from another organization can't see these KPIs | idem |

## Requirements

- **FR-001** `GET /api/v1/business-kpis?from=&to=` for `CLIENT_MANAGER` of an organization (the `ReportingAccess.MANAGED_ORGANIZATION` attribute, as WW-24). Any other role or no membership: 403. Invalid period: 422 `VALIDATION_FAILED` with the field.
- **FR-002** The answer has the period, and per KPI: `available` (boolean), `value` (number, null when unavailable), `unit`, and the inputs that produced it (numerator, denominator), so the screen and a tester can check the formula.
- **FR-003** Utilization (AC1) and availability (AC2) as fractions with 4 decimals (shown as % with 1 decimal). Availability also carries `target`: the organization's contract target, stored per organization with **90 % as the initial default** (PO decision Q-03, 19 Dec 2026) and whether it is met. When no target is configured, `target` is null with the reason "target unavailable", and "met" is not computed: a missing target is never shown as 0 % or as a miss (Francisco's review of 19 Dec, #175).
- **FR-004** Uses per active vehicle per day (AC3) = trip starts ÷ active vehicle-days, 2 decimals.
- **FR-005** Mean time to repair (AC3) = average repair time, in hours with 1 decimal, plus the number of tickets it averages.
- **FR-006** "Unavailable", never 0 (AC5): a KPI is unavailable when its denominator is 0 (no active time, no resolved fault ticket), when its source cannot be read (exception or timeout), or, for utilization and uses per day, when the period starts before trip recording started (proposal for Q-02, below). Trip recording starts at `tripRecordingSince` (`work-wheels.reporting.business-kpis.trips-recorded-since`): unset, the instant the trip-table migration (V24, the #162 code) ran in the deployment's database, so it is never earlier than the first trip; a configured value may only be later (review of 20 Dec, #179). A period that ends after now is measured up to now, so future time is never counted. A period that starts at or after it shows a real 0 as 0 (active vehicles, none used). A period that starts before it, even partly, shows utilization and uses per day as unavailable with the reason "trips not recorded before <date>"; availability and MTTR do not depend on trips and are still computed. The missing recording is never presented as zero usage (Francisco's review of 19 Dec, #175).
- **FR-007** Tenant isolation (AC6, BR17): every read runs in the caller's organization scope; history entries, tickets and vehicles of another organization never count. A vehicle that changed organization in the period counts only for the time it was mine.
- **FR-008** Time before a vehicle's first history entry is unknown and is not counted as active (C3 contract: no earlier state is invented).
- **FR-009** The page "Business KPIs" in the client manager's area: period picker, four tiles, the target next to availability, "unavailable" with its reason, keyboard and axe clean.
- **FR-010** SLO5: p95 below 800 ms with 25 concurrent users (k6 in WW-84).

## Edge cases

- A period with a vehicle active only part of the time: only that part counts (fixture V2).
- A vehicle inactive the whole period: excluded from every denominator (fixture V3).
- A state change exactly at `from` or `to`: an interval is clipped to `[from, to)`.
- A ticket opened before the period and resolved inside it: counted (resolution date decides); opened inside and still unresolved: not counted.
- A ticket resolved, reopened? Not possible today (`RESOLVED` is final, WW-35).
- A period longer than 366 days: 422 (Q-04, approved by the PO on 19 Dec 2026).
- A period that starts before `tripRecordingSince` and ends after it: utilization and uses per day unavailable ("trips not recorded before <date>"), availability and MTTR computed (FR-006, Q-02).

## Product Specification check (19 Dec)

Checked against the [Product Specification](https://docs.google.com/document/d/18p4Uql2_2QI4oAJW3QtpVEb1s9XcJhCKSQe9QsCZ5wk/edit) (read 19 Dec): FR-C4, §2.5 N6 and US21, §4.2 table 4.3, SLO5, BR16 and BR17.

**Matches:** utilization = time in use ÷ time active; availability = time available ÷ time active, compared with the contract; uses = trips started ÷ active vehicle-days; MTTR = mean opened-to-resolved time of fault tickets, excluding non-fault work (`RELOCATION`, `RECOVERY`); inactive time excluded from the denominators (table 4.3); tenant scope (BR17, N6); a missing source shown as unavailable, not zero (US21); SLO5.

**Not settled by the Product Specification:** whether "time available" counts `RESERVED` and `IN_USE` (Q-01), the SLA percentage and where it is stored (Q-03: BR16 makes SLA hours a contract term, but gives no availability target), and the longest period and the MTTR period rule (Q-04, Q-05). Francisco's source check of 19 Dec (#175) reaches the same result. No difference conflicts with the Product Specification.

## Decisions (PO)

See [review-questions.md](review-questions.md). The PO answered Q-01 to Q-05 on 19 Dec 2026 ([#175](https://github.com/Amorim3000/work-wheels/pull/175)):

| Question | Decision |
|---|---|
| Q-01 time available | option B: active and not in maintenance (`RESERVED` and `IN_USE` count) |
| Q-02 source | option A: the lifecycle history, with a consistency test against the trip records; a period without complete recording is "unavailable", never 0 |
| Q-03 target | option A: per organization, from each client's contract; **90 %** initial default; without a target, "target unavailable" |
| Q-04 longest period | 366 days |
| Q-05 MTTR | `REPAIR` tickets **resolved** in the period |
| Q-06 who sets the target | the operator (fleet manager), per client, 0–100 % or none (PO, 20 Dec, #179) |
| W90-F-02 | "no active time" takes precedence over "trips not recorded" (PO, review of 20 Dec) |

The PO's comment approves these decisions and the direction, not this file: formal approval of spec and plan and the independent check of the fixture by someone other than the implementer (D16) are still pending.

**Q-06, answered by the PO on 20 Dec 2026 (#179):** the target is set per client in its contract, 90 % by default, and the **operator** configures and changes it in the application.
- **FR-008** The fleet manager reads and sets a client organization's target: `GET` and `PUT /api/v1/organizations/{id}/availability-target`, through the Availability target panel in Fleet → Organizations.
  - The target is a percentage from 0 to 100 with at most two decimals.
  - `null` removes the target, and the client's KPI page then says "target unavailable".
  - Client managers and every other role are refused (403).
