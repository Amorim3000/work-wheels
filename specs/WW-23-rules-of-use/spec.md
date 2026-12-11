> Status: Draft — review consolidated 2026-12-07, team answers incorporated 2026-12-11; not approved. Pending: human approval of this spec and its plan (QA Manual §2.3), XD-07 (General department starts at quota 0), XD-09 (type-eligibility preservation as BR4 clarification), RQ-01..RQ-04 / XD-21 (configuration limits), RQ-08 (deny-list semantics, Jira AC3 open-decision reference), XD-17 and XD-09 developer contracts with WW-30/31/87, XD-03 capacity contract with WW-105 (`changeRuleCapacity`), XD-22 (quota interval vs actual trip times), initial-quota rule contract with WW-22, VehicleType contract with the fleet owner.

# Feature Specification: WW-23 — Configure quotas and rules of use

**Feature branch:** `WW-23-rules-of-use` (folder `specs/WW-23-rules-of-use/`)
**Created:** 2026-12-07 | **Review consolidated:** 2026-12-07 | **Status:** Draft, not approved
**Input:** Jira [WW-23](https://work-wheels-tqs.atlassian.net/browse/WW-23) (read 2026-12-07, last updated 2026-11-29), [Product Specification](https://docs.google.com/document/d/18p4Uql2_2QI4oAJW3QtpVEb1s9XcJhCKSQe9QsCZ5wk/edit) (Drive revision 2026-11-30) §2.2 S3, §2.4 FR-C1/FR-C2, §2.5 US03/N9, §2.6 UC9, §3.1 Figure 3.1a text, §3.2.1 Table 3.1, §3.2.3, §3.2.4; `doc/content/requirements/product-baseline.md`; ADR 0002, 0003, 0010, 0011, 0014, 0016; PO decisions recorded in WW-107 (PR #80 not merged yet); cross-cutting decision register of 2026-12-07 (XD-nn ids).

**Provenance labels.** Every decision below carries one label: *Official requirement* (Product Specification, accepted ADR, Jira AC), *PO decision* (recorded in WW-107, PR #80 not merged yet), *Reviewer decision* (story author during the review; not PO-approved), *Engineering recommendation*, *Pending PO approval*, or *Developer contract with <story/owner>*. Cross-cutting decisions cite their XD id. History of every question and its outcome: [review-questions.md](review-questions.md).

## Summary

Rui, the client manager, decides how his organization shares its vehicles: how many bookings each department may hold at the same time (quota), the maximum booking duration and the other rules of use, which vehicle types each department may not use, and how many vehicles each hub may hold under the client's rule (rule capacity, within the operator's physical capacity). This story stores and validates those values and publishes them to the modules that enforce them. Search and booking enforce them (WW-29, WW-30); this story does not.

## Decisions consolidated in the review (2026-12-07)

Plain summary first; the requirements below carry the detail.

- **Quota** is the maximum number of a department's bookings that overlap at any instant, not historical use (Official requirement: BR2, §3.2.3). The stored value is the *configured* quota; the value booking uses is the *effective* quota = min(configured, allocated vehicles F) (Reviewer decision, XD-07). Setting a configured quota above the current F is refused with `409 QUOTA_ABOVE_ALLOCATION` (Official BR2 + XD-14). A new department starts at F (Reviewer decision, XD-07).
- **Consequence the PO must see (Pending PO approval, XD-07).** A new organization's General department is created before any vehicle is allocated, so it starts with quota 0 and nobody can book until Rui raises it. Example below (FR-003).
- **Rules of use.** Only the four AC2 parameters are client-editable: maximum duration, minimum battery, turnaround, no-show (Official requirement: Jira AC2). Defaults from Table 3.1. The configuration limits of each one have no source and stay open (RQ-01..RQ-04, PO). The deposit stays at the official €10, not editable here (Reviewer decision).
- **Vehicle-type eligibility** is per department (Official: FR-C1, N9, BR4) and stored as a deny-list: no rows means every known type is allowed (Reviewer decision, pending PO approval because Jira AC3 lists the semantics as an open decision). This is *vehicle-type eligibility*, not user/account eligibility (XD-10).
- **Accepted conditions are kept by each booking** (snapshot at acceptance, owned by WW-30; XD-09). Later rule changes apply only to new bookings. Keeping the accepted type eligibility across later restriction changes and transfers clarifies BR4 → Pending PO approval.
- **Hub rule capacity** lives on WW-105's `hub` row (`rule_capacity`, nullable). Effective capacity = rule capacity when set, otherwise physical (Reviewer decision, XD-03). BR11 and BR23 are checked only through WW-105's capacity contract; WW-23 never re-implements them (XD-01, XD-03).
- **Errors** follow XD-14: 409 for refusals that depend on current state, 422 `VALIDATION_FAILED` only for malformed or out-of-domain input, 404 for anything outside the caller's tenant.
- **Locks** follow the global order of XD-17: a quota change takes organization (share, reads F) then department; a rule-capacity change takes organization then hub.

## User scenarios and testing

### User Story 1 — Set a department quota (Priority: P1)

Rui sets how many bookings each department may hold at the same time, never more than the vehicles allocated to his organization.

**Why this priority:** booking (WW-30) cannot enforce BR2 without a quota; WW-24 reads it.

**Independent test:** with a synthetic organization holding N allocated vehicles, save quota N for a department (accepted) and N+1 (refused with `409 QUOTA_ABOVE_ALLOCATION`); save 0 (accepted); then lower the quota below the department's current use and confirm the save succeeds and no booking is changed.

**Acceptance scenarios:**

1. *(Jira AC1)* **Given** an organization with N allocated vehicles and one of its departments, **When** its client manager saves a quota between 0 and N for that department, **Then** the configured quota is stored; **and When** they save a quota above N, **Then** it is refused with `409 QUOTA_ABOVE_ALLOCATION` and the previous quota is unchanged.
2. *(Jira AC5)* **Given** a department whose current simultaneous bookings exceed a new, lower quota, **When** the client manager saves the lower quota, **Then** the quota is saved, every existing booking is kept unchanged, and new bookings for that department are refused while they would push its peak simultaneity above the new quota. *(The refusal of new bookings is enforced and verified by WW-30; this story proves that the save is accepted and changes no booking. See traceability.)*
3. *(Reviewer decision, XD-07)* **Given** a department with configured quota 8 in an organization with 10 allocated vehicles, **When** 4 vehicles are deallocated (F = 6), **Then** the configured quota stays 8 and the effective quota is 6; **and When** 3 vehicles are allocated again (F = 9), **Then** the effective quota is 8, with no action by Rui.

### User Story 2 — Change rule values (Priority: P1)

Rui changes the maximum duration, minimum battery, turnaround and no-show values for his organization.

**Why this priority:** WW-29, WW-30 and WW-87 read these values instead of hard-coding them.

**Independent test:** a new organization reads the Table 3.1 defaults; a client manager changes a value; the published rules query returns the new value and a new version; a value outside the technical domain is refused. Boundary tests for the product limits are added once the PO sets them (RQ-01..RQ-04).

**Acceptance scenarios:**

1. *(Jira AC2)* **Given** an organization with the default rules (120 min maximum duration, 20% minimum battery, 10 min turnaround, 15 min no-show), **When** its client manager changes a rule to a value within its limits, **Then** the new value is stored and returned by the rules query; a value outside its limits is refused with `422 VALIDATION_FAILED` naming the field. *(The product limits are Pending PO approval, RQ-01..RQ-04; until then only the technical domain of FR-007 is enforced.)*
2. *(Jira AC2, second sentence)* **Given** bookings that exist before a rule change, **When** the rule value is changed, **Then** the new value applies only to bookings accepted after the change and existing bookings keep the values they were accepted with. Example: a booking ending 10:00 accepted with turnaround 10 keeps blocking its vehicle until 10:10 after Rui changes the turnaround to 20; a booking accepted after the change blocks 20 minutes after its own end. *(Snapshot owned by WW-30, XD-09; the proof that an existing booking is unaffected belongs to WW-30 and WW-87.)*

### User Story 3 — Restrict vehicle types per department (Priority: P2)

Rui decides which vehicle types a department may not use, for example no cargo bikes for Administration (N9 example).

**Why this priority:** FR-C1 "who may use which vehicles"; BR4 requires an eligible type at use.

**Independent test:** set the restricted types of a department; the eligibility query returns every known type except those; a department with no restrictions gets every known type; a department that restricts every type gets the empty set; an unknown type is refused.

**Acceptance scenarios:**

1. *(Jira AC3)* **Given** a vehicle type that is not allowed for a department, **When** a member of that department searches or books, **Then** they never see or get a vehicle of that type. *(This story stores the restriction and publishes the resolved allowed set; WW-29 and WW-30 apply it to search and booking and own the end-to-end proof.)*
2. *(Reviewer decision, listed for PO confirmation (WW-153); Pending PO approval because it changes Jira AC3 (removal of the Q10 reference), RQ-08)* **Given** the department Administration with no restriction rows, **When** the allowed types are read, **Then** they are {ELECTRIC_BIKE, CARGO_BIKE}; **When** Rui restricts CARGO_BIKE, **Then** they are {ELECTRIC_BIKE}; **When** he restricts both, **Then** the set is empty and the department can make no new booking.

### User Story 4 — Set hub rule capacity (Priority: P2)

Rui sets how many vehicles each of his hubs holds under his rule, within the operator's physical capacity.

**Why this priority:** FR-C1 "vehicles held per hub", BR11, BR23.

**Independent test:** with a hub of physical capacity P in an organization of N allocated vehicles, save rule capacity P (accepted), P+1 (refused), a value below the vehicles now at the hub (refused), a value that drops the sum of effective capacities below N (refused), and a value that keeps the sum ≥ N but below the 0.75 margin (saved with a warning). Clearing the rule makes the effective capacity equal to physical.

**Acceptance scenarios:**

1. *(Jira AC4, first sentence)* **Given** a hub with physical capacity P, **When** the client manager sets its rule capacity above P, **Then** it is refused with `409 RULE_CAPACITY_ABOVE_PHYSICAL` and the previous value is unchanged.
2. *(Jira AC4, second sentence; XD-01)* **Given** an organization with N allocated vehicles, **When** a rule capacity change would make the sum of its hubs' effective capacities lower than N, **Then** it is refused with `409 HUB_CAPACITY_BELOW_FLEET`; **and When** the sum stays at least N but 0.75 × sum is lower than N, **Then** it is saved and the response carries the warning `HUB_MARGIN_LOW`. Example (§3.2.4, N = 60): sum 80 saved without warning; 79, 70 and 60 saved with the warning; 59 refused.
3. *(Official BR11; XD-03)* **Given** a hub with 5 vehicles parked, **When** the rule capacity is set to 4, **Then** it is refused with `409 HUB_CAPACITY_BELOW_OCCUPANCY`; rule capacity 0 is accepted only when the hub is empty and BR23 still holds.

### User Story 5 — Only the organization's client manager changes its rules (Priority: P1)

**Acceptance scenarios:**

1. *(Jira AC6)* **Given** a client manager of organization A, **When** they change the quota, rules, eligibility or hub rule capacity of organization A, **Then** the change is accepted if valid; **and Given** any other caller (an employee, a technician, a fleet manager, an admin, or a client manager of organization B), **When** they try to change organization A's values, **Then** it is refused and nothing changes (403 for a role without permission, 404 with no data for a client manager of B; BR17, ADR 0016, XD-14).

### Edge cases

- Quota exactly equal to F: accepted; F + 1: `409 QUOTA_ABOVE_ALLOCATION`. Quota 0: accepted, blocks new bookings. Negative or non-integer: `422 VALIDATION_FAILED`.
- Sum of department quotas above F (three departments of quota 10 with F = 10): accepted; each department is limited separately (Reviewer decision, XD-07).
- F falls below a configured quota (a retired vehicle deallocated after its removal is confirmed, WW-91 FR-006a; XD-12, PO decision 2026-12-09; WW-13 has no deallocation): configured is kept, effective = F; nothing is rewritten (XD-07).
- Lowering a quota below current use is not refused (AC5); the save does not read bookings.
- A quota save concurrent with a booking in the same department: serialized on the department row (ADR 0003), so a booking counts either the old or the new quota, never a mix.
- A quota save concurrent with an allocation change: serialized on the organization row (organization share in the quota save, organization update in WW-13; XD-17).
- Quota peak simultaneity: with quota 2, bookings 09:00–10:00 and 10:00–11:00, a new 09:00–11:00 booking is within quota (never more than 2 overlap; half-open intervals; turnaround excluded). Algorithm and tests belong to WW-30 (XD-07).
- Rule capacity exactly equal to physical capacity: accepted; physical + 1: refused. Below current occupancy: refused. 0: only for an empty hub with BR23 still true.
- A hub with no rule capacity: effective capacity = physical capacity (XD-03).
- The operator lowers physical capacity below an explicit rule capacity: refused by WW-105 (XD-03); the client rule is never edited silently.
- Turnaround changed between two bookings of the same vehicle: each booking keeps its own buffer (XD-09; example in US2).
- Booking shorter than the no-show timeout (09:00–09:10, no-show 15): the start deadline is min(start + no-show, end) = 09:10 (Reviewer decision, Pending PO approval, XD-09; owned by WW-87).
- A vehicle type unknown to the type catalogue in an eligibility request: `422 VALIDATION_FAILED`.
- A new vehicle type added to the catalogue later: allowed for every department until restricted (deny-list).
- Another organization's department or hub id: 404 with no data (BR17, ADR 0016, XD-14).

## Requirements

### Functional requirements

Quota

- **FR-001** The system MUST let the client manager of an organization set a configured quota for each of its departments: the maximum number of that department's bookings that overlap at any instant. *(Official requirement: Jira AC1; FR-C2; BR2; UC9; §3.2.3 "Quota is a simultaneous reservation limit, not historical utilisation".)*
- **FR-002** The configured quota MUST be a whole number ≥ 0. A value above the organization's allocated vehicles F at the moment of the change MUST be refused with `409 QUOTA_ABOVE_ALLOCATION` (detail names F) and the previous value kept. A negative or non-integer value is `422 VALIDATION_FAILED`. Quota 0 is valid and blocks new bookings. *(Official requirement: Jira AC1, BR2 "Quota at most the organization's allocated vehicles". Lower bound 0: Reviewer decision, XD-07. HTTP codes: XD-14.)*
- **FR-003** A department's quota MUST be initialized to F at the moment the department is created, and MUST NOT be raised automatically later. Existing departments are backfilled with F at migration time. *(Initial value: Reviewer decision, XD-07. Backfill: Engineering recommendation, XD-07. Ownership: WW-23 owns the quota column and the initial-value rule and edits `Organizations.createClient` for General (contract with WW-13); WW-23 publishes the rule; WW-22 calls it at department creation, in its own FR/task, and needs WW-23's migration first (Developer contract with WW-22).)*
  - **Consequence, Pending PO approval (XD-07).** Example: organization "Clínica Norte" is created on Monday; its General department is created with it, when F = 0, so General's quota is 0. On Tuesday the fleet manager allocates 10 vehicles (F = 10). General's effective quota is min(0, 10) = 0, so Marta's first booking is refused with `QUOTA_EXCEEDED` until Rui sets General's quota (for example to 10). Options for the PO: (a) keep this (recommended: one explicit configuration step, and a quota set deliberately is never overwritten); (b) when vehicles are allocated, raise General's configured quota to the new F only if it still equals the old F (keeps "the default follows the fleet", but cannot tell a deliberate 0 from the initial 0).
- **FR-004** Saving a quota below the department's current use MUST be accepted and MUST NOT modify, cancel or re-attribute any booking. *(Official requirement: Jira AC5; BR2; UC9 "Quota below current use blocks new bookings only".)*
- **FR-004a** The quota published to consumers MUST carry the configured quota, F and the effective quota = min(configured, F). When F drops, the configured value is preserved; the effective value recovers when F rises again. The sum of department quotas may exceed F. *(Reviewer decision, XD-07.)* WW-30 validates a new booking against the effective quota over its requested interval (peak simultaneity, half-open `[start, end)`, turnaround excluded); WW-24 shows usage against the effective quota and also shows the configured quota when they differ. *(Developer contract with WW-30 owner and WW-24, XD-07.)* Counted interval (XD-22, Pending PO approval; Developer contract with WW-30): an early return frees the quota at the actual end; a late or Overdue trip never extends the counted interval; an approved extension uses the new interval.

Rules of use (per organization)

- **FR-005** Each client organization MUST have rule values that start at the Table 3.1 defaults and that its client manager can change: maximum duration (120 min, BR3), minimum battery (20%, BR4), turnaround (10 min, BR22), no-show (15 min, BR21). *(Official requirement: Jira AC2; FR-C1; Table 3.1; ADR 0010.)*
- **FR-006** The organization's deposit amount (BR12, €10, "simulated, hold at start") MUST be published to WW-87 with the rules, at the official default, and is NOT editable in this story. *(Default: Official requirement, Table 3.1. Not editable: Reviewer decision, listed for PO confirmation (WW-153), RQ-05.)*
- **FR-007** A rule change outside the parameter's limits MUST be refused with `422 VALIDATION_FAILED` naming the field, and change nothing. Product limits are **Pending PO approval** (RQ-01..RQ-04, XD-21): Table 3.1 gives defaults and enforcement boundaries, not the range a client may choose, so no limit is invented here. Until the PO decides, only the technical domain is enforced: whole minutes, maximum duration ≥ 1, turnaround ≥ 0, no-show ≥ 1, minimum battery 0–100 %. *(Technical domain: Engineering recommendation. Configurable parameters stay configurable; none is turned into a fixed value.)*
- **FR-008** The other Table 3.1 parameters with Organisation scope (booking horizon 30 days, overtime grace 10 min, overtime rate €2 per started 15 min, overdue factor 2, hub margin A 0.75) MUST keep their official defaults, are NOT editable in this story, and MUST come from one source of defaults that consumers (WW-29, WW-118) read instead of their own constants. Exception, hub margin A: the value in use is WW-105's `organization.hub_margin` (per organization, default 0.75, no write path in I4); the single source holds only the 0.75 default (Reviewer decision in WW-105, D-WW105-06; coordinator decision 2026-12-07). Staleness, SLA targets and the full-hub allowance are technical or contractual parameters, not client rules; they are not part of this story. *(Defaults: Official requirement, Table 3.1. Not editable and single source: Reviewer decision, listed for PO confirmation (WW-153), RQ-09. Placement of the source: Engineering recommendation, plan.md.)*
- **FR-009** Each rule change MUST be stored atomically (all submitted values or none) and use optimistic versioning: a stale version is refused with `409 USE_RULES_VERSION_CONFLICT` (codes name the resource, XD-14). *(Engineering recommendation; mirrors D-09 for bookings.)*

Vehicle-type eligibility (department deny-list; XD-10 "vehicle-type eligibility")

- **FR-010** The client manager MUST be able to set, per department, the vehicle types its members may NOT use. *(Per department: Official requirement — Jira AC3; FR-C1 "who may use which vehicles"; N9; BR4 "of an eligible type for the user's department"; Scenario S3. Deny-list representation: Reviewer decision, listed for PO confirmation (WW-153); Pending PO approval because it changes Jira AC3 (removal of the Q10 reference), RQ-08.)*
- **FR-011** The allowed set of a department MUST be every type of the vehicle-type catalogue minus its restrictions: no restrictions = all types allowed; all types restricted = none allowed, so no new booking. A type added to the catalogue later is allowed until restricted. An unknown type in a request is refused with `422 VALIDATION_FAILED`. The catalogue is the fleet's current types (ELECTRIC_BIKE, CARGO_BIKE), still marked "proposed, not confirmed by the PO" in code; no type is added here. *(Reviewer decision, listed for PO confirmation (WW-153); Pending PO approval because it changes Jira AC3 (removal of the Q10 reference), RQ-08. Catalogue: code `fleet/domain/VehicleType.java`.)*
- **FR-012** WW-29 and WW-30 MUST consume the resolved allowed set from this story and never interpret restrictions themselves. A booking keeps the type eligibility accepted at confirmation, also after a later restriction or an employee transfer; new bookings use the current restrictions of the department that applies to them. *(Resolved set: Engineering recommendation. Preservation: Reviewer decision, Pending PO approval as a BR4 clarification, XD-09; Developer contract with WW-30 owner.)* Preserving accepted eligibility never overrides current vehicle state, blocking faults, telemetry (D-02), account status, allocation or current hub capacity (XD-09).

Hub rule capacity

- **FR-013** The client manager MUST be able to set or clear the rule capacity of each hub of the organization. The hub's effective capacity is the rule capacity when set, otherwise the physical capacity. The value is stored on WW-105's `hub` row as the nullable `rule_capacity`. *(Setting the rule: Official requirement — Jira AC4; FR-C1; BR11; BR23; ADR 0011; Figure 3.1a "operator-set physical capacity and client-set rule capacity". Default to physical and storage: Reviewer decision and Developer contract with WW-105, XD-03.)*
- **FR-014** A rule capacity above the hub's physical capacity MUST be refused with `409 RULE_CAPACITY_ABOVE_PHYSICAL`. A rule capacity below the number of vehicles whose `currentHub` is that hub MUST be refused with `409 HUB_CAPACITY_BELOW_OCCUPANCY`. Rule capacity 0 is accepted only for an empty hub, and only if BR23 still holds. A negative value is `422 VALIDATION_FAILED`. All three checks are outcomes of WW-105's `changeRuleCapacity` (`RULE_ABOVE_PHYSICAL`, `BELOW_HUB_OCCUPANCY`), checked under the organization → hub lock; WW-23 only maps them to these codes. *(Official requirement: Jira AC4, BR11. Mapping: Developer contract with WW-105. Occupancy counting: PO decision D-05 (WW-107, PR #80 not merged yet), XD-13. Zero and below-occupancy: XD-03.)*
- **FR-015** A rule capacity change MUST go through WW-105's capacity contract (BR23: sum of effective capacities ≥ F blocking, 0.75 × sum ≥ F warning, exact arithmetic), inside one transaction holding organization then hub (XD-17). Blocking → `409 HUB_CAPACITY_BELOW_FLEET`; warning → saved, response carries `HUB_MARGIN_LOW`. This story MUST NOT re-implement BR11 or BR23. *(Official requirement: Jira AC4 and Design "reuses the BR23 check from WW-105"; BR23; ADR 0011; XD-01, XD-03. Developer contract with WW-105.)*

Accepted-conditions snapshot (consumed by bookings)

- **FR-016** The published rules MUST carry a version that increases on every change. At acceptance, WW-30 stores on the booking the values it needs (department, accepted vehicle type, maximum duration, minimum battery, turnaround, no-show, deposit; the rules version as information only). Later rule changes apply only to new bookings; no rule history table is kept by WW-23. Modifying or extending a booking (WW-31, D-09) revalidates the resulting interval against the current rules, atomically, keeps the original on failure and never changes the department (BR19). The no-show start deadline is min(start + no-show, end). *(Snapshot: engineering consequence of Jira AC2, BR2 and BR19; Developer contract with WW-30/WW-31/WW-87 owners, XD-09. No-show deadline: Reviewer decision, XD-09, WW-87 contract. D-09: PO decision recorded in WW-107, PR #80 not merged yet.)*

Access and isolation

- **FR-017** Only a client manager of the organization MUST be able to read or change its quotas, rules, eligibility and hub rule capacities through the HTTP API; every other role is refused. ADMIN has no business permissions. Other modules read through `organization.api` and never need the client-manager endpoints. *(Writes: Official requirement — Jira AC6; FR-C1/C2; ADR 0014. Reads restricted to the client manager: Reviewer decision, least privilege, RQ-12.)*
- **FR-018** Every value is owned by one organization and is never read or written from another organization; another organization's department or hub id answers 404 with no data. New tenant tables get RLS (ENABLE + FORCE) following V7; RLS on `department` is delivered by WW-22. *(Official requirement: BR17; ADR 0002; ADR 0016 and its WW-25 addendum; XD-16.)*

Published contracts

- **FR-019** The organization module MUST publish, through `organization.api`, a rules query per organization (four editable rules, deposit, version), a resolved allowed-types query per department, and the single source of Table 3.1 Organisation-scope defaults, ready for WW-29, WW-30, WW-87, WW-105 and WW-118 on the first day of implementation. *(Official: Jira Design; ADR 0001. Shapes: Engineering recommendation, contracts/organization-api-rules-and-quota.md.)*
- **FR-020** The organization module MUST publish, through `organization.api`, a per-department quota read (configured, F, effective) and a quota lock that WW-30 calls inside its booking transaction to lock the department row before counting (`SELECT … FOR UPDATE`, `Propagation.MANDATORY`). *(Official: Jira Design; ADR 0003; §3.2.2 "Booking locks the department row before counting quota". Lock order: XD-17.)*

### Key entities

- **Department quota** — configured quota, a whole number ≥ 0 on the department row (the lockable row of ADR 0003); effective quota = min(configured, F), computed, never stored.
- **Rules of use** — one set per client organization: maximum duration, minimum battery, turnaround, no-show, and a version. Deposit and the other Organisation-scope values come from the single defaults source.
- **Department vehicle-type restriction** — a vehicle type a department may not use (deny-list row).
- **Hub rule capacity** — the client's limit for one hub (WW-105 `hub.rule_capacity`), at most its physical capacity; effective capacity = rule capacity if set, otherwise physical.
- **Margin warning** — `HUB_MARGIN_LOW`, a non-blocking result of a rule-capacity change (BR23).

### Dependencies

**Provided by this story (producer):**
- `organization.api` `UseRulesApi`: rules query, resolved allowed types, quota read and lock, Organisation-scope defaults → WW-29, WW-30, WW-31, WW-87, WW-24, WW-118 (WW-105 keeps margin A in its own `organization.hub_margin`). Shape: [contracts/organization-api-rules-and-quota.md](contracts/organization-api-rules-and-quota.md).
- HTTP endpoints for the client manager: [contracts/rules-http-api.md](contracts/rules-http-api.md).
- Hub rule capacity values → WW-105's hub query, which reports effective capacity.

**Consumed:**
- `hub` table, physical capacity, occupancy and the capacity contract (BR11/BR23, `Propagation.MANDATORY`) — WW-105 (XD-01, XD-03).
- Allocated-vehicle count F — one count owned by fleet through WW-105's port; counts every vehicle with `organization_id` = the organization, whatever its state or `active` flag (XD-02).
- Departments, department creation and `department` RLS — WW-22 (XD-16). The General department exists from the `default_department` migration on `main`.
- Vehicle-type catalogue — shared with the fleet module (Developer contract with the fleet owner; plan.md).
- Client-manager identity and tenant scope — existing `organization.api.MembershipService`, `TenantContext`, `TenantContextFilter` (WW-25/WW-85).

## Out of scope / owned by other stories

- Enforcing quota, maximum duration, minimum battery, turnaround, no-show and eligibility in search and booking; the peak-simultaneity algorithm; the snapshot storage: WW-29, WW-30, WW-31.
- The concurrent "last quota slot" test: WW-112 (WW-30 AC5).
- Holding and releasing the deposit; no-show release; trip-start battery check: WW-87.
- Department usage against quota, current and historical: WW-24.
- Creating, renaming and deleting departments; moving employees (BR19); `department` RLS: WW-22.
- Hubs, physical capacity, BR11/BR23 check and its locking: WW-105.
- Organization creation and vehicle allocation: WW-13. Retirement and the deallocation after confirmed removal: WW-91 (XD-12, PO decision 2026-12-09).
- Overtime, overdue and full-hub allowance values in use: WW-118, WW-88.
- Editing the deposit or any Table 3.1 parameter other than the four of AC2.

## Success criteria

- **SC-001** Every Jira AC of WW-23 maps to at least one planned test in [traceability.md](traceability.md), and the parts that only WW-29/WW-30/WW-87 can prove are named there.
- **SC-002** For each published value, the boundary pair is planned: quota = F accepted / F + 1 refused, 0 accepted; rule capacity = physical accepted / physical + 1 refused; occupancy accepted / occupancy − 1 refused; §3.2.4 sums 80 / 79 / 70 / 60 (warning from 79 down) / 59 (refused). Product-limit boundaries for the four rules are added once RQ-01..RQ-04 are decided.
- **SC-003** A new client organization reads exactly the Table 3.1 defaults, and no Table 3.1 Organisation-scope value appears as a literal outside the single defaults source.
- **SC-004** The two-organization test shows that no quota, rule, eligibility or hub rule capacity of organization A can be read or changed by any caller of organization B, including with a forgotten filter (row-level security).
- **SC-005** WW-30 can build and test its booking transaction against the published contract (lock before count, effective quota) before this story's screens exist.
- **SC-006** A client manager completes each change on the backoffice screen with no axe violations at WCAG 2.2 AA.

## Assumptions

- Vehicle allocation to organizations exists only as `vehicle.organization_id` today (`V1__vehicle.sql`); WW-13 owns its management.
- Department rows exist per organization (`V3__identity.sql:12-17`); every client organization has a General department (`default_department` migration on `main`).
- The estimate suggested in Jira is 8 (not yet agreed); a split is described in plan.md as an option only (RQ-16).
