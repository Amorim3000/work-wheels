# I4 specification review: decisions for the Product Owner (WW-153)

> **Status: proposals, not requirements.** Nothing on this page changes the Product Specification, Jira or the ADRs. Items marked *Pending PO approval* become product rules only when the Product Owner accepts them; their owners then sync the Google Doc, Jira and ADRs. Until then the nine specs keep the official rule and describe the proposal next to it.

[Jira WW-153](https://work-wheels-tqs.atlassian.net/browse/WW-153) · complements [WW-107](https://work-wheels-tqs.atlassian.net/browse/WW-107) and PR [#80](https://github.com/Amorim3000/work-wheels/pull/80) (D-01 to D-17, P-1 to P-5), which are not changed here.

## Summary

The nine I4 specs owned by Francisco Correia (WW-105, WW-23, WW-22, WW-117, WW-86, WW-91, WW-24, WW-13, WW-33) were reviewed story by story. Reading them side by side showed rules that every story touches (hub capacity, quotas, `currentHub`, the booking snapshot, roles, lock order). Each of those now has one stable id, `XD-nn`, and the nine specs follow it.

**Update 2026-12-11:** the PO and the WW-116/34/35/26 developer answered several points in PRs #84, #104 to #108. XD-12 is now a PO decision; the rest of this register is unchanged unless [answers received](#answers-received-in-the-team-prs-2026-12-09-to-2026-12-10) says otherwise. A later answer replaces an earlier one (for example the near-deadline count, corrected by the PO on 2026-12-10).

What the PO is asked to do: answer **15 items** in [the PO table](#decisions-for-the-product-owner), plus the [story-level items](#story-level-items-for-the-po) with *Accept*, *Reject* or a comment. Most clarify an existing rule. Several would change an official text or acceptance criterion: XD-05 (ADR 0011), XD-06 (WW-13 AC1–AC3, AC6), XD-08 (Appendix B, WW-37), XD-11 (extends D-17), XD-12 (§3.3.1), XD-13 (WW-33 AC2/AC3), XD-15b (extends D-10), XD-18 (WW-117 AC5 and ADR 0008) and WW-23 RQ-08 (WW-23 AC3).

The rest is technical: conventions and contracts between developers, listed in [technical decisions](#technical-decisions-and-developer-contracts). The PO does not need to approve them. Developers of other stories do need to agree to them, Afonso Amorim as the WW-30 (Booking) developer in particular.

Provenance words used below: **Official** (Product Specification, accepted ADR, Jira AC), **PO decision** (WW-107/PR #80), **Reviewer decision** (taken by the story author during the review, not PO-approved), **Engineering** (technical choice), **Pending PO approval**, **Developer contract**.

## How to answer

In the PR review, write one line per item, for example `XD-07: Accept (a)` or `XD-05: Reject`. Items not answered stay pending, and the specs keep the official rule.

## Decisions for the Product Owner

| Id | Stories | Question in one line | Recommendation | Status |
|---|---|---|---|---|
| [XD-04](#xd-04-organizations-already-below-br23-when-hubs-are-introduced) | WW-105, WW-13 | May an organization that already has vehicles and no hubs register its hubs one by one while still below BR23? | Option B: no exception, register hubs together (or in the data migration) | Pending PO approval |
| [XD-05](#xd-05-exceptional-hub-capacity-for-returns) | WW-105, WW-88, WW-23 | Add an "exceptional" capacity tier that only returns may use? | Reject for I4, keep BR11 hard limit | Pending PO approval |
| [XD-06](#xd-06-organization-setup-in-separate-steps) | WW-13, WW-105 | Create organization, register hubs, allocate vehicles and place them as separate steps (rewording WW-13 AC1–AC3 and AC6)? | Accept | Pending PO approval |
| [XD-07](#xd-07-quota-ceiling-and-initial-quota) | WW-23, WW-13, WW-24 | Effective quota = min(configured, allocated vehicles); what is a new department's initial quota? | Accept, option (a) | Pending PO approval |
| [XD-08](#xd-08-br19-wording-quota-is-not-transferred) | WW-22, WW-24, WW-30 | Fix the "quota transfer on a department change" wording so it matches BR19? | Accept | Pending PO approval (wording only) |
| [XD-09](#xd-09-a-booking-keeps-the-conditions-accepted-with-it) | WW-23, WW-30, WW-87, WW-91 | A booking keeps the vehicle type and rule values accepted with it; start allowed until min(start + no-show, end)? | Accept | Pending PO approval (clarifies BR4, BR22) |
| [XD-11](#xd-11-reassigning-bookings-when-a-vehicle-is-withdrawn) | WW-91, WW-30, WW-28, WW-32 | When no equivalent vehicle exists, keep the booking with a warning and retry at the start? | Accept | Pending PO approval (extends D-17) |
| [XD-12](#xd-12-retirement-deallocates-the-vehicle) | WW-91, WW-105, WW-13, WW-23 | Does retiring a vehicle also deallocate it and remove it from its hub? | Accept, with physical-removal confirmation | **PO decision** 2026-12-09 ([#107](https://github.com/Amorim3000/work-wheels/pull/107#issuecomment-7556478492)) |
| [XD-13](#xd-13-currenthub-during-relocation) | WW-33, WW-105 | During a relocation in progress the vehicle has no current hub (D-05), so WW-33 AC2/AC3 change? | Accept | Pending PO approval (Jira AC) |
| [XD-15a](#xd-15a-an-organization-never-loses-its-last-client-manager) | WW-22, WW-86 | An organization can never lose its last active Client Manager? | Accept | Pending PO approval (new rule) |
| [XD-15b](#xd-15b-deactivation-also-cancels-bookings-whose-window-is-open) | WW-86, WW-31 | Deactivation also cancels bookings whose start window is open but have no trip? | Accept | Pending PO approval (extends D-10) |
| [XD-15c](#xd-15c-removing-a-role-that-a-booking-needs) | WW-86, WW-22 | Removing a role cancels future bookings that need it, and is refused during an active trip? | Accept | Pending PO approval |
| [XD-18](#xd-18-technical-metrics-per-organization) | WW-117, WW-86 | Technical metrics per organization (UC10, US21, N6), changing WW-117 AC5 and ADR 0008? | Accept with an opaque organization key, or reject and keep global metrics | Pending PO approval + ADR amendment |
| [XD-19](#xd-19-recovered-trips-in-department-usage) | WW-24 | Exclude Recovered trips from a department's historical usage? | Accept for now | Pending PO validation |
| [XD-22](#xd-22-quota-follows-the-actual-trip-not-the-plan-only-at-the-ends) | WW-24, WW-30 | Does an early return free quota at the actual end, and does a late or Overdue trip never extend the counted interval? | Accept | Pending PO approval |
| [XD-21](#xd-21-allowed-ranges-for-the-four-booking-rules) | WW-23 | Which values may a Client Manager set for maximum duration, minimum battery, turnaround and no-show? | PO to set the ranges | Open, PO input needed |

### Story-level items for the PO

Smaller choices that affect only one story. Some are reviewer decisions that need no PO approval to proceed, listed here so the PO can object (marked *for confirmation*); the others are genuinely pending. Details and examples are in each story's `review-questions.md`.

| Story | Item | Question | Recommendation |
|---|---|---|---|
| WW-23 | RQ-01..RQ-04 | Allowed ranges of the four booking rules (= XD-21) | Accept |
| WW-24 | PO-24-1 | Counting follows the actual trip at the ends (= XD-22) | Accept |
| WW-23 | RQ-08 | Per-department deny-list, every type allowed by default, unknown type refused; remove the "Q10" reference from Jira WW-23 AC3 (and WW-13) | Accept |
| WW-23 | RQ-05, RQ-09 (for confirmation) | Deposit and the other organization parameters keep their defaults and are not editable in I4 | Accept |
| WW-24 | PO-24-2 | Historical usage = vehicle-hours (actual times, clipped to the period) plus completed trips, each trip counted in the period of its actual end; no percentage | Accept |
| WW-24 | PO-24-3 | Europe/Lisbon calendar; presets Last 7 days, Last 30 days, This month, Last month (default), Custom; at most one year | Accept |
| WW-24 | PO-24-4 | States Below, Full, Over quota (shown above 100 %), No capacity, Unavailable; text and icon, not colour alone | Accept |
| WW-105 | AC4 | Report an unknown organization in hub registration as 404, like every other unknown id (XD-14), instead of a field error? | Accept |
| WW-33 | Q2, Q4, Q5 | Start refused while the vehicle has unfinished bookings; a refused completion leaves it at no hub until retried; only Available vehicles are relocatable (see XD-13) | Accept |
| WW-117 | FR-011 | May a Fleet Manager, and may ADMIN, select one organization's metrics? (see XD-18) | Fleet Manager yes, ADMIN no |
| WW-86 | AC4 (for confirmation) | "Every account operation" means the platform-admin operations only, not the Client Manager's employee management | Accept |
| WW-86 | AC6 | Confirm the platform-health page reuses the WW-117 panel | Accept |
| WW-13, WW-91 | FR-014 pool, Q16 (decision E5) | The PO's rule "no transfer between organizations with an unresolved ticket" (#84): does it also forbid allocating a pool vehicle with an unresolved ticket, and confirming the physical removal of a retired one? | Accept (both) |
| WW-91 | P1/B, P2/A (for confirmation) | A vehicle In use cannot be deactivated; a Reserved one can, and its booking is reassigned even if the window is open | Accept |

## Technical decisions and developer contracts

These need no PO approval. Items marked *Developer contract* need the named owner's agreement before the dependent story is implemented.

| Id | Topic | Provenance | Needs agreement from |
|---|---|---|---|
| [XD-01](#xd-01-br23-formula-and-where-it-is-checked) | BR23 formula and where it is checked | Official (BR23, ADR 0011); engineering for F12 | — |
| [XD-02](#xd-02-one-count-of-allocated-vehicles) | One count of allocated vehicles | Official BR23; engineering for the shared port | — |
| [XD-03](#xd-03-physical-and-effective-capacity) | Physical vs effective capacity | Official (§3.1, §3.2.4); reviewer decision for the default | — |
| [XD-10](#xd-10-two-kinds-of-eligibility) | Two meanings of "eligibility" | Engineering (terminology) | — |
| [XD-09](#xd-09-a-booking-keeps-the-conditions-accepted-with-it) | Snapshot fields on the booking | Developer contract | WW-30 developer (Afonso), WW-31, WW-87 |
| [XD-11](#xd-11-reassigning-bookings-when-a-vehicle-is-withdrawn) | One reassignment operation in `booking` | Developer contract | WW-30 developer (Afonso), WW-28, WW-32 |
| [XD-14](#xd-14-http-status-codes-and-warnings) | HTTP status codes and warnings | Official ADR 0016 + engineering | All story developers |
| [XD-15d](#xd-15d-business-roles-come-from-local-memberships) | Business roles come from local memberships on every request | Reviewer decision + engineering; ADR 0014/0018 amendment | Team; WW-85 developer |
| [XD-16](#xd-16-tenant-isolation-and-module-boundaries) | RLS, tenant context, module boundaries | Official BR17, ADR 0016 + engineering | All story developers |
| [XD-17](#xd-17-global-lock-order) | Global lock order including booking, trip and the maintenance advisory lock | Engineering | WW-30, WW-31, WW-87, WW-88 developers; WW-28/WW-35 developer (advisory lock agreed 2026-12-10) |
| [XD-20](#xd-20-migrations-and-integration-order) | Flyway numbering and integration order | Engineering | All story developers |
| WW-24 usage predicate | WW-24 reuses WW-30's quota-counting predicate through `booking.api` | Developer contract | WW-30 developer |
| WW-105 hub coordinates | Hubs carry latitude/longitude for BR24 "nearest hub" | Developer contract | WW-88 developer |
| WW-33 tickets | Relocation reuses WW-116 tickets and the WW-35 workflow | Developer contract | WW-116/WW-35 developers |
| WW-117 `platformHealth` | WW-117 adds `platformHealth` (`UP`/`DOWN`/`UNKNOWN`) to its metrics response for fleet manager and admin; WW-86's health page reads it (WW-117 FR-015, WW86-D06) | Developer contract (same author, recorded for traceability) | — |

## Contradictions found and how they are handled

| # | Contradiction | Handling |
|---|---|---|
| C-1 | WW-105 review: a relocating vehicle "stays at the origin until completion". WW-33 review and D-05: no current hub while in transit | D-05 and WW-33 own it; WW-105 spec aligned; WW-33 AC2/AC3 change is XD-13 |
| C-2 | WW-86 review lists "last Client Manager" as open; WW-22 review records it as decided by the story author | Decided by the author, not re-asked; formal approval is XD-15a |
| C-3 | WW-86 review lists the WW-117 integration as open; WW-117 RQ7/RQ10 answer it | Closed by WW-117; WW-86 reuses the panel |
| C-4 | WW-23 returns 422 for `QUOTA_ABOVE_ALLOCATION`, WW-105 409 for capacity refusals | 409 for state-dependent refusals, 422 only for `VALIDATION_FAILED` (XD-14), as in the existing code |
| C-5 | Product Specification Appendix B item 7 ("quota transfer on a department change") and old US02/WW-37 text vs BR19 ("transfers preserve the original department attribution") | BR19 catalogue prevails; wording fix is XD-08 |
| C-6 | Per-organization technical metrics (WW-117 RQ1) vs ADR 0008 "metrics carry no tenant data" and WW-117 AC5 | Not hidden; XD-18 needs the PO and an ADR amendment |
| C-7 | Exceptional capacity proposal vs BR11 hard limit and ADR 0011 (soft limit rejected) | XD-05, specs keep the official model |
| C-8 | First WW-105 review: count `RETIRED` vehicles out of BR23; BR23 counts every allocated vehicle | All allocated vehicles count (XD-02); deallocation on retirement is XD-12 |
| C-9 | WW-24: the first review counted Recovered trips, the later instruction excludes them | Recorded as a change, XD-19 |
| C-10 | BR23 text names only capacity changes; D-07 and ADR 0011 also check allocation and relocation | Already listed in PR #80 external sync; XD-01 follows ADR 0011 |
| C-11 | WW-13 AC1 (create an organization with vehicles in one step) vs the staged flow | XD-06 |
| C-12 | WW-33 Jira AC2/AC3 vs D-05 | XD-13 |
| C-13 | Specs referred to a "Q10" eligibility decision that does not exist (Appendix B item 10 is about faults) | Reference removed from WW-23 and WW-13 |
| C-14 | Two meanings of "eligibility" were mixed (vehicle type vs account/role) | XD-10 |

## Decision details

Each entry has the same fields: stories, question, current requirement and source, proposal, example, alternatives, rationale and consequences, recommendation, impact, approver, status.

### XD-01 BR23 formula and where it is checked

- **Stories:** WW-105 (owner), WW-13, WW-23, WW-33, WW-88.
- **Question:** where and when BR23 is enforced.
- **Current requirement:** BR23 and the 60/80/70/59 example (§3.2.4, Table 3.4); ADR 0011; D-07 (WW-107). F12 left the enforcing module to engineering.
- **Proposal:** `F` allocated vehicles, `C` sum of effective capacities, `A` margin 0.75. `C < F` refuse; `A × C < F ≤ C` accept with warning `HUB_MARGIN_LOW`; otherwise accept. Checked on allocation, capacity changes and hub registration. A relocation changes neither `F` nor `C`, so it only checks BR11 at the destination. Implemented once in `organization` (hubs and capacity), with counts from `fleet` through a port.
- **Example:** 60 vehicles: 80 places accept; 79, 70 and 60 accept with warning; 59 refuse.
- **Alternatives:** enforce in `fleet`; stored counters with a database check (both rejected in WW-105 research).
- **Rationale and consequences:** one rule, one place; WW-13 and WW-23 call it instead of copying it.
- **Recommendation:** as proposed.
- **Impact:** Product Specification: BR23 wording on allocation and relocation (already in PR #80 sync). Tests: boundary unit tests and concurrency integration tests in WW-105.
- **Approver:** none (official rule + engineering). **Status:** Engineering decision.

### XD-02 One count of allocated vehicles

- **Stories:** WW-105, WW-13, WW-23, WW-91.
- **Question:** which vehicles count as "allocated" for BR23 and for the BR2 quota ceiling.
- **Current requirement:** BR23 ("all vehicles allocated to it"), BR2 ("quota at most the organization's allocated vehicles").
- **Proposal:** every vehicle whose organization is the client counts, whatever its state or active flag, including `RETIRED` while it is still allocated. One count, owned by Fleet, used by WW-13, WW-23 and WW-105.
- **Example:** 48 vehicles allocated, 3 in maintenance, 2 inactive, 1 retired: `F = 48`.
- **Alternatives:** exclude `RETIRED` (first WW-105 draft): no support in BR23.
- **Rationale and consequences:** follows the text; a retired vehicle keeps using capacity until XD-12 is decided.
- **Recommendation:** as proposed. **Impact:** none outside the specs.
- **Approver:** none. **Status:** Engineering decision (follows the official text).

### XD-03 Physical and effective capacity

- **Stories:** WW-105, WW-23, WW-88.
- **Question:** how the operator's physical capacity and the client's rule capacity combine.
- **Current requirement:** §3.1 ("operator-set physical capacity and client-set rule capacity"), BR11, BR23, ADR 0011, WW-23 AC4.
- **Proposal:** effective = rule capacity when set, otherwise physical; effective ≤ physical. Raising physical never changes an explicit rule; lowering physical below the rule, or any capacity below current occupancy, is refused. Effective 0 only for an empty hub with BR23 still met. BR11/BR23 always use current capacity, never a value stored in a booking.
- **Example:** hub with physical 20, rule 12, 10 vehicles parked. Lowering physical to 11 is refused (below rule 12); lowering the rule to 9 is refused (below occupancy 10).
- **Alternatives:** lowering physical silently lowers the rule (rejected: changes a client decision without the client).
- **Recommendation:** as proposed. **Approver:** none. **Status:** Official + reviewer decision for the default (effective = physical when no rule).

### XD-04 Organizations already below BR23 when hubs are introduced

- **Stories:** WW-105, WW-13.
- **Question:** an organization that already has vehicles allocated but no hubs cannot register its first hub under a literal BR23 (any partial capacity is below `F`). Should an exception exist?
- **Current requirement:** BR23 refuses any capacity change that leaves `C < F` (§3.2.4); D-07 relies on BR23 holding to guarantee a free place for every return.
- **Proposal (two options):**
  - **A, the story author's preference:** progressive preparation. While `C < F`, only hub registrations and capacity increases are allowed, never a decrease. New allocations are refused. The PO also decides whether new trip starts are allowed in that state, because the D-07 return guarantee does not hold below BR23.
  - **B, engineering alternative:** no exception. Several hubs can be registered in one atomic request, and existing data gets its hubs in the same migration or seed step. BR23 is then checked once, on the final state.
- **Example:** 48 vehicles, no hubs. Under A: register a 30-place hub (allowed, still below), then another 30-place hub (60 ≥ 48, warning because 0.75 × 60 = 45 < 48). Under B: register both in one request, same final state, never below BR23.
- **Who is affected (checked in the code):** with the staged flow (XD-06), a new organization can never be below BR23. Migrations V1–V8 allocate no vehicle and no endpoint allocates one yet. Only databases loaded with the opt-in seed profile `synthetic-inventory-100` (`WW_SYNTHETIC_DATA_ENABLED`, default false) have organizations with vehicles and no hubs: Hospital da Ria (48) and Universidade de Aveiro (29). The new WW-105 seed creates hubs first, so reloading that data removes the case.
- **Rationale and consequences:** A keeps the hubs "grow as needed" idea but adds a below-BR23 state that the rest of the product must handle. B keeps the official rule; with today's data it only means reloading the demo seed (hubs first).
- **Recommendation:** B. Since only demo data is affected, this can be handled as engineering (reload the seed) unless the PO wants option A for future organizations. **Impact:** with A, BR23 gains an exception in the Product Specification and WW-105 AC3 changes; with B, nothing changes.
- **Approver:** PO. **Status:** Pending PO approval.

### XD-05 Exceptional hub capacity for returns

- **Stories:** WW-105, WW-88, WW-23.
- **Question:** add a third capacity level that only returns may use, so a user is not sent to another hub while physical space exists?
- **Current requirement:** BR11 (hard limit), BR24 (full hub: 15 extra minutes and the nearest hub with space), ADR 0011 (a "soft limit" alternative was rejected).
- **Proposal (story author):** normal 12, exceptional 17, physical 20; places 13 to 17 only for returns.
- **Example:** hub at 12/12 normal. A user returns: accepted into the exceptional range (13/17) instead of BR24 redirection.
- **Open points if accepted:** who configures the exceptional level; which operations may use it; whether it counts for BR23 (recommended: no, plan with the normal level); how occupancy above normal is shown; when BR24 applies (at the exceptional limit); what happens if capacity is reduced while exceptional places are in use.
- **Alternatives:** keep the official model (BR24 handles full hubs).
- **Rationale and consequences:** reverses an accepted ADR and touches BR11, BR23, BR24 and three stories.
- **Recommendation:** reject for I4; revisit after the MVP if returns to full hubs turn out frequent.
- **Impact:** if accepted: Product Specification BR11/BR23/BR24, ADR superseding part of ADR 0011, WW-105/WW-88/WW-23 AC and tests.
- **Approver:** PO (+ team for the ADR). **Status:** Pending PO approval.

### XD-06 Organization setup in separate steps

- **Stories:** WW-13, WW-105, WW-91.
- **Question:** WW-13 AC1 creates an organization with its initial vehicles at once. With hubs and BR23, that only works if hubs exist first.
- **Current requirement:** WW-13 AC1 and AC6 (Jira); BR23.
- **Proposal:** five independent operations: create the organization (General department created automatically, migration V8 on `main`); register hubs (WW-105); allocate N vehicles, all or nothing, BR23 checked (WW-13); place vehicles at hubs (WW-105); activate (WW-91). Organizations with no hubs and no vehicles are valid.
- **Example:** create "Hospital da Ria" → two hubs of 40 and 30 → allocate 48 (70 ≥ 48, 0.75 × 70 = 52.5 ≥ 48, no warning) → place → activate.
- **Alternatives:** a one-step wizard in one transaction (rejected: mixes four stories and Authentik/SMTP invitations in one transaction).
- **Recommendation:** accept; reword WW-13 AC1/AC6 accordingly (proposed wording in the WW-13 spec).
- **Impact:** Jira WW-13 AC1/AC6; Xray WW-15/WW-36 (proposed correction in the spec).
- **Approver:** PO. **Status:** Pending PO approval.

### XD-07 Quota ceiling and initial quota

- **Stories:** WW-23 (owner), WW-13, WW-24, WW-30.
- **Question 1:** BR2 says "quota at most the organization's allocated vehicles". What happens to a configured quota when the fleet shrinks?
- **Question 2:** what is a new department's quota?
- **Current requirement:** BR2 (Table 3.3); UC9; WW-23 AC1/AC5.
- **Proposal:** the Client Manager's configured quota is kept; the quota applied is **effective = min(configured, allocated vehicles)** and recovers by itself when vehicles come back. Setting a configured quota above the current fleet is refused (`409 QUOTA_ABOVE_ALLOCATION`). Quota 0 is valid. The sum over departments may exceed the fleet. Lowering a quota never touches accepted bookings. A new department starts with quota = allocated vehicles at its creation, and it does not rise by itself later.
- **Consequence to decide:** with XD-06, a new organization's General department is created when it has 0 vehicles, so its quota is 0. After vehicles are allocated, nobody can book until the Client Manager raises the quota.
  - **(a)** keep this: an explicit configuration step (simple and predictable).
  - **(b)** an allocation also raises General's quota to the new fleet size, but only while the configured value still equals the old fleet size (never overwrites a deliberate value).
- **Example:** fleet 10, Cardiology configured 8. If XD-12 is accepted, two vehicles are retired and deallocated (fleet 8): effective 8. Fleet drops to 6: effective 6, configured still 8. Fleet back to 9: effective 8.
- **Recommendation:** accept, with (a). Option (b) would also make the allocation lock the department (XD-17).
- **Impact:** Product Specification BR2 clarification; WW-23 AC1/AC5 tests; WW-24 shows effective quota and configured when they differ.
- **Approver:** PO. **Status:** Pending PO approval.

### XD-08 BR19 wording: quota is not transferred

- **Stories:** WW-22, WW-24, WW-30, billing.
- **Question:** Appendix B historical item 7 says "Quota transfer on a department change per BR19". The old US02 and WW-37 texts speak of recalculating quota after a transfer. BR19 and §3.1 say the booking keeps its original department for quota and charges.
- **Current requirement:** BR19, §3.1 ("The booking retains the original department for quota and charge attribution").
- **Proposal:** keep BR19 as written. Each booking stores its department at acceptance. A transfer changes no existing booking, quota usage or charge, and new bookings use the new department. Reword Appendix B item 7 and WW-37 to say so.
- **Example:** João (Cardiology) has a booking 10:00–11:00 and is moved to Radiology. That booking still uses Cardiology quota and any overtime is billed to Cardiology; his next booking counts for Radiology.
- **Recommendation:** accept (wording only). **Impact:** Google Doc Appendix B item 7; Jira WW-37.
- **Approver:** PO. **Status:** Pending PO approval (wording).

### XD-09 A booking keeps the conditions accepted with it

- **Stories:** WW-23, WW-30 (owner of the data), WW-31, WW-87, WW-91.
- **Question:** WW-23 AC2 says rule changes apply to new bookings. Which values must a booking keep so that its accepted conditions survive later changes?
- **Current requirement:** WW-23 AC2; BR2, BR4, BR19, BR22; D-09 (changes are atomic).
- **Proposal:** at acceptance the booking stores its department, vehicle type, maximum duration, minimum battery, turnaround buffer, no-show timeout and deposit amount.
  - **What later changes don't touch:** the vehicle type stays eligible for that booking, even if the department's rules or the employee's department change later.
  - **What is always checked live:** vehicle state, blocking faults, current telemetry (D-02), account status, allocation and current hub capacity.
  - **Changing a booking (D-09):** the change is checked against current rules, all or nothing.
  - **No-show deadline:** the trip can start until min(start + no-show, booking end).
- **Example:**
  - Buffer: a booking ends at 10:00 with a 10-minute buffer. The rule then changes to 20 minutes. That booking still blocks the vehicle only until 10:10.
  - Short booking: a booking from 09:00 to 09:10 with a 15-minute no-show can start until 09:10, not 09:15.
- **Alternatives:** full version history of the rules (rejected: more than needed).
- **Recommendation:** accept. The snapshot fields themselves are a developer contract with the WW-30 developer.
- **Impact:** Product Specification BR4 and BR22 clarifications; WW-30, WW-31 and WW-87 tests.
- **Approver:** PO for the BR4/BR22 clarification; WW-30 developer for the fields. **Status:** Pending PO approval.

### XD-10 Two kinds of eligibility

- **Vehicle-type eligibility**: a department's deny-list of vehicle types (WW-23). An empty list allows every type, and new types are allowed by default. It is kept on the booking (XD-09).
- **Account/role eligibility**: whether the account is active and has a role that allows booking or using the vehicle (WW-86, WW-22; XD-15b, XD-15c).
- The specs now name which one they mean. **Status:** Engineering (terminology).

### XD-11 Reassigning bookings when a vehicle is withdrawn

- **Stories:** WW-91 (functional owner), WW-30 (code owner), WW-28, WW-32.
- **Question:** when a vehicle is deactivated or withdrawn, what happens to its bookings?
- **Current requirement:** D-17 (WW-107): "same organization, hub and type, allowed for the department, active and not in maintenance; ranked as in BR20"; BR20; Table 4.4 (Fleet must not import Booking).
- **Proposal:**
  - **Matching:** one reassignment operation in `booking`. It uses the booking's stored type eligibility (XD-09) and only vehicles currently at the hub. It keeps the booking id, user, department, interval and quota usage.
  - **No equivalent vehicle:** the booking stays confirmed, a persistent warning appears in My Bookings, and the system tries again at trip start.
  - **Vehicle in use:** a vehicle that is In use cannot be deactivated.
  - **Open window:** a Reserved vehicle can be deactivated even while its booking's window is open, as long as the trip has not started.
- **Example:** e-bike #12 is deactivated at 13:50 for a 14:00 booking. #15 (same hub and type, active) takes it over. If no such bike exists, the booking stays and shows a persistent warning in My Bookings.
- **Alternatives:** cancel the booking (loses a valid booking); cancel and recreate it (changes the id and the quota timing).
- **When the window opens on a withdrawn vehicle:** the swap is tried first. Otherwise a deactivated vehicle may become Reserved while inactive, the trip never starts on it, and the booking is released at no-show without a fee. A Retired vehicle never changes state. The Reserved/Available moves of an open-window swap are WW-87 transitions (developer contract).
- **Recommendation:** accept.
- **Impact:** D-17 extension in the Product Specification; WW-30 contract; WW-91 AC3 is not accepted until it is tested against the real booking code.
- **Approver:** PO (no-candidate behaviour), WW-30 developer (operation). **Status:** Pending PO approval.

### XD-12 Retirement deallocates the vehicle

- **Stories:** WW-91, WW-105, WW-13, WW-23, WW-90.
- **Question:** does retiring a vehicle for good also deallocate it from the organization and remove it from its hub?
- **Current requirement:** §3.3.1 (lifecycle), ADR 0013. Nothing says what happens to allocation and hub occupancy.
- **Proposal:** retirement sets `RETIRED` and inactive. The operator must first confirm that the vehicle has physically left the hub. Then, in the same transaction, the vehicle is deallocated and its current hub cleared. Trips, bookings, tickets and KPI history stay.
- **Until the PO decides:** a retired vehicle stays allocated, counts in BR23 and keeps its place.
- **PO decision (2026-12-09, [PR #107](https://github.com/Amorim3000/work-wheels/pull/107#issuecomment-7556478492)):** approved. A retired vehicle still counts in the global retired total. It is deallocated from its organization only after its physical removal is confirmed; until then it still counts as allocated to that organization. Reading for the specs: retirement and the removal confirmation may be separate steps; deallocation and clearing `currentHub` happen together, in the confirmation's transaction.
- **Example:** an organization with 48 vehicles retires one. Under the proposal F = 47 and its hub frees a place. Under the current rule F stays 48 and the place stays taken.
- **Rationale:** the change can only lower F and occupancy, so it can never break BR11 or BR23. The confirmation step avoids freeing a place that is still physically occupied.
- **Recommendation:** accept.
- **Impact:** Product Specification §3.3.1; WW-91 acceptance criteria and tests; WW-90 KPIs keep historical periods.
- **Approver:** PO. **Status:** PO decision (2026-12-09). Sync: Product Specification §3.3.1 (PO), WW-91 spec and tests (Francisco).

### XD-13 `currentHub` during relocation

- **Stories:** WW-33 (owner), WW-105, WW-87, WW-88.
- **Question:** D-05 says that a vehicle in transit has no current hub. WW-33 AC2/AC3 say that the vehicle stays at its origin hub until the relocation completes.
- **Current requirement:** D-05 (WW-107); WW-33 AC2/AC3 (Jira).
- **Proposal:**
  - **Before the move:** while the ticket is Open or Assigned, the vehicle stays at the origin hub.
  - **When the technician starts the move:** current hub = none.
  - **On completion:** current hub = destination, after the capacity check.
  - **Full destination:** completion is refused with `HUB_FULL`. The ticket stays In progress and the vehicle has no hub until a retry succeeds.
  - **What is blocked:** a relocation cannot start while incompatible bookings exist, and only Available vehicles can be relocated.
- **Example:** relocation from North to South is accepted at 09:00 and started at 09:30, so North frees its place at 09:30. South is full at 09:50, so completion is refused. A place frees up at 10:05 and the retry succeeds.
- **Alternatives:** keep the vehicle at the origin until completion. This contradicts D-05 and over-counts the origin.
- **Proposed wording:** AC2 "The vehicle stays at its origin hub until the assigned technician starts the relocation. From the start until completion it is in transit and at no hub, so it can't be booked or start a trip." AC3 "Completing it places the vehicle at the destination atomically, respecting the destination's capacity. If the destination is full, completion is refused, the relocation stays in progress and can be completed later."
- **Related WW-33 choices for the PO (reviewer decisions):** Q2, block the start while the vehicle has unfinished bookings (never move them); Q4, a refused completion leaves the vehicle at no hub until retried; Q5, only Available vehicles are relocatable, so a faulty vehicle cannot be moved to a repair point with a relocation ticket.
- **Recommendation:** accept all four.
- **Impact:** Jira WW-33 AC2/AC3; Xray WW-48 refinement; Xray WW-119 scenario 8 ("relocation moves atomically") needs the same rewording.
- **Approver:** PO. **Status:** Pending PO approval.

### XD-14 HTTP status codes and warnings

- Problem Details with `code` (ADR 0016).
- **Status codes:** 401 unauthenticated; 403 role not allowed; 404 unknown or outside the caller's organization; 409 refusals that depend on current state (`HUB_FULL`, `HUB_CAPACITY_BELOW_FLEET`, `HUB_CAPACITY_BELOW_OCCUPANCY`, `QUOTA_ABOVE_ALLOCATION`, `QUOTA_EXCEEDED`, `LAST_CLIENT_MANAGER`, `ACTIVE_TRIP`, version conflicts); 422 only `VALIDATION_FAILED`.
- **Success with warnings:** `"warnings": [{"code": "HUB_MARGIN_LOW", "detail": "…"}]`.
- An id that is unknown or belongs to another organization is **404**, whether it is in the path or in the body (one rule; it never reveals that the resource exists). One exception follows an official text: WW-105 AC4 reports an unknown organization in hub registration as a field error (422) until the PO aligns it. Codes name the resource: `HUB_NOT_FOUND`, `VEHICLE_NOT_FOUND`, `DEPARTMENT_NOT_FOUND`, `ORGANIZATION_NOT_FOUND`, `MEMBER_NOT_FOUND`.
- 403 codes: `ACCESS_DENIED` (role not allowed on the route), `TARGET_NOT_ALLOWED` (the membership policy refuses that role change, including on oneself). Duplicates of existing data are 409 (`HUB_NAME_TAKEN`, like `VEHICLE_IDENTIFIER_TAKEN`). Other 409 codes: `HUB_CAPACITY_BELOW_RULE`, `RULE_CAPACITY_ABOVE_PHYSICAL`, `LAST_ROLE`, `ACCOUNT_DEACTIVATED`, `VEHICLE_HAS_BOOKINGS`, `RELOCATION_ALREADY_OPEN`, `INSUFFICIENT_VEHICLES`, `ALLOCATION_CHANGED`, `DEPARTMENT_EXISTS`, `VEHICLE_NOT_PLACEABLE`, `ORIGIN_MISMATCH`, `HUB_NOT_IN_VEHICLE_ORGANIZATION`, `VEHICLE_NOT_RELOCATABLE`, `VEHICLE_IN_TRIP`, `VEHICLE_LIFECYCLE_CONFLICT`, `VEHICLE_HAS_UNRESOLVED_TICKETS` (WW-91 removal confirmation). Version conflicts name the resource, like the existing `VEHICLE_VERSION_CONFLICT` and `TICKET_VERSION_CONFLICT`: `HUB_VERSION_CONFLICT`, `USE_RULES_VERSION_CONFLICT`. A missing person target is `MEMBER_NOT_FOUND` in every account and role operation (added 2026-12-11 after the independent architecture review). A vehicle in a trip gets a code per operation (`VEHICLE_IN_TRIP` in relocation, `VEHICLE_LIFECYCLE_CONFLICT` with `currentState` in activation, `VEHICLE_NOT_PLACEABLE` in placement); this is accepted.
- Allocation adds vehicles, so repeating it is not idempotent: WW-13 proposes an optional `expectedAllocatedCount` guard (409 `ALLOCATION_CHANGED`).
- Known gap: the existing `POST /api/v1/organizations` answers 400 `INVALID_REQUEST`, not 422. These specs do not migrate existing endpoints; the team decides whether to.
- The 401/403/404/409/422 split matches `VehicleExceptionHandler`, which also has codes outside this list (400 `MALFORMED_REQUEST` for an unreadable body, 409 `VEHICLE_NOT_EDITABLE`, 409 `VEHICLE_TYPE_LOCKED`); the list covers only the codes these nine specs add. **Status:** Engineering; all developers.

### XD-15a An organization never loses its last Client Manager

- **Stories:** WW-22, WW-86.
- **Question:** may a role change or an account deactivation remove an organization's last active Client Manager?
- **Current requirement:** none (FR-C3, FR-M2, UC11 are silent).
- **Proposal:** refuse with `409 LAST_CLIENT_MANAGER`, with no partial effect, and serialize concurrent attempts. Someone authorized must appoint another Client Manager first.
- **Example:** Rui is the only Client Manager of Hospital da Ria. An administrator tries to deactivate Rui and is refused until a second Client Manager exists.
- **Alternatives:** allow it and leave the organization unmanaged until the operator appoints someone.
- **Reading to confirm:** an "operational" organization is one that currently has at least one active Client Manager, so a new organization with none is still valid (XD-06).
- **Recommendation:** accept. **Approver:** PO. **Status:** decided by the story author (WW-22 review), pending formal PO approval as a new rule.

### XD-15b Deactivation also cancels bookings whose window is open

- **Stories:** WW-86, WW-31, WW-24.
- **Question:** D-10 cancels future bookings. What about a booking whose start window is already open but whose trip has not started?
- **Current requirement:** D-10 (WW-107).
- **Proposal:** cancel it at once, free of charge, and release its quota. Deactivation is still refused while an active trip exists (`409 ACTIVE_TRIP`).
- **Example:** a booking at 14:00 with no-show at 14:15. Deactivation at 14:07 with no trip started: the booking is cancelled at 14:07 rather than at 14:15.
- **Recommendation:** accept. **Approver:** PO. **Status:** Pending PO approval (extends D-10).

### XD-15c Removing a role that a booking needs

- **Stories:** WW-86, WW-22.
- **Proposal:**
  - **Active trip:** if a role change removes what is needed to finish an active trip, the change is refused until the trip ends.
  - **Future bookings:** if it removes the right to use existing bookings not yet started (future ones and those whose window is open, as in XD-15b), they are cancelled free of charge and their quota released, in the same transaction. Only WW-22 can remove `EMPLOYEE`, so only WW-22 builds this.
  - **Otherwise:** a change that doesn't affect that right leaves the bookings alone.
- **Example:** Ana loses `EMPLOYEE` but keeps `CLIENT_MANAGER`. Her two future bookings are cancelled, because only employees book.
- **Related question (WW-22 Q14):** may a Client Manager remove an employee's only role, which removes the person from the organization? Recommendation: refuse it; leaving the organization goes through account deactivation (WW-86). Applies to WW-22 and WW-86, since they share the role service.
- **Recommendation:** accept both (the role change and the related question, code `409 LAST_ROLE`). **Approver:** PO. **Status:** Pending PO approval.

### XD-15d Business roles come from local memberships

- **Proposal:** local memberships decide business roles on every request, both for browser sessions and bearer tokens, so a change applies on the next request. Authentik keeps identity, credentials and tokens. ADMIN keeps its separate assignment, and nobody can obtain it through the product. A deactivated account cannot get roles back through automatic provisioning.
- **Assignment matrix** (WW-22 and WW-86, shared):
  - ADMIN assigns Fleet Manager and Client Manager.
  - A Fleet Manager assigns Client Manager and Technician.
  - A Client Manager assigns Employee, in their own organization only.
  - No self-assignment.
- **Why:** today `ProvisionedJwtConverter` intersects token claims with local memberships, so adding a role locally does not take effect until the next login.
- **Security finding (WW-86 review of the code):** `ProvisionedJwtConverter.java:59-65` re-creates a deleted ADMIN membership on every request whose token still claims the admin group, and a browser session keeps its sign-in ID token, so revoking ADMIN does not end it on an open session. Proposal: auto-provision ADMIN only on the account's first provisioning.
- **Impact:** amendment to ADR 0014/0018 (team); WW-85 coordination. **Status:** Reviewer decision + engineering; team approval of the ADR amendment.

### XD-16 Tenant isolation and module boundaries

- Every tenant table uses three layers: a role check, an explicit organization filter, and PostgreSQL RLS (ENABLE + FORCE, as in V7). WW-22 extends RLS to `organization`, `department`, `membership` and `invitation`.
- The tenant context is set before the transaction starts. `TenantContext.system(...)` is never a substitute for authorization.
- Tests run against real PostgreSQL with a user that does not have BYPASSRLS.
- Module dependencies follow Table 4.4, checked by ArchUnit. The synthetic data loader moves to an application-level package.
- **Status:** Official + engineering.

### XD-17 Global lock order

Locks are always taken in this order (rows of one type by ascending id; maintenance advisory locks of several vehicles by ascending lock key, each key once), and an operation takes only the locks it needs:

`account → membership → organization → department → maintenance advisory lock (per vehicle) → ticket → booking → trip → vehicle → hub`

The maintenance advisory lock (`pg_advisory_xact_lock`, one key per vehicle, W35-D8) was added on 2026-12-10 after the WW-35 review ([PR #106](https://github.com/Amorim3000/work-wheels/pull/106#discussion_r4874720605)): every ticket write of a vehicle and the release decision take it before the ticket row, then the vehicle row, then the hub. Checked in the WW-35 code (`PostgresTicketRepository.withVehicleLock`, `TicketWorkService`): no maintenance operation takes an organization, department or booking lock, and none takes the vehicle row before the advisory lock.

| Operation | Locks |
|---|---|
| Register hub, change physical or rule capacity (WW-105, WW-23) | organization → hub |
| Allocate vehicles (WW-13) | organization → vehicles |
| Initial placement (WW-105) | vehicle → hub |
| Change quota (WW-23) | organization (shared) → department |
| Transfer employee, change roles (WW-22, WW-86) | account → memberships |
| Last Client Manager check | account → organization |
| Deactivate account (WW-86) | account → organization (last Client Manager check) → bookings |
| Create booking (WW-30) | account (shared) → department → vehicle |
| Modify booking (WW-31) | account (shared) → department → booking → vehicle |
| Start trip (WW-87) | account (shared) → booking → trip → vehicle |
| End trip (WW-88) | trip → vehicle → hub |
| Ticket open, start work, resolve and release (WW-116, WW-35) | maintenance advisory lock → ticket → vehicle |
| Relocation start / completion (WW-33) | maintenance advisory lock → ticket → vehicle (→ hub) |
| Allocate vehicles with the no-unresolved-ticket check (WW-13) | organization → maintenance advisory lock of each vehicle (ascending key, through `fleet.api.VehicleTicketGuard`) → vehicles |
| Confirm physical removal (WW-91) | maintenance advisory lock (through `VehicleTicketGuard`) → vehicle → hub |
| Telemetry blocking fault (WW-28, proposal below) | telemetry: vehicle (state only, no ticket); after commit, maintenance in its own transaction: advisory lock → ticket → vehicle |
| Deactivate vehicle (WW-91) | vehicle only; reassignment runs afterwards in its own transaction: booking → vehicles |

- **Rule that follows:** an operation that already holds a booking, trip, vehicle or hub lock must not then take the maintenance advisory lock.
- **Advisory locks of several vehicles:** the key is `UUID.hashCode()`, so two vehicles can share a key. Locking in vehicle id order can then take two keys in opposite orders in two transactions; lock the distinct keys in ascending key order instead.
- **WW-28 telemetry (proposal for Nuno Costa, 2026-12-11):** the WW-35 review agreed that telemetry ingestion takes the vehicle row lock before applying a blocking fault ([PR #106](https://github.com/Amorim3000/work-wheels/pull/106#discussion_r4874720232)). That is safe only while that transaction writes no ticket. If it opens or escalates one, it waits on the advisory lock or on the BR6 unique index while holding the vehicle row, against WW-35 resolution, which holds both and waits for the vehicle row: a real deadlock, reproduced below. Proposal: telemetry keeps its vehicle-row transaction for the vehicle's state and opens no ticket there; it publishes an after-commit event (or calls maintenance after its commit, with no transaction open), and maintenance opens or escalates the ticket in its own transaction, advisory lock first. This also removes the `telemetry → maintenance` dependency, which Table 4.4 does not allow. A failure between telemetry's commit and the ticket must be recovered: telemetry records the owed ticket in its own transaction (outbox) and retries until maintenance confirms; ticket opening is idempotent (decision E2).
- **Evidence (throwaway prototype, branch [`proto/fleet-maintenance-locks`](https://github.com/Amorim3000/work-wheels/tree/proto/fleet-maintenance-locks)):** `LockOrderPrototypeIT` replays each lock sequence statement by statement on the real V1–V9 schema (WW-35 branch), forcing the interleaving by waiting until PostgreSQL reports the blocked backend. 18 of 18 runs passed on 2026-12-11 (each case 3 times):
  - telemetry as planned (vehicle → ticket insert) against resolution: deadlock (`40P01`) every time; when PostgreSQL picks the resolution as victim, the telemetry insert then also fails on BR6;
  - telemetry with the advisory lock first: both commit, one `OPEN` and one `RESOLVED` ticket;
  - allocation checking tickets after locking the vehicle rows: deadlock; through the port, advisory locks first: both commit;
  - two allocations locking colliding keys in id order: deadlock; in key order: both commit.
- **Status:** this is a proposal; deadlock freedom is shown by concurrency tests per operation, not by this table. It is an engineering decision and a developer contract with the WW-30, WW-31, WW-87 and WW-88 developers.

### XD-18 Technical metrics per organization

- **Stories:** WW-117 (owner), WW-86.
- **Question:** UC10, US21 and N6 ask a Client Manager to see technical indicators for their service. ADR 0008 says "metrics carry no tenant or personal data", and WW-117 AC5 repeats it.
- **Proposal:** label technical metrics with a stable, opaque organization key, so per-organization latency, error rate and telemetry lag can be computed. A Client Manager only sees their own organization, and the backend derives that organization from the login, never from a request parameter. Fleet Managers and ADMIN see the platform view. Employees and Technicians have no access. Cardinality, retention and privacy analysis are in the WW-117 spec.
- **Example:** Hospital da Ria's Client Manager sees p95 latency 220 ms, errors 0.1 %, telemetry lag 1.8 s for the last hour, computed only from their organization's requests.
- **Alternatives:** keep metrics global (respects ADR 0008, but the Client Manager then sees platform numbers, not their own).
- **Recommendation:** accept with the opaque key, amending ADR 0008; otherwise keep WW-117 global.
- **Where the current rule is written:** ADR 0008, WW-117 AC5, the Product Specification data section, QA Manual §4.3 (security), the comment in `prometheus.yml` and Xray WW-121 scenario 4. Proposed texts are in WW-117 `research.md` (R14).
- **Questions that come with it:** may a Fleet Manager select one organization's figures, and may ADMIN? (ADMIN has no business permissions, XD-15; in the code ADMIN has no tenant scope while Fleet Managers have all.) Do an organization's figures cover only requests by its own users (operator actions on its data count as "none")? Is it acceptable that the 7-day period often shows "insufficient coverage" (Prometheus keeps 7 days or 1 GB)?
- **Size:** about 150 extra series with the seed data, about 3,840 at 100 organizations (estimates, to be measured). Re-estimate proposed: 8 points, or 5 if rejected (Jira says 3, not agreed).
- **Impact:** Jira WW-117 AC5 (and a new AC6); ADR 0008 amendment (team); Product Specification and QA Manual wording; WW-117 re-estimate.
- **Approver:** PO (AC5) and team (ADR). **Status:** Pending PO approval; the WW-117 spec is not approvable until this is settled.

### XD-19 Recovered trips in department usage

- **Story:** WW-24.
- **Question:** should a trip that ends with the operator recovering the vehicle (Recovered) count in a department's historical vehicle-hours and completed trips?
- **Current requirement:** none for WW-24. The Product Specification only says a trip is "recovered when the operator closes it after recovery". ADR 0012 captures the deposit on that closure.
- **What changed during the review:** the first WW-24 review **included** Recovered trips after the operator's closure. The later instruction **excludes** them, because no approved definition says how long such a trip was actually used. The closure instant is when the operator finished, not when use ended.
- **Proposal:** exclude Recovered trips from vehicle-hours and completed trips.
- **Example:** Cardiology has two completed trips of 1 h each and one trip recovered 30 hours after its planned end. Under the proposal it shows 2 h and 2 trips; under the first version it showed about 32 h and 3 trips.
- **Consequence:** a long unreturned use does not appear in the department's hours. Fleet KPIs (WW-90, ADR 0013) are separate and unchanged.
- **Recommendation:** accept for now; define "effective use duration" for Recovered trips if the PO wants them counted.
- **Approver:** PO. **Status:** Pending PO validation.

### XD-20 Migrations and integration order

- **Migrations:** `main` has migrations V1 to V8; the WW-35 branch (with WW-116) adds V9 `maintenance_ticket` and V10 `ticket_event`, and WW-26 also has a V9, so the first free number after those merge is V11. Forced RLS also covers `maintenance_ticket` and `ticket_event`. The specs name migrations by purpose and take the next free number at rebase time. Every new migration that backfills data by reading a table with forced RLS (today `vehicle` and `vehicle_attribute`, V7; after WW-22 also `organization`, `department`, `membership`, `invitation`) runs `SET LOCAL app.cross_organization = 'on'`: V7 forces RLS on the table owner too, so without it the read returns no rows (for example every WW-23 quota would be 0). V8 needed no such setting because `department` has no RLS yet. Its upgrade test checks the backfilled values.
- **Code added by one story into another's operation:** WW-33 adds the relocation-transit guard to WW-105's initial placement (with its column); WW-91 adds the vehicle-history write to WW-13's allocation (it owns the history table).
- **Integration order:**
  1. WW-105 (capacity contract, hub table, vehicle count).
  2. WW-13 and WW-23.
  3. WW-86 `account` migration, then WW-22 (membership policy, shared role service, last-Client-Manager guard, department quota through WW-23's rule), then WW-86 endpoints and deactivation. WW-86's booking-cancellation step (needs WW-30/31/87) and its health page (needs WW-117) come later, like WW-24 phase 2.
  4. WW-30 (Booking, other developer).
  5. WW-24 phase 1.
  6. WW-91 (needs reassignment in WW-30) and WW-33 (needs WW-116 and WW-35 tickets).
  7. WW-88.
  8. WW-24 phase 2.
- **WW-117:** independent of the others except XD-18, a nullable `organizationId` on `fleet.api.VehicleRef` (fleet owner) for per-organization telemetry lag, and the shared membership policy (XD-15) to resolve the organization.
- **WW-33** also depends on the WW-35 workflow, which Jira does not list. Jira also lacks a "WW-105 blocks WW-13" link.
- **Status:** Engineering.

### XD-22 Quota follows the actual trip, not the plan, only at the ends

- **Stories:** WW-24 (raised it), WW-30 (owns the counting predicate that WW-24 reuses).
- **Question:** BR2 counts bookings in their half-open interval. What happens when the actual trip differs from the plan?
- **Current requirement:** BR2, BR26 (extension); nothing on early or late returns.
- **Proposal:** an early return frees the quota at the actual end; a late or Overdue trip does not extend the counted interval; an approved extension uses the new interval.
- **Example:** a 09:00–11:00 booking returned at 09:45 frees its slot at 09:45. A booking ending at 09:50 whose vehicle is still out at 10:00 no longer counts at 10:00.
- **Alternatives:** count the planned interval only (an early return keeps blocking quota); count until the actual return (lateness blocks colleagues).
- **Recommendation:** accept.
- **Impact:** BR2 clarification; WW-30 predicate and tests; WW-24 shows the same numbers.
- **Approver:** PO; WW-30 developer for the predicate. **Status:** Pending PO approval.

### XD-21 Allowed ranges for the four booking rules

- **Story:** WW-23.
- **Question:** Table 3.1 gives defaults (maximum duration 120 min, minimum battery 20 %, turnaround 10 min, no-show 15 min), not the range a Client Manager may set.
- **Proposal:** the PO sets the ranges. Until then the specs keep only technical validation (positive values, battery 0 to 100 %) and do not invent product limits.
- **Approver:** PO. **Status:** Open, PO input needed (not blocking the start of WW-23, blocking its boundary tests).

## Answers received in the team PRs (2026-12-09 to 2026-12-10)

Read in full on 2026-12-11: descriptions, reviews, inline threads and replies of PRs #79, #80, #84, #102, #104, #105, #106, #107 and #108. PR #102 (this page) and PR #80 have no answer yet. Only what is written in a comment counts; a reply that agrees to do something later is a developer contract, not something already built.

### Product Owner decisions

| Topic | Decision | Source | Stories affected |
|---|---|---|---|
| Retirement (XD-12) | Approved: retired vehicles count in the global retired total; deallocated only after physical removal is confirmed | [#107](https://github.com/Amorim3000/work-wheels/pull/107#issuecomment-7556478492), 2026-12-09 | WW-91, WW-105, WW-13, WW-23 |
| Ticket `organization_id` | Historical: the organization of the vehicle when the ticket was created; it does not follow the vehicle. A vehicle with unresolved tickets must not be transferred to another organization | [#84](https://github.com/Amorim3000/work-wheels/pull/84#issuecomment-7556476102), 2026-12-09 | WW-13 |
| Ticket workflow | `ASSIGNED → IN_PROGRESS → RESOLVED` is mandatory; no shortcut from ASSIGNED to RESOLVED | [#106](https://github.com/Amorim3000/work-wheels/pull/106#issuecomment-7556477692), 2026-12-09 | WW-33 |
| Leaving MAINTENANCE | Only with no unresolved blocking ticket **and** proper confirmation that the fault is fixed. Missing or stale telemetry is not proof. Activation never removes a maintenance restriction | [#106](https://github.com/Amorim3000/work-wheels/pull/106#issuecomment-7556477692), 2026-12-09 | WW-91, WW-33 |
| Stale telemetry | BR5 already decides it: stale is shown as unknown for operational decisions; the last value stays visible with its age for diagnosis | [#105](https://github.com/Amorim3000/work-wheels/pull/105#issuecomment-7556476795), 2026-12-09 | WW-117, WW-105, WW-33 |
| Fleet dashboard shortage | Operational fleet availability, not booking eligibility; reporting does not repeat Booking's rules | [#107](https://github.com/Amorim3000/work-wheels/pull/107#issuecomment-7556478492), 2026-12-09 | WW-24, WW-117 |
| Dashboard filters | Organization and type filters carry over to the ticket list later; for now the ticket panel is global and labelled fleet-wide | [#107](https://github.com/Amorim3000/work-wheels/pull/107#issuecomment-7556478492), 2026-12-09 | WW-24, WW-117 |
| Near-deadline tickets | Only unassigned (`OPEN`) tickets with 25 % or less of the SLA window left, overdue included; not ASSIGNED or IN_PROGRESS. Reuse the shared temporal SLA calculation. This **corrects** the PO's inline reply of the same day | [#107](https://github.com/Amorim3000/work-wheels/pull/107#issuecomment-7595284022), 2026-12-10 17:54 (replaces [17:48](https://github.com/Amorim3000/work-wheels/pull/107#discussion_r4876645711)) | (WW-26; none of the nine) |
| SLO5 | A shared engineering task for the p95 of the fleet and ticket dashboard endpoints under the 25-user workload, reusing WW-117's instrumentation; no cache before measuring. Francisco creates it and links WW-26 and WW-117 | [#107](https://github.com/Amorim3000/work-wheels/pull/107#issuecomment-7595284022), 2026-12-10 | WW-117 |
| SLA scope | Global per-priority defaults for the MVP; per-organization or per-contract SLAs are out of scope | [#84](https://github.com/Amorim3000/work-wheels/pull/84#issuecomment-7556476102), 2026-12-09 | WW-33 |
| Accounts and organizations | ADR 0016: one account belongs to one organization; a person working for several organizations has several accounts. One account may hold several roles inside its organization | [#108](https://github.com/Amorim3000/work-wheels/pull/108#issuecomment-7556479346), 2026-12-09 | WW-22, WW-86 |
| Approval gates | Not new: QA Manual §2.3 already requires human approval of `spec.md` and `plan.md` before implementing a business feature, and an independent test design for critical features | [#104](https://github.com/Amorim3000/work-wheels/pull/104#issuecomment-7556480208), 2026-12-09 | all nine |

### Developer contracts agreed with Nuno Costa (WW-116, WW-34, WW-35, WW-26, WW-28)

| Contract | Who builds what, and when | Source |
|---|---|---|
| `currentHub` is the official location | Fleet owns it (WW-105) and exposes it in `FleetApi`; the technician list then reads it, and the telemetry hub is only "last reported" | [#105](https://github.com/Amorim3000/work-wheels/pull/105#discussion_r4874716944) |
| One BR5 freshness policy | Defined in `telemetry.api` (limit plus observed and received timestamps; age = the worse of the two clocks). Francisco adds it with WW-117; Nuno then switches WW-34 to it | [#105](https://github.com/Amorim3000/work-wheels/pull/105#discussion_r4874717316) |
| Ticket list vs detail | The list is outstanding work; the detail still returns a resolved ticket to its assigned technician (regression test on the WW-35 branch, by Nuno) | [#105](https://github.com/Amorim3000/work-wheels/pull/105#discussion_r4874718339) |
| Cross-story scenario | After WW-105: two hubs, one technician, grouping, then a relocation; location follows Fleet. Written together | [#105](https://github.com/Amorim3000/work-wheels/pull/105#discussion_r4874718687) |
| Periodic refresh | Plain periodic REST (about 30 s, paused while hidden), one shared hook for WW-116, WW-34 and Francisco's pages; Nuno's follow-up | [#105](https://github.com/Amorim3000/work-wheels/pull/105#discussion_r4874717979), [#84](https://github.com/Amorim3000/work-wheels/pull/84#discussion_r4874715047) |
| Relocation effects inside the ticket transition | A kind-specific hook (`onStart`, `onResolve`) inside `withVehicleLock`, same transaction; a full destination rolls the whole transition back with no history row. Nuno adds the interface (no-op for REPAIR) when WW-33 starts; Francisco implements it for RELOCATION | [#106](https://github.com/Amorim3000/work-wheels/pull/106#discussion_r4874721315) |
| Lock order | Maintenance advisory lock → ticket → vehicle → hub (see XD-17) | [#106](https://github.com/Amorim3000/work-wheels/pull/106#discussion_r4874720605) |
| Telemetry vs release race | Telemetry ingestion and the release both take the vehicle row lock; built in WW-28 by Nuno with a PostgreSQL interleaving test | [#106](https://github.com/Amorim3000/work-wheels/pull/106#discussion_r4874720232) |
| One release decision | Exposed through `MaintenanceApi`, so WW-28 can run the same evaluation when a fault clears | [#106](https://github.com/Amorim3000/work-wheels/pull/106#discussion_r4874720935) |
| Vehicle history on release | `releaseFromMaintenance(vehicleId, cause)`, cause = ticket id, actor, time; Fleet writes its own history row in the same transaction. Changed when WW-91 adds the history table | [#106](https://github.com/Amorim3000/work-wheels/pull/106#discussion_r4874721691) |
| Unresolved tickets for allocation | `MaintenanceApi.hasUnresolvedTicket(vehicleId)`, added by Nuno when WW-13 needs it. *Replaced on 2026-12-11 by the proposal `fleet.api.VehicleTicketGuard` (decision E1), which still needs Nuno's agreement* | [#84](https://github.com/Amorim3000/work-wheels/pull/84#discussion_r4874715818) |
| Reporting module | WW-24 and WW-117 live in WW-26's `reporting` module (domain/application/adapter), each with its own application service; `ReportingArchitectureTest` extended per dashboard; one query convention `clientId`, `type` | [#107](https://github.com/Amorim3000/work-wheels/pull/107#discussion_r4874724319), [#107](https://github.com/Amorim3000/work-wheels/pull/107#discussion_r4874723924) |
| Profile refresh | `refreshProfile()` in `SessionProvider` (entering the Account page, window focus) re-reads `/me`; the backend stays the authority. Nuno adds it when Francisco's membership changes land; the `/me` contract is revisited then (one organization, several roles) | [#108](https://github.com/Amorim3000/work-wheels/pull/108#discussion_r4874725361), [#108](https://github.com/Amorim3000/work-wheels/pull/108#discussion_r4874726019) |
| Multi-role fixture | An identity with `FLEET_MANAGER` and `ADMIN` checked on desktop and at 360 px, added with the WW-86 seed account | [#108](https://github.com/Amorim3000/work-wheels/pull/108#discussion_r4874725692) |
| Navigation and accessibility | Francisco's areas reuse `SectionedArea`/`SectionLink`; #108 sets focus after menu navigation, a Tab-out test, an axe scan with the menu open, mobile tab order and widths 320, 330, 360 and 520 px | [#108](https://github.com/Amorim3000/work-wheels/pull/108#discussion_r4874727167), [#108](https://github.com/Amorim3000/work-wheels/pull/108#discussion_r4874726411) |
| Jira and Xray conventions | Stable AC ids; an Xray Test is one criterion and may have several scenarios under one `@TEST_` key; JUnit is CI evidence only; import, read-back and Test Plan membership are separate steps; provenance of every rule in Implementation details (PR #104, not yet merged) | [#104](https://github.com/Amorim3000/work-wheels/pull/104#discussion_r4874728618), [#104](https://github.com/Amorim3000/work-wheels/pull/104#discussion_r4874729047) |

### Still open after these answers

| Item | Question | Who decides |
|---|---|---|
| Release confirmation for telemetry faults | Does "proper confirmation that the fault was fixed" also require a fresh reading without the fault before releasing? Today the technician's resolution counts, and a vehicle with no telemetry is released by it | PO ([#106](https://github.com/Amorim3000/work-wheels/pull/106#issuecomment-7590981885)) |
| W116-F-26 | The ticket is committed before the vehicle is blocked. Francisco's answer (decision E6 below): one transaction for the ticket and the vehicle state; a booking-side check only as an extra guard | WW-116 developer to agree; WW-30 developer for the optional booking check ([#84](https://github.com/Amorim3000/work-wheels/pull/84#discussion_r4874714716)) |
| Telemetry lock and tickets | Separate transactions with reliable recovery (XD-17, decision E2 below) | Nuno Costa (WW-28) |
| XD-17 comment on this PR | Nuno offered to record the advisory-lock order here as a review comment; it is now written in XD-17 instead | — |
| Small technical Jira task for the shared UI (#108) | Nuno creates it | Nuno Costa |
| Every other XD and story-level item | No answer yet; still pending as listed above | PO |

## Engineering review and integration contracts (2026-12-11)

An independent architecture review checked the nine plans against `main`, the WW-35 branch and the WW-26 branch. It found no lock-order inversion inside the nine plans themselves; the problems are module directions, one race in ticket opening, and inconsistent names. None of the fixes below changes product behaviour, so they are engineering decisions recorded in the specs; they still need the developers named here to agree. The only item that needs the PO is the last row.

| Finding | What changes | Who must agree |
|---|---|---|
| WW-91 removal confirmation and WW-13 allocation ask about tickets from `fleet`, but `maintenance` depends on `fleet` (Table 4.4) | One port, owned by `fleet.api` and implemented by `maintenance`: `VehicleTicketGuard`. Prototype compiles with a new ArchUnit rule "fleet never depends on maintenance or booking", whose negative control fails as expected | Nuno Costa (WW-116/35) |
| `maintenance` already imports `telemetry.api` on the WW-35 branch, and WW-28 would call `MaintenanceApi`: a cycle outside Table 4.4 | Telemetry notifies after its commit; the fault catalogue (`FaultCategories`) moves to a module both may use, or the team amends Table 4.4 in an ADR | Nuno Costa; the team for any Table 4.4 change |
| Ticket opening reads the vehicle's organization before the advisory lock (`TicketService.open`), so a ticket opened during an allocation can be stored with no organization and hidden by RLS | Read the organization (and RETIRED) again inside the insert transaction, after the advisory lock; WW-13 adds the concurrency test "allocation vs ticket open" | Nuno Costa (WW-116) |
| WW-117 planned to use `MembershipService`, which WW-26's `ReportingArchitectureTest` forbids for reporting | The caller's organization comes from `iam`, resolved from local memberships and passed as a request attribute (decision E4 below); the ArchUnit rule stays | WW-26 developer |
| WW-23's `department.quota NOT NULL` breaks `DevSeeder`, `SyntheticDataLoader` and two test fixtures | The quota rule (XD-07) is applied by every department writer; listed in WW-23's tasks | — |
| WW-24 promised that one section still loads when the other fails, inside one transaction | One transaction per section | — |
| WW-22 cancels bookings from `organization` with no port | Uses WW-86's `organization.api.PersonBookingsPort`, implemented by `booking` | WW-30/31 developer |
| Error codes: generic `VERSION_CONFLICT`, two codes for the same missing person, one code missing from XD-14 | `HUB_VERSION_CONFLICT`, `USE_RULES_VERSION_CONFLICT`, `MEMBER_NOT_FOUND`, `VEHICLE_HAS_UNRESOLVED_TICKETS` added to XD-14 | — |
| WW-13 FR-014 applied the PO's "no transfer between organizations with an unresolved ticket" (#84) to vehicles allocated from the pool | Relabelled as a reviewer reading for the PO to confirm | PO |

### Engineering decisions taken by Francisco Correia (2026-12-11)

These close the open engineering questions of the nine stories. They are Francisco Correia's decisions as the author of those stories. They are **not** agreements of the other developers and **not** PO decisions: the right column names who still has to agree before the code that depends on them is merged.

| # | Decision | Still needs |
|---|---|---|
| E1 | **`fleet.api.VehicleTicketGuard`, implemented by `maintenance`**, is the only way `fleet` (WW-13 allocation, WW-91 removal confirmation) asks about unresolved tickets. It is `Propagation.MANDATORY`: the check and the protected change run in the caller's transaction, and the advisory locks it takes stay held until that transaction commits. It replaces the `MaintenanceApi.hasUnresolvedTicket` call offered in #84, which would make `fleet` depend on `maintenance`. | WW-116 developer (Nuno Costa) to implement it in `maintenance` |
| E2 | **Telemetry and maintenance run in separate transactions**, in the XD-17 order. Telemetry's transaction locks the vehicle and records the reading and the vehicle state, and writes no ticket. Maintenance then opens or escalates the ticket in its own transaction, advisory lock first. Several advisory locks are taken by real lock key, ascending, each key once. **Recovery:** in the same transaction as the reading, telemetry records that a ticket is still owed (an outbox row, or Spring Modulith's event publication registry); a dispatcher calls maintenance after commit and a scheduled retry repeats calls that did not complete, including after a restart. Ticket opening is idempotent per vehicle and fault category (an existing unresolved ticket counts as success; `uq_ticket_unresolved` is the backstop), so a repeat never creates a second ticket. The vehicle is already blocked by telemetry's own transaction, so a delay in opening the ticket never makes an unsafe vehicle bookable. | WW-28 and WW-35 developer (Nuno Costa) |
| E3 | **`TicketService.open` reads the vehicle's organization (and whether it is `RETIRED`) after taking the advisory lock**, inside the insert transaction, never before it. Tests: an IT that interleaves an allocation (WW-13) with a ticket open on the same vehicle in both orders and checks that the ticket carries the organization the vehicle has when it commits, and is visible to that client under RLS; WW-13's concurrency case C-7 covers the allocation side. | WW-116/WW-35 developer (Nuno Costa) |
| E4 | **WW-117 gets the caller's authorized organization from `iam`**, which resolves it from the local memberships (as `TenantContextFilter` already does) and passes it to reporting as a request attribute. Reporting never calls `MembershipService`; `ReportingArchitectureTest` stays as it is. Written into the WW-117 spec, plan, data model and tasks (T023a). | WW-26 developer (Nuno Costa), only to confirm that the reporting rule stays unchanged |
| E5 | **Recommendation:** the "no unresolved tickets" rule also applies to allocation from the unallocated pool (WW-13 FR-014) and to the physical-removal confirmation (WW-91 Q16). The specs keep it and mark it as a proposal; the scenarios are tagged `@pending_po`. | **PO** |
| E6 | **W116-F-26:** opening a ticket and changing the vehicle's state happen atomically in one transaction (advisory lock → ticket → vehicle). Concurrent opens for the same vehicle are serialised by the advisory lock. A second open sees the existing unresolved ticket and gets the documented conflict or idempotent answer. A `23505` on `uq_ticket_unresolved` maps to the same answer and is never a 500. A booking-side check for blocking tickets in WW-30 eligibility would be a second line of defence only, not the main guarantee. | WW-116 developer (Nuno Costa); WW-30 developer (Afonso Amorim) for the optional booking check |

### Contracts the other stories can build against

These are the interfaces our stories will publish. Each states its transaction, its locks and what a test double should do, so the colleagues can write their code and tests against a fake before our implementation lands. They are proposals until the owning spec is approved; a change after that is announced in the owning PR.

| Interface (module) | Owner → consumers | Contract |
|---|---|---|
| `fleet.api.VehicleTicketGuard.lockAndFindWithUnresolvedTickets(Collection<UUID>) → Set<UUID>` | WW-13 and WW-91 own it; implemented by maintenance (WW-116) | `Propagation.MANDATORY`; called before any vehicle row lock; takes the advisory lock of each distinct key in ascending key order, then returns the ids with a ticket not `RESOLVED`. Fake: a set of blocked ids |
| `fleet.api.VehicleHubs` (`placeFromOperatorLocation`, `leaveHubForTrip`, `parkAtReturn`, `startRelocation`, `completeRelocation`) and the `currentHub` read (WW-105 FR-021) | WW-105 and WW-33 → WW-87, WW-88, WW-35, WW-26 | Each write locks the vehicle row, then (when placing) the hub for the BR11 check; the relocation methods are `MANDATORY` and throw `RelocationRefusedException` (`HUB_FULL`, `ORIGIN_MISMATCH`, `VEHICLE_IN_TRIP`, …) with nothing changed. Fake: an in-memory map of vehicle → hub with a capacity per hub |
| `organization.api.Hubs` (`list`, `find`) with `HubView.freePlaces()` | WW-105 → WW-26, WW-33, WW-88 | Read-only, caller's scope; a hub outside the scope is "not found" |
| `organization.api.DepartmentQuery` and `MembershipService.bookingDepartmentOf(subject)` | WW-22 → WW-30, WW-24 | Read-only; empty when the subject has no EMPLOYEE role |
| `organization.api.UseRulesApi` (`rulesFor`, `eligibleTypes`, `quotaOf`, `lockQuota`) | WW-23 → WW-30, WW-31 | `lockQuota` is `MANDATORY` and locks the department row (after the organization, XD-17); reporting gets a read-only `DepartmentQuotaQuery` split from it |
| `organization.api.PersonBookingsPort` (`hasActiveTrip`, `cancelBookingsWithoutTrip`) | WW-86 and WW-22 own it; implemented by booking (WW-30/31/87) | `MANDATORY`; cancellation locks booking rows after the organization |
| `fleet.api.VehicleWithdrawn` event and `VehicleLifecycleHistory` | WW-91 → WW-30 (reassignment), WW-24, WW-26 | Event after commit, carrying the vehicle version after the change; history is read-only |
| `telemetry.api` freshness policy (BR5) | WW-117 → WW-34, WW-26, WW-28 | One function decides "stale" from the reading age; the threshold comes from configuration |

## Updated specs

Each spec is on its own branch, not merged. The commit is the state the PO reads with this page (updated 2026-12-11 with the answers above, the engineering review and the independent test design); `review-questions.md` in each folder keeps the original questions as history. None of the nine specs is approved yet: QA Manual §2.3 requires human approval of `spec.md` and `plan.md` before implementation.

| Story | Branch | Commit | Waits on |
|---|---|---|---|
| WW-105 Hubs and capacity | [`WW-105-hubs`](https://github.com/Amorim3000/work-wheels/tree/WW-105-hubs/specs/WW-105-hubs) | [`5e6984c`](https://github.com/Amorim3000/work-wheels/commit/5e6984cd0c4086efceabb55b480ac02b8f382a10) | XD-04, XD-05, XD-13 (Jira AC4 exception) |
| WW-23 Rules of use and quotas | [`WW-23-rules-of-use`](https://github.com/Amorim3000/work-wheels/tree/WW-23-rules-of-use/specs/WW-23-rules-of-use) | [`db03366`](https://github.com/Amorim3000/work-wheels/commit/db03366e8012ce33e01e71b9a06bb0557cfefa52) | XD-07, XD-09, XD-21, RQ-08 |
| WW-22 Departments and members | [`WW-22-departments`](https://github.com/Amorim3000/work-wheels/tree/WW-22-departments/specs/WW-22-departments) | [`6dcdeb4`](https://github.com/Amorim3000/work-wheels/commit/6dcdeb4b5d0d7b0c8c82cfcadc8d96e8c395f5a2) | XD-15a, XD-15c; WW-86 `account` table; WW-23 migration (department quota) |
| WW-117 Technical metrics | [`WW-117-technical-metrics`](https://github.com/Amorim3000/work-wheels/tree/WW-117-technical-metrics/specs/WW-117-technical-metrics) | [`d6ff6f5`](https://github.com/Amorim3000/work-wheels/commit/d6ff6f52e0b6e71546a2011bb4650e30eb3564c3) | XD-18 (ADR 0008 amendment) |
| WW-86 Account administration | [`WW-86-account-admin`](https://github.com/Amorim3000/work-wheels/tree/WW-86-account-admin/specs/WW-86-account-admin) | [`d88b4f3`](https://github.com/Amorim3000/work-wheels/commit/d88b4f3e65b98db99a25b9be35264122beb75baa) | XD-15a/b/d; WW-22 policy; WW-30/31/87 and WW-117 for later phases |
| WW-91 Vehicle activation | [`WW-91-vehicle-activation`](https://github.com/Amorim3000/work-wheels/tree/WW-91-vehicle-activation/specs/WW-91-vehicle-activation) | [`2c82402`](https://github.com/Amorim3000/work-wheels/commit/2c824020dd4256593b4b5206a025f7b22f260318) | XD-11, Q16; WW-30 reassignment; `VehicleTicketGuard` port (WW-116 developer) |
| WW-24 Department usage | [`WW-24-department-usage`](https://github.com/Amorim3000/work-wheels/tree/WW-24-department-usage/specs/WW-24-department-usage) | [`1bbff58`](https://github.com/Amorim3000/work-wheels/commit/1bbff5857b150547da1b07679459a7991fbbe792) | XD-19, XD-22, PO-24-2..4; WW-30, then WW-87/WW-88 for phase 2 |
| WW-13 Client organizations and allocation | [`WW-13-client-organizations`](https://github.com/Amorim3000/work-wheels/tree/WW-13-client-organizations/specs/WW-13-client-organizations) | [`f35af35`](https://github.com/Amorim3000/work-wheels/commit/f35af35a2cf306a298228391ea3b134035f6f538) | XD-06, XD-07, FR-014 pool reading; WW-105 merged first; `VehicleTicketGuard` port |
| WW-33 Relocate vehicles | [`WW-33-relocate-vehicles`](https://github.com/Amorim3000/work-wheels/tree/WW-33-relocate-vehicles/specs/WW-33-relocate-vehicles) | [`7047e33`](https://github.com/Amorim3000/work-wheels/commit/7047e33a4b17e68fb66578ed6cb9f750956ad5ae) | XD-13; WW-116 and WW-35 tickets |

## Sync after the PO answers

| Target | Owner | What |
|---|---|---|
| Product Specification (Google Doc) | PO | Accepted items: BR2 (XD-07), BR4/BR22 (XD-09), BR19 wording (XD-08), D-17 extension (XD-11), §3.3.1 (XD-12), D-10 extension (XD-15b), new last-Client-Manager rule (XD-15a), BR11/BR23/BR24 if XD-05 is accepted |
| Jira | PO / story owners | WW-13 AC1–AC3/AC6, WW-33 AC2/AC3, WW-117 AC5 and new AC6, WW-23 AC3 (remove "Q10"), WW-86 AC4/AC6, WW-91 (D-12/D-17 no longer open), link "WW-105 blocks WW-13"; Xray WW-15, WW-36, WW-37, WW-48, WW-98, WW-119 scenario 8, WW-121 scenario 4 |
| ADRs | Team | ADR 0008 amendment (XD-18), ADR 0014/0018 amendment (XD-15d), ADR 0011 only if XD-05 is accepted |
| Specs | Francisco Correia | Move accepted items from "Pending PO approval" to "PO decision" in the nine specs |
