> Status: Draft — review consolidated 2026-12-07; not approved. Pending: see [spec.md](spec.md) status line.

> This file is history. The original questions and text are kept as written on 2026-12-07; each question ends with an "Outcome (2026-12-07)" block from the consolidated review. Cross-cutting outcomes follow the decision register (XD-nn ids); where the WW-23 review report differed from the register, the register was followed and the difference is listed at the end.

# WW-23 — Open decisions and inconsistencies for review

Every recommendation below is a **recommendation**, not a decision. Nothing here is approved until the named decider answers. Blocking levels: *blocks the spec* (the AC cannot be written testably), *blocks implementation* (the spec can be reviewed but that part cannot be built), *non-blocking*.

Summary

| # | Decision | Blocking | Decides |
| --- | --- | --- | --- |
| RQ-01 | Limits of maximum duration | blocks implementation (AC2 validation) | PO |
| RQ-02 | Limits of minimum battery | blocks implementation (AC2) | PO |
| RQ-03 | Limits of turnaround | blocks implementation (AC2) | PO |
| RQ-04 | Limits of no-show | blocks implementation (AC2) | PO |
| RQ-05 | Limits, currency and editability of the deposit | blocks implementation (deposit field) | PO |
| RQ-06 | Hub rule capacity lower bound and below current occupancy | blocks implementation (AC4) | PO |
| RQ-07 | Quota lower bound, unset quota, allocation falling below quota | blocks implementation (AC1); unset quota blocks WW-30 | PO |
| RQ-08 | Eligibility with no entries ("Q10") | blocks the spec for AC3 | PO |
| RQ-09 | Which other Organisation-scope parameters are in this story | non-blocking for AC1-AC6; blocks consumers that need them | PO |
| RQ-10 | Snapshot moment for values used after booking | blocks the WW-30 contract (AC2) | PO (behaviour), team (storage) |
| RQ-11 | Effective capacity of a hub without rule capacity; storage owner | blocks implementation (AC4) | PO (default), engineering with WW-105 (storage) |
| RQ-12 | Who may read the rules | non-blocking | PO |
| RQ-13 | Vehicle types across the module boundary | blocks implementation (AC3) | engineering |
| RQ-14 | Source of the allocated-vehicle count | blocks implementation (AC1, AC4) | engineering with WW-105 |
| RQ-15 | Where the quota is stored; RLS on `department` | blocks implementation (AC1, ADR 0003 lock) | engineering with WW-22 |
| RQ-16 | Story size and possible split | non-blocking | team (Planning Poker) |

Outcome summary (2026-12-07)

| # | Outcome | Status |
| --- | --- | --- |
| RQ-01..RQ-04 | Official defaults kept; configuration limits not in any source | Open, blocking the limit validation only; Pending PO approval (PO), XD-21 |
| RQ-05 | €10 official default, not editable in WW-23 | Reviewer decision, listed for PO confirmation (WW-153) (corrected 2026-12-07) |
| RQ-06 | Below occupancy refused; 0 only for an empty hub with BR23 true (XD-03) | Decided by reviewer |
| RQ-07 | Configured vs effective quota, initial = F, 0 valid, 409 above F (XD-07, XD-14) | Decided by reviewer; General-at-0 consequence Pending PO approval |
| RQ-08 | Per-department deny-list; Q10 is not an authority | Reviewer decision, listed for PO confirmation (WW-153); Pending PO approval (changes Jira AC3) |
| RQ-09 | Defaults centralized in one source, not editable | Reviewer decision, listed for PO confirmation (WW-153) (corrected 2026-12-07) |
| RQ-10 | Snapshot at acceptance (XD-09) | Developer contract with WW-30/31/87; type-eligibility preservation Pending PO approval |
| RQ-11 | No rule = physical; `hub.rule_capacity` (XD-03) | Decided by reviewer; Developer contract with WW-105 |
| RQ-12 | Client manager only | Decided by reviewer |
| RQ-13 | `VehicleType` moved to `organization.api` | Engineering recommendation; Developer contract with the fleet owner |
| RQ-14 | One allocated count, every allocated vehicle (XD-02) | Resolved by the register |
| RQ-15 | `department.quota`; RLS by WW-22 (XD-16) | Engineering decision; Developer contract with WW-22 |
| RQ-16 | Planning Poker | Open, non-blocking (team) |

---

## RQ-01 — Limits of the maximum duration

- **Context and source.** Jira AC2: "Rule values can be changed within their limits (defaults: 120 min maximum …)". Jira Sources say Table 3.1 holds "all parameters and bounds", but Table 3.1 has three columns only (parameter, default, scope/boundary); its boundary column describes the enforcement boundary ("equal accepted, +1 min refused"), not the range a client may choose. No other source gives limits.
- **Why it matters.** AC2 cannot be tested without limits; WW-30 needs to know whether, for example, 0 or 24 h are possible. BR8 needs a bounded interval, so a maximum must exist.
- **Alternatives.**
  1. Fixed range, for example 15–480 min. Simple to test; the numbers need PO approval.
  2. Only a lower bound (> 0) and an upper bound tied to another rule (for example less than the 30-day horizon). Fewer arbitrary numbers, but very long bookings could monopolise vehicles, the frustration FR-C1 addresses.
  3. Not editable in I4: keep the default only. Smallest change; contradicts AC2.
- **Recommendation.** Alternative 1 with PO-chosen numbers, stated in whole minutes, because AC2 asks for limits and only a fixed range gives a testable boundary pair.
- **Blocking:** blocks implementation of the maximum-duration field. **Decides:** PO.

- **Outcome (2026-12-07).** Default 120 min stays (Official requirement, Table 3.1). Product limits: **Open, blocking the limit validation only** (defaults and the technical domain can ship). Provenance: Pending PO approval. Evidence: Table 3.1 has defaults and enforcement boundaries, not configuration ranges; the 15–480 example above is withdrawn as an invented number. Question for the PO: "What are the minimum and maximum maximum-duration a client may set (whole minutes)?" Owner: PO.
- **Coordinator correction (2026-12-07, after independent review).** Cross-cutting ID: XD-21 (configuration limits, Pending PO approval).

## RQ-02 — Limits of the minimum battery

- **Context and source.** AC2 default 20% (BR4, Table 3.1). No limits in any source.
- **Why it matters.** 0% disables the battery check; 100% would make almost no vehicle usable. D-02 (tier b) makes unknown/stale battery count as insufficient at start, which interacts with any value.
- **Alternatives.** 1. Range such as 10–50%. 2. Any whole percent 0–100 (physical range only). 3. Not editable.
- **Recommendation.** Alternative 1 with PO numbers: a floor protects users from being given an empty vehicle; 0–100 alone does not protect the BR4 intent.
- **Blocking:** blocks implementation of that field. **Decides:** PO.

- **Outcome (2026-12-07).** Default 20 % stays (Official requirement). Product limits: **Open, blocking the limit validation only**; Pending PO approval. The 10–50 % example above is withdrawn as invented. Technical domain until then: 0–100 % (Engineering recommendation). Question for the PO: "What range of minimum battery may a client set?" Owner: PO.
- **Coordinator correction (2026-12-07, after independent review).** Cross-cutting ID: XD-21 (configuration limits, Pending PO approval).

## RQ-03 — Limits of the turnaround

- **Context and source.** AC2 default 10 min (BR22). No limits.
- **Why it matters.** 0 removes the buffer; the BR22 boundary test (10:10 vs 10:09) is parameterised by it. See RQ-10 for changes between bookings.
- **Alternatives.** 1. Range such as 0–60 min. 2. Range with a non-zero floor (5–60). 3. Not editable.
- **Recommendation.** Alternative 1 or 2; the PO chooses whether a zero buffer is acceptable for a charging pool.
- **Blocking:** blocks implementation. **Decides:** PO.

- **Outcome (2026-12-07).** Default 10 min stays (Official requirement). Product limits: **Open, blocking the limit validation only**; Pending PO approval. Technical domain until then: ≥ 0 min (Engineering recommendation). Each booking keeps its own turnaround (XD-09). Question for the PO: "What range of turnaround may a client set, and is 0 allowed?" Owner: PO.
- **Coordinator correction (2026-12-07, after independent review).** Cross-cutting ID: XD-21 (configuration limits, Pending PO approval).

## RQ-04 — Limits of the no-show

- **Context and source.** AC2 default 15 min (BR21; D-15 tier b: a booked trip can start from start until start + no-show). No limits.
- **Why it matters.** A no-show longer than the maximum duration makes no sense; 0 would release a booking at its start.
- **Alternatives.** 1. Range such as 5–60 min. 2. Upper bound tied to the maximum duration (no-show < maximum duration). 3. Not editable.
- **Recommendation.** Alternative 1 plus the cross-rule constraint of alternative 2, if the PO agrees that the constraint is product behaviour.
- **Blocking:** blocks implementation. **Decides:** PO.

- **Outcome (2026-12-07).** Default 15 min stays (Official requirement). Product limits: **Open, blocking the limit validation only**; Pending PO approval. Technical domain until then: ≥ 1 min. Short bookings: the start deadline is min(start + no-show, end) (Reviewer decision, XD-09; WW-87 contract), so no cross-rule constraint and no artificial minimum duration is needed. Question for the PO: "What range of no-show may a client set?" Owner: PO.
- **Coordinator correction (2026-12-07, after independent review).** Cross-cutting ID: XD-21 (configuration limits, Pending PO approval).

## RQ-05 — Deposit: limits, currency, precision, editability

- **Context and source.** Jira Design: "The deposit amount is also a per-organization parameter (default €10), used by WW-87." Table 3.1: "€10 — Organisation; simulated, hold at start". AC2 does not list it. No limits, no currency rule (EUR implied), no precision.
- **Why it matters.** WW-87 holds this amount through Stripe (test mode, ADR 0012); the stored form must match what WW-87 sends.
- **Alternatives.** 1. Store and publish, but not editable in I4 (default only). 2. Editable within a PO range in whole euros. 3. Editable in cents with a range.
- **Recommendation.** Alternative 1 for I4 (smallest change; AC2 does not ask for it), stored in integer cents with currency EUR so that WW-87 and a later edit need no migration. The PO confirms.
- **Blocking:** blocks implementation of the deposit field (the default is publishable). **Decides:** PO.

- **Outcome (2026-12-07).** **Decided by reviewer, pending PO approval** (scope only). Deposit stays at the official €10 (Official requirement, Table 3.1), stored once in `RuleDefaults`, published to WW-87, not editable in WW-23 (Reviewer decision). No `use_rules` column until a story makes it editable. Evidence: Jira AC2 names four parameters; the deposit appears only in the Design notes. Non-blocking.
- **Coordinator correction (2026-12-07, after independent review).** Provenance: **Reviewer decision, listed for PO confirmation (WW-153)**.

## RQ-06 — Hub rule capacity: lower bound and current occupancy

- **Context and source.** AC4 gives the upper bound (physical capacity) and the BR23 aggregate check. BR11: "A hub never holds more vehicles than its capacity". Nothing says what happens when the client lowers the rule capacity below the vehicles currently at the hub (D-05 counting, tier b), or whether 0 is allowed.
- **Why it matters.** Accepting the change creates a hub that already holds more than its capacity, contradicting BR11's wording; refusing it may block a legitimate plan to empty a hub.
- **Alternatives.** 1. Refuse while current occupancy > new value (BR11 holds literally). 2. Accept; the hub refuses returns until occupancy drops (like AC5 for quotas). 3. Accept with a warning.
- **Recommendation.** Alternative 1: it keeps BR11 literally true and needs no new state; the client can lower it after relocation (WW-33). 0 allowed only if alternative 1 holds. PO decides because the behaviour is visible.
- **Blocking:** blocks implementation of AC4. **Decides:** PO. Also coordinate with WW-105 (same lock, F12).

- **Outcome (2026-12-07).** **Decided by reviewer** (XD-03), consistent with Official BR11. A rule capacity below current occupancy (vehicles with `currentHub` = hub, D-05) is refused with `409 HUB_CAPACITY_BELOW_OCCUPANCY`; 0 is accepted only for an empty hub and only if BR23 still holds. Check runs through WW-105's capacity contract under organization → hub locks (XD-17). Not PO-approved as a separate decision; it keeps BR11 literal. Non-blocking.

## RQ-07 — Quota: lower bound, unset quota, allocation falling below quota

- **Context and source.** BR2 gives the upper bound only. Table 3.1 has no quota row, so no default exists. WW-22 creates departments; V8 makes a default department per organization; none has a quota.
- **Why it matters.** WW-30 needs to know how to treat a department with no quota; without an answer it must refuse every booking or allow unlimited ones. The WW-30 lock contract returns this value.
- **Alternatives (unset quota).** 1. Unset means "no department limit" (only vehicle availability limits). 2. Unset means quota 0 (no bookings until set). 3. A new department gets quota = allocated vehicles at creation.
- **Recommendation.** Alternative 3 is the safest default for demos and keeps BR2 true; alternative 2 is the safest for fairness. PO chooses. Quota 0 allowed (a department that may not book) if the PO agrees; negative values refused as invalid input.
- **Allocation falling below a quota** (WW-13 removing vehicles): BR2's bound would be broken by a later allocation change, not by this story. Options: WW-13 refuses the deallocation; quotas are capped automatically; or booking treats quota as min(quota, allocated). Recommendation: booking-time cap (no data rewrite), decided with WW-13 and WW-30.
- **Blocking:** blocks implementation of AC1; unset-quota semantics block WW-30. **Decides:** PO.

- **Outcome (2026-12-07).** **Decided by reviewer, pending PO approval for one consequence** (XD-07). Configured quota on `department.quota`, whole number ≥ 0; 0 is valid and blocks new bookings; negative → 422. Above current F → `409 QUOTA_ABOVE_ALLOCATION` (XD-14; this file previously said 422). Effective quota = min(configured, F); when F drops the configured value is kept and the effective value recovers when F rises. Sum of quotas may exceed F. Initial quota of a new department = F at creation, no automatic raise later (Reviewer decision); backfill of existing departments = F at migration (Engineering recommendation). Peak simultaneity over the requested interval, half-open, turnaround excluded; algorithm and tests are WW-30's. **Pending PO approval:** a new organization's General department starts at quota 0 (F = 0 at creation), so nobody books until Rui raises it. Example: organization created Monday, 10 vehicles allocated Tuesday, Marta's booking refused with `QUOTA_EXCEEDED` until Rui sets General's quota. Options: (a) keep (recommended); (b) allocation raises General's configured quota to the new F only when it still equals the old F. Owner: PO. Blocking only the choice between (a) and (b) in WW-13's allocation; WW-23 can be built for (a).

## RQ-08 — Eligibility with no entries ("Q10")

- **Context and source.** Jira Open decisions: "Q10 optional eligibility semantics". Appendix B has **no Q-ids**; no "Q10" exists in the Product Specification or the repository (digest note; `git grep` finds none). WW-29 says "Uses eligibility rules from WW-23 when available (until then all types are eligible)", which describes an interim, not a decision. `domain-model.mmd` puts `eligibleVehicleTypes` on the organization's `UseRules`, not on the department.
- **Question.** What is meant by Q10? Most likely: does a department with no eligibility entries allow all types or none, and are eligibility rules per department or per organization?
- **Why it matters.** AC3 cannot be tested without it; WW-29/WW-30 filter on it; a new vehicle type added by the operator would silently be allowed or forbidden.
- **Alternatives.** 1. Deny-list: entries name forbidden types; none = all allowed. New types allowed by default. Matches the N9 example ("a rule excluding cargo bikes"). 2. Allow-list: entries name allowed types; none = nothing allowed. Safest; every new department and type needs setup. 3. Allow-list with an "all types" default created for each new department.
- **Recommendation.** Alternative 1: it matches the N9 wording, WW-29's interim behaviour and keeps existing departments working with no migration of data. Per department, as FR-C1, N9 and AC3 say.
- **Blocking:** blocks the spec for AC3. **Decides:** PO.

- **Outcome (2026-12-07).** **Decided by reviewer, pending PO approval** (Jira AC3 lists the semantics as an open PO decision). Per department (Official requirement: FR-C1, N9, BR4, AC3). Deny-list: no rows = all known types allowed; every type restricted = no new bookings; a type added later is allowed until restricted; unknown types → 422. WW-29/WW-30 consume the resolved allowed set. Evidence: the official Product Specification has no question "Q10"; Appendix B historical item 10 is about vehicle faults and telemetry, so "Q10" is not an authority and is removed from spec.md. The `domain-model.mmd` placement of `eligibleVehicleTypes` on the organization's `UseRules` is wrong (I-3): proposed diagram fix, not done here. Accepted eligibility is preserved on existing bookings, also across transfers (XD-09, Pending PO approval as a BR4 clarification). Term: vehicle-type eligibility, not user/account eligibility (XD-10). Question for the PO: "Confirm per-department restrictions (deny-list) with all types allowed by default, and remove the Q10 reference from WW-23." Not blocking the design; blocks marking AC3 approved.
- **Coordinator correction (2026-12-07, after independent review).** Provenance: **Reviewer decision, listed for PO confirmation (WW-153)**; and **Pending PO approval**, because it changes Jira AC3 (removal of the Q10 reference).

## RQ-09 — Other Organisation-scope parameters

- **Context and source.** Table 3.1 marks as "Organisation": booking horizon (30 days), overtime grace (10 min), overtime rate (€2 / 15 min), overdue factor (2), hub margin A (0.75); the full-hub allowance is "Approved extra time". `domain-model.mmd` lists them in `UseRules`. Jira AC2 names four; the Design adds the deposit.
- **Why it matters.** WW-29 (horizon), WW-118 (overtime, overdue) and WW-105 (A) need these values. If this story does not publish them, each consumer would read the default from somewhere else, and Jira says "never hard-code other values".
- **Alternatives.** 1. Publish read-only defaults for all of them now; edit later. 2. Publish and allow editing of all. 3. Publish only AC2 + deposit; consumers use the product-baseline defaults until a later story.
- **Recommendation.** Alternative 3 for the story scope (ponytail: only what the ACs ask), with the PO confirming; alternative 1 is a cheap extension if consumers ask for it.
- **Blocking:** non-blocking for WW-23's ACs. **Decides:** PO.

- **Outcome (2026-12-07).** **Decided by reviewer** (scope), Engineering recommendation for placement. All Table 3.1 Organisation-scope values keep their official defaults, are not editable here, and come from one `RuleDefaults` class in `organization.api` read by WW-29, WW-105, WW-118 (no duplicated constants). Staleness, SLA targets and the full-hub allowance are technical or contractual, not client rules, and stay with their owner stories. Margin A has no configuring story (C12): default 0.75 used as an exact ratio 3/4. Non-blocking.
- **Coordinator correction (2026-12-07, after independent review).** Provenance: **Reviewer decision, listed for PO confirmation (WW-153)**.
- **Coordinator correction (2026-12-07, after independent review).** Margin A is not read from `RuleDefaults`: its source is WW-105's `organization.hub_margin` (per organization, default 0.75, no write path in I4; Reviewer decision D-WW105-06). `RuleDefaults` holds only the 0.75 default; WW-29 and WW-118 remain its consumers.

## RQ-10 — When a booking takes its rule values

- **Context and source.** AC2: "New values only apply to new bookings." Maximum duration and turnaround are used at booking time; minimum battery (BR4, checked at trip start), deposit (BR12, held at start) and no-show (BR21, start + no-show) are used later, by WW-87.
- **Why it matters.** "Applies only to new bookings" can mean the booking stores the values (snapshot) or that later checks read the current values. A turnaround change also raises: between an old booking (stored buffer 10) and a new one (buffer 20), which buffer applies?
- **Alternatives.** 1. Snapshot all five values at booking creation (WW-30 stores them). 2. Snapshot booking-time values; read battery, deposit and no-show at trip start (current values). 3. Store only the rules version id; WW-87 reads that version (needs history rows).
- **Recommendation.** Alternative 1: it is the literal reading of AC2, needs no rules history, and gives WW-87 stable values. For the turnaround: the existing booking's stored buffered range stays; the new booking's own buffer applies after its own end (the exclusion constraint then holds both), PO to confirm.
- **Blocking:** blocks the WW-30 snapshot contract. **Decides:** PO (behaviour), WW-30 owner (storage).

- **Outcome (2026-12-07).** **Developer contract with WW-30/WW-31/WW-87 owner** (Afonso Amorim, WW-30 developer role), XD-09. Alternative 1 adopted: WW-30 stores at acceptance department, vehicle type, maximum duration, minimum battery, turnaround, no-show, deposit (rules version as information only); no rule history. Each booking keeps its own turnaround (booking ending 10:00 with buffer 10 keeps blocking to 10:10 after the rule moves to 20). Current state still applies (vehicle state, blocking faults, telemetry D-02, account, allocation, current hub capacity). Modify/extend revalidates against current rules atomically and keeps the original on failure (D-09, PO decision recorded in WW-107, PR #80 not merged yet). Preserving accepted type eligibility is **Pending PO approval** as a BR4 clarification. Blocks WW-30's design until agreed, not WW-23.

## RQ-11 — Effective capacity without a rule; who stores rule capacity

- **Context and source.** BR23: effective capacity is "the client's rule, which never exceeds the operator's physical capacity". A newly registered hub (WW-105) has no client rule yet. Ownership matrix: WW-105 owns the hub entity and the hub query (effective capacity); WW-23 owns hub rule capacity.
- **Alternatives (default).** 1. No rule = physical capacity. 2. No rule = 0 (hub unusable until the client sets it). **(storage)** a. a nullable `rule_capacity` column on WW-105's `hub` table, written by WW-23's service. b. a separate WW-23 table keyed by hub.
- **Recommendation.** Default 1 (a new hub is usable; BR23 then counts physical places). Storage a, agreed with WW-105 on day 1, because WW-105's query computes effective capacity in the same module and table.
- **Blocking:** blocks implementation of AC4. **Decides:** PO (default), engineering with WW-105 (storage).

- **Outcome (2026-12-07).** **Decided by reviewer** (default) and **Developer contract with WW-105** (storage), XD-03. No rule = effective capacity is physical. Storage: nullable `rule_capacity` on WW-105's `hub` row. Effective ≤ physical always; WW-105 refuses lowering physical below an explicit rule capacity. BR11/BR23 use the current effective capacity, never a value stored in a booking. Blocks AC4 until WW-105's table and contract exist.

## RQ-12 — Who may read the rules

- **Context.** AC6 covers changes only. BR17 lets operator roles cross organizations. ADMIN has no business permissions (`organization/api/Role.java`).
- **Alternatives.** 1. Client manager of the organization only (HTTP); modules via `organization.api`. 2. Also fleet manager read-only (operator support). 3. Also employees read-only (to see why a booking is refused).
- **Recommendation.** Alternative 1 for I4; booking refusals already carry the reason code (ADR 0003).
- **Blocking:** non-blocking. **Decides:** PO.

- **Outcome (2026-12-07).** **Decided by reviewer** (least privilege). HTTP reads and writes: client manager of the organization only; ADMIN has no business permissions; other modules use `organization.api`. No other read role without a requirement. Not PO-approved; non-blocking.

## RQ-13 — Vehicle types across the module boundary (engineering)

- **Context.** Types are a fleet enum, `fleet/domain/VehicleType.java:3-7`, values "PROPOSED … not confirmed". Table 4.4: organization may depend only on iam; fleet depends on organization. ArchUnit forbids other modules from reaching `fleet.domain` (`ArchitectureTest.java:43-53`). Note: `organization/SyntheticDataLoader.java` already imports `fleet.api` (seed only).
- **Alternatives.** 1. Store type codes as strings in organization; validate in the web layer against a list exposed by `fleet.api` (adds organization → fleet.api, the reverse of Table 4.4). 2. Move the type list to a shared kernel package both modules may read. 3. Store strings, validate with a database check constraint duplicating the enum, plus a test that compares both lists.
- **Recommendation (proposed, pending review).** Alternative 3: no new module dependency, and the parity test fails if fleet adds a type. Revisit when the PO confirms the types.
- **Blocking:** blocks implementation of AC3. **Decides:** engineering.

- **Outcome (2026-12-07).** **Engineering recommendation; Developer contract with the fleet owner.** The report asks for one shared `VehicleType` contract, no duplicated catalogue, no cycle. Recommendation changed from alternative 3 (parity test, a duplicate list) to moving the enum to `organization.api`: Table 4.4 lets fleet depend on organization, so no new dependency direction and no ArchUnit change. Fallback: a shared-kernel package. Values stay ELECTRIC_BIKE, CARGO_BIKE, still unconfirmed by the PO. Blocks AC3 implementation until the fleet owner agrees.

## RQ-14 — Source of the allocated-vehicle count (engineering)

- **Context.** BR2 (quota bound) and BR23 (hub sum) both need "vehicles allocated to the organization", today `vehicle.organization_id` in the fleet module (`V1__vehicle.sql`). Organization cannot depend on fleet (Table 4.4).
- **Alternatives.** 1. Use whatever WW-105 decides for BR23 (one source for both). 2. Organization reads a count published by fleet via a domain event. 3. A read-only SQL view owned by fleet and exposed through `fleet.api`.
- **Recommendation.** Alternative 1; WW-23 consumes it, per WW-105 plan.
- **Blocking:** blocks implementation of AC1 and AC4. **Decides:** engineering with WW-105.

- **Outcome (2026-12-07).** **Resolved by the register (XD-02).** One count, owned by fleet and exposed through WW-105's port in `organization.api`: every vehicle with `organization_id` = the organization, whatever its state or `active` flag (RETIRED included while still allocated; WW-91 retirement semantics in XD-12 pending PO). Shared by WW-13, WW-23 (quota bound) and WW-105 (BR23). Blocks AC1/AC4 implementation until WW-105 publishes the port.

## RQ-15 — Where the quota lives; RLS on `department` (engineering)

- **Context.** ADR 0003: "locks the department row". The `department` table (`V3__identity.sql:12-17`) belongs to WW-22's area and has **no** row-level security (V7 covers only `vehicle` and `vehicle_attribute`). `JdbcMembershipService` joins `department` during sign-in, possibly with no tenant scope, so enabling RLS there could break provisioning.
- **Alternatives.** 1. `quota` column on `department` (literal ADR 0003; lock = the department row). 2. A `department_quota` table 1:1 with its own RLS; lock that row.
- **Recommendation (proposed, pending review).** Alternative 1, with WW-22 deciding RLS on `department`; the published lock hides the choice, so it can change without touching WW-30.
- **Blocking:** blocks implementation of AC1. **Decides:** engineering with WW-22.

- **Outcome (2026-12-07).** **Engineering decision** (alternative 1: `quota` column on `department`) plus **Developer contract with WW-22** for RLS on `department` (XD-16, WW-22 coordinates RLS on organization, department, membership). Quota change locks organization `FOR SHARE` then department (XD-17). Until WW-22's RLS lands, explicit `organization_id` filters. Non-blocking for the design.

## RQ-16 — Size and split

- **Context.** Jira suggests 8 points, "if Planning Poker gives more than 8, split into (a) quotas and parameters and (b) type eligibility and hub rule capacity".
- **Recommendation.** Decide at Planning Poker; plan.md shows the split as an option. Part (a) is the one WW-30 needs first.
- **Blocking:** non-blocking. **Decides:** team.

- **Outcome (2026-12-07).** **Open, non-blocking.** Keep the suggested 8 until Planning Poker; split only if needed (part (a) first, because WW-30 needs it). Owner: team.

---

## Inconsistencies found (reported, not resolved)

| # | Between | Finding |
| --- | --- | --- |
| I-1 | Jira WW-23 ↔ Product Specification Appendix B | "Q10 optional eligibility semantics" cites an id that does not exist; Appendix B is an unnumbered list (also cited by WW-13). |
| I-2 | Jira WW-23 Sources ↔ Table 3.1 | Jira says Table 3.1 holds "all parameters and bounds"; it has no min/max columns, no quota row and no hub physical-capacity row. |
| I-3 | `doc/content/requirements/diagrams/domain-model.mmd` ↔ FR-C1, N9, Jira AC3 | The diagram puts `eligibleVehicleTypes` on the organization's `UseRules` (1 per organization); the requirements make eligibility per department. |
| I-4 | Xray WW-38 ↔ Jira WW-23 | Cases 3 (maximum duration at booking) and 4 (concurrent last quota slot) are WW-30 booking enforcement (WW-109, WW-112); case 5 is mixed. Title "… and concurrent booking" is stale. See traceability.md. |
| I-5 | `doc/content/requirements/user-stories/us03.md` ↔ Jira WW-23 | The repo page still lists booking-time ACs (duration refusal, concurrency, adjacent intervals) that Jira moved to WW-30. |
| I-6 | Product baseline BR23 ↔ ADR 0011 / PR #80 D-07 | BR23 text names only capacity changes; ADR 0011 also validates allocation and relocation (PR #80 lists this in its external-sync list, itself stale per the PR #80 review). |
| I-7 | Table 4.4 ↔ code | Organization may depend only on iam, but `organization/SyntheticDataLoader.java` imports `fleet.api`; BR2 and BR23 need a fleet-owned count (RQ-14). |
| I-8 | Jira links ↔ description | WW-23 depends on WW-22 (departments) and on vehicle allocation (WW-13 / fleet), but only WW-105 is linked as a blocker. |
| I-9 | ADR 0016 addendum ↔ schema | Future tenant-owned tables need RLS, but `organization` and `department` have none today; WW-23 adds data to `department` (RQ-15). |
| I-10 | Code ↔ AC3 | Vehicle types are "PROPOSED … the Product Owner has not confirmed them" (`VehicleType.java:3`), so the eligibility domain is not approved. |
| I-11 | WW-91 Jira ↔ WW-107 (brief) | WW-91 still lists D-12 and D-17 as open while WW-107 says they were answered (not a WW-23 issue; reported because WW-30, WW-23's consumer, relies on D-17). |

Outcome (2026-12-07) of the inconsistencies. None is fixed silently in an official document; each is a proposed correction.

- I-1: "Q10" removed from spec.md as an authority (RQ-08). Proposed Jira change for the PO: replace "Q10 optional eligibility semantics" in WW-23 (and the Appendix B citation in WW-13) with the decided per-department deny-list. Pending PO approval.
- I-2: confirmed; limits stay Pending PO approval (RQ-01..RQ-04). Proposed Jira wording fix: Table 3.1 holds defaults and enforcement boundaries, not configuration bounds.
- I-3: proposed fix to `domain-model.mmd` (eligibility on department, not on the organization's `UseRules`); not edited here.
- I-4: proposal to QA in traceability.md (reconcile WW-38 with WW-109, WW-110, WW-112, preserving history).
- I-5: proposed sync of `us03.md` with Jira; not edited here.
- I-6: BR23 also on allocation is D-07 external sync, already listed in PR #80 (XD-01). Relocation does not change F or C, so it checks only BR11 (XD-01).
- I-7: resolved by design: F comes through WW-105's port implemented by fleet (XD-02); `SyntheticDataLoader` moves to an application-level package in WW-105 (XD-16).
- I-8: proposed Jira links: WW-23 is blocked by WW-105 (capacity contract, count port) and depends on WW-22 (department creation, RLS) and WW-13 (allocation). Order per XD-20.
- I-9: RLS for `department` coordinated by WW-22 (XD-16); WW-23's new tables get RLS.
- I-10: still open; the catalogue moves unchanged (RQ-13) and stays marked unconfirmed.
- I-11: not a WW-23 issue; D-17 is used by WW-30/WW-91 reassignment (XD-11).

## Cross-story review (2026-12-07)

Recorded after all nine I4 specs were drafted. These are coherence notes. None is a decision; each needs review with the stories named.

- C1: **Count of allocated vehicles: one owner.** WW-105 declares `HubOccupancy.vehiclesAllocatedTo(organizationId)` in `organization.api` (implemented by fleet) for BR23. WW-13 proposes `fleet.api.countAllocated(orgId)` and WW-23 RQ-14 asks where the count comes from. Recommendation: WW-105's `HubOccupancy` is the single source. WW-13 drops `countAllocated`, and WW-23 (quota ≤ allocated, BR2) reads the same count. The "which vehicles count" question (WW-105 RQ-05, WW-13 RQ-3) is answered once.
- C3: **One global lock order.** WW-105 proposes organization → department → vehicles (id asc) → hubs (id asc). Rows from other stories must be placed in it before implementation:
  - the `account` row (WW-86, `FOR UPDATE` on deactivation, `FOR SHARE` in booking and trip start);
  - the `membership` rows (WW-22, `FOR SHARE` in booking, `FOR UPDATE` on placement);
  - the `vehicle_relocation` row (WW-33, before vehicle).
  Proposal: account/membership → organization → department → relocation → vehicles → hubs. WW-33's plan was corrected: a capacity change locks organization then hub, not the hub only.
- C4: **Margin warning code.** WW-23 used `HUB_MARGIN`; the code and shape are WW-105's `HUB_MARGIN_LOW` warning. WW-23's contract was aligned. WW-13 and WW-33 already cite "the WW-105 capacity code": for the blocking part it is `HUB_CAPACITY_BELOW_FLEET` (BR23) and for BR11 `HUB_FULL`.
- C6: **Row-level security for `organization`, `department` and `membership`.** WW-22 Q10, WW-23 RQ-15 and WW-24 I-5 each found that these tables have no RLS (V7 covers only vehicle tables). Recommendation: WW-22 owns it, together with the system-scope refactor of identity lookups (WW-22 research R6), so that WW-23 and WW-24 consume it and do not each add policies.
- C7: **Requests to the booking owner (WW-30/WW-31/WW-87, another developer), to agree as one package:**
  - `reassignFutureBookings(vehicleId, reason, requestedAt)` (WW-91 C4);
  - cancel a person's future bookings free of charge with quota released, plus a `FOR SHARE` on the account row in booking and trip start (WW-86);
  - simultaneous use per department with the same predicate as quota enforcement (WW-24 Q9);
  - booking stores `department_id` at acceptance and never changes it, and reads membership `FOR SHARE` (WW-22, BR19);
  - which rule values a booking snapshots and when (WW-23 RQ-10);
  - booking calls `UseRulesApi.lockQuota` (WW-23);
  - trip start calls `VehicleHubs.leaveHub` (WW-105, D-05).
- C12: **Margin A (0.75) has no configuring story.** WW-105 uses it as a constant from product-baseline, and WW-23 does not list it (WW-23 RQ-09, WW-105 RQ-07).

Outcome (2026-12-07) of the cross-story notes

- C1: superseded by XD-02. One count through WW-105's port; WW-23 reads it for the quota bound.
- C3: superseded by XD-17, which also places tickets, bookings and trips: `account → membership → organization → department → ticket → booking → trip → vehicle → hub`. The order proposed in C3 (and in the WW-23 review report, section 8, "account/membership → organization → department → relocation → vehicles → hubs") is replaced by XD-17. Quota change: organization (share) → department; rule capacity: organization → hub.
- C4: confirmed by XD-14: `HUB_MARGIN_LOW` warning, `HUB_CAPACITY_BELOW_FLEET`, `HUB_CAPACITY_BELOW_OCCUPANCY`, `HUB_FULL`, all 409 for refusals. The original WW-23 contract also had `QUOTA_ABOVE_ALLOCATION` as 422; it is now 409.
- C6: confirmed by XD-16 (WW-22 owns RLS on organization, department, membership).
- C7: the WW-23 items (snapshot, `lockQuota`) are now XD-09 and XD-17 developer contracts with the WW-30 owner.
- C12: RQ-09 outcome: margin A stays the official 0.75 default from `RuleDefaults`; no configuring story in I4.
  - Coordinator correction (2026-12-07): the value in use is WW-105's `organization.hub_margin` (per organization, default 0.75); `RuleDefaults` holds only the default. Still no configuring story in I4.

## Differences between the WW-23 review report and the register (2026-12-07)

The register wins for cross-cutting items; listed here so nothing is hidden.

| Topic | Report | Register / spec now |
| --- | --- | --- |
| Lock order | account/membership → organization → department → relocation → vehicles → hubs | XD-17 order (adds ticket, booking, trip; ticket replaces relocation) |
| HTTP code for capacity refusals | asks to reconcile 422 vs 409 | XD-14: all state-dependent refusals 409, including `QUOTA_ABOVE_ALLOCATION` and `RULE_CAPACITY_ABOVE_PHYSICAL` |
| Allocated count and retirement | "do not exclude inactive or maintenance; coordinate retirement with WW-91" | XD-02: every vehicle with `organization_id`, RETIRED included while still allocated; retirement deallocation is XD-12, Pending PO approval |
| Initial quota consequence | General at 0 stated as a fact | XD-07: shown to the PO with options (a)/(b), Pending PO approval |
| Eligibility preservation | "formalize as a BR4 clarification" | XD-09: Pending PO approval as a BR4 clarification |

