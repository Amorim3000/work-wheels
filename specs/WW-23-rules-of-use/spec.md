> Status: Draft for review, not approved. Prepared 2026-12-07.

# Feature Specification: WW-23 — Configure quotas and rules of use

**Feature branch:** `WW-23-rules-of-use` (folder `specs/WW-23-rules-of-use/`)
**Created:** 2026-12-07 | **Status:** Draft for review, not approved
**Input:** Jira [WW-23](https://work-wheels-tqs.atlassian.net/browse/WW-23) (read 2026-12-07, last updated 2026-11-29), [Product Specification](https://docs.google.com/document/d/18p4Uql2_2QI4oAJW3QtpVEb1s9XcJhCKSQe9QsCZ5wk/edit) (Drive revision 2026-11-30) §2.4 FR-C1/FR-C2, §2.5 US03/N9, §2.6 UC9, §3.1 Figure 3.1a text, §3.2.1 Table 3.1, §3.2.3, §3.2.4; `doc/content/requirements/product-baseline.md`; ADR 0002, 0003, 0010, 0011, 0016; PR #80 decisions (tier b, not on main).

**Decision tiers used in this package.** (a) approved on `main` (ADRs 0001-0018, product baseline, Product Specification). (b) decided by the PO in WW-107, recorded only in unmerged PR #80. (c) still open. Everything still open is marked `[NEEDS CLARIFICATION: ...]` and has a section in [review-questions.md](review-questions.md).

## Summary

Rui, the client manager, decides how his organization shares its vehicles: how many vehicles each department may hold at the same time (quota), the maximum booking duration and the other rules of use, which vehicle types each department may use, and how many vehicles each hub may hold under the client's rule (rule capacity, within the operator's physical capacity). This story stores and validates those values and publishes them to the modules that enforce them. Search and booking enforce them (WW-29, WW-30); this story does not.

## Clarifications

Only approved decisions are recorded here.

- Defaults: maximum duration 120 min, minimum battery 20%, turnaround 10 min, no-show 15 min, deposit €10, hub margin A = 0.75. Each is a per-organization rule. Tier (a): Table 3.1, ADR 0010, ADR 0011, Appendix B item 2.
- A department quota is at most the organization's allocated vehicles. Tier (a): BR2.
- Lowering a quota below current use keeps existing bookings and blocks new ones. Tier (a): BR2, UC9, Appendix B item 2.
- A hub's effective capacity is the client's rule capacity, which never exceeds the operator's physical capacity; the sum of effective capacities must be at least the allocated vehicles (blocking); A × sum below the allocated vehicles is a warning only. Tier (a): BR23, ADR 0011, §3.2.4 example (60 vehicles: 80 places OK, 70 warning, 59 refused).
- The operator sets physical capacity; the client sets rule capacity (Figure 3.1a text, BR11, ADR 0011). Tier (a).
- Hub capacity counts only vehicles whose current hub is that hub; vehicles in use or in transit have none. Tier (b): D-05.
- BR23 is also checked on allocation and relocation. Tier (b): D-07 (discarded as a decision, covered by ADR 0011 consequences).

## User scenarios and testing

### User Story 1 — Set a department quota (Priority: P1)

Rui sets how many vehicles each department may hold at the same time, never more than the vehicles allocated to his organization.

**Why this priority:** booking (WW-30) cannot enforce BR2 without a quota; WW-24 reads it.

**Independent test:** with a synthetic organization holding N allocated vehicles, save quota N for a department (accepted) and N+1 (refused with a reason); then lower it below the department's current use and confirm the save succeeds and no booking is changed.

**Acceptance scenarios:**

1. *(Jira AC1)* **Given** an organization with N allocated vehicles and one of its departments, **When** its client manager saves a quota of at most N for that department, **Then** the quota is stored; **and When** they save a quota above N, **Then** it is refused with a reason and the previous quota is unchanged.
2. *(Jira AC5)* **Given** a department whose current simultaneous bookings exceed a new, lower quota, **When** the client manager saves the lower quota, **Then** the quota is saved, every existing booking is kept, and new bookings for that department are blocked until its use drops below the new quota. *(The blocking of new bookings is enforced and verified by WW-30; this story proves that the save is accepted and changes no booking. See traceability.)*

### User Story 2 — Change rule values within their limits (Priority: P1)

Rui changes the maximum duration, minimum battery, turnaround and no-show values for his organization; the deposit amount is also a per-organization value used by WW-87.

**Why this priority:** WW-29, WW-30 and WW-87 read these values instead of hard-coding them.

**Independent test:** a new organization reads the Table 3.1 defaults; a client manager changes a value; the published rules query returns the new value; a value outside its limits is refused.

**Acceptance scenarios:**

1. *(Jira AC2)* **Given** an organization with the default rules (120 min maximum duration, 20% minimum battery, 10 min turnaround, 15 min no-show), **When** its client manager changes a rule to a value within its limits, **Then** the new value is stored and returned by the rules query, and a value outside its limits is refused with a reason `[NEEDS CLARIFICATION: the limits of each parameter have no source; see FR-005 to FR-009]`.
2. *(Jira AC2, second sentence)* **Given** bookings that exist before a rule change, **When** the rule value is changed, **Then** the new value applies only to bookings created after the change and existing bookings keep the values they were created with. *(Snapshot contract in FR-016; enforcement and proof that an existing booking is unaffected belong to WW-30, WW-87.)*

### User Story 3 — Restrict vehicle types per department (Priority: P2)

Rui decides which vehicle types each department may use, for example no cargo bikes for Administration (N9 example).

**Why this priority:** FR-C1 "who may use which vehicles"; BR4 requires an eligible type at use.

**Independent test:** set the allowed types of a department; the eligibility query returns exactly those types; a type not allowed is absent.

**Acceptance scenarios:**

1. *(Jira AC3)* **Given** a vehicle type that is not allowed for a department, **When** a member of that department searches or books, **Then** they never see or get a vehicle of that type. *(This story stores the rule and publishes the eligibility query; WW-29 and WW-30 apply it to search and booking and own the end-to-end proof.)* `[NEEDS CLARIFICATION: what a department with no eligibility entries may use — all types or none; Jira cites "Q10", which does not exist; see FR-012]`

### User Story 4 — Set hub rule capacity (Priority: P2)

Rui sets how many vehicles each of his hubs holds under his rule, within the operator's physical capacity.

**Why this priority:** FR-C1 "vehicles held per hub", BR11, BR23.

**Independent test:** with a hub of physical capacity P in an organization of N allocated vehicles, save rule capacity P (accepted), P+1 (refused), a value that drops the sum of effective capacities below N (refused), and a value that keeps the sum ≥ N but below the 0.75 margin (saved with a warning).

**Acceptance scenarios:**

1. *(Jira AC4, first sentence)* **Given** a hub with physical capacity P, **When** the client manager sets its rule capacity above P, **Then** it is refused and the previous value is unchanged.
2. *(Jira AC4, second sentence)* **Given** an organization with N allocated vehicles, **When** a rule capacity change would make the sum of its hubs' effective capacities lower than N, **Then** it is refused; **and When** the sum stays at least N but A × sum is lower than N (A = 0.75), **Then** it is saved and the response carries a margin warning. (Example §3.2.4: N = 60; 80 places saved without warning, 70 saved with a warning, 59 refused.)

### User Story 5 — Only the organization's client manager changes its rules (Priority: P1)

**Acceptance scenarios:**

1. *(Jira AC6)* **Given** a client manager of organization A, **When** they change the quota, rules, eligibility or hub rule capacity of organization A, **Then** the change is accepted if valid; **and Given** any other caller (an employee, a technician, a fleet manager, an admin, or a client manager of organization B), **When** they try to change organization A's values, **Then** it is refused and nothing changes; a client manager of B receives no data about A (BR17, ADR 0016).

### Edge cases

- Quota exactly equal to the allocated vehicles: accepted; allocated + 1: refused (BR2). Quota of 0 or a negative value: `[NEEDS CLARIFICATION: lower bound of quota; see FR-002]`.
- A department that never had a quota set (new departments created by WW-22, the default department of V8): `[NEEDS CLARIFICATION: quota of a department with none set; see FR-003]`.
- The organization's allocation falls below an existing quota (WW-13 deallocation): the quota is no longer valid under BR2. Not in WW-23's ACs; reported in review-questions RQ-07.
- Lowering a quota below current use is not refused (AC5); the save does not read bookings.
- A quota save concurrent with a booking in the same department: serialized on the department row (ADR 0003), so a booking counts either the old or the new quota, never a mix.
- Rule capacity exactly equal to physical capacity: accepted; physical + 1: refused (AC4). Rule capacity lower than the vehicles currently at the hub: `[NEEDS CLARIFICATION: refuse, or accept and refuse further returns; BR11 says a hub never holds more than its capacity; see FR-014]`.
- Sum of effective capacities exactly equal to allocated vehicles: accepted (with a warning, as 0.75 × N < N). Allocated − 1: refused.
- A hub with no rule capacity set: `[NEEDS CLARIFICATION: is its effective capacity the physical capacity? see FR-013]`.
- The operator lowers physical capacity below an existing rule capacity: WW-105 behaviour; WW-23 never stores a rule above the current physical capacity at save time.
- Turnaround changed between two bookings of the same vehicle: which buffer separates an old booking from a new one is `[NEEDS CLARIFICATION: see FR-016]`.
- A vehicle type unknown to the fleet module in an eligibility request: refused as invalid input.
- Another organization's department or hub id: treated as not found, no data disclosed (BR17, ADR 0016).

## Requirements

### Functional requirements

Quota

- **FR-001** The system MUST let the client manager of an organization set a quota for each of its departments: the maximum number of simultaneous bookings of that department. *(Source: Jira AC1; FR-C2; BR2; UC9; §3.2.3 "Quota is a simultaneous reservation limit".)*
- **FR-002** The system MUST refuse, with a stable reason code, a quota greater than the number of vehicles allocated to the organization, and keep the previous value. Lower bound: `[NEEDS CLARIFICATION: is 0 a valid quota (department cannot book)? No source gives a minimum]`. *(Source: Jira AC1; BR2 "Quota at most the organization's allocated vehicles".)*
- **FR-003** A department without an explicitly set quota MUST behave as `[NEEDS CLARIFICATION: no quota row in Table 3.1; options: quota = allocated vehicles, quota = 0, or "no limit" — see RQ-07]`. *(Source: none; Table 3.1 has no quota row.)*
- **FR-004** Saving a quota below the department's current use MUST be accepted and MUST NOT modify, cancel or re-attribute any booking. *(Source: Jira AC5; BR2; UC9 "Quota below current use blocks new bookings only".)*

Rules of use (per organization)

- **FR-005** Each organization MUST have rule values that start at the approved defaults and that its client manager can change: maximum duration (default 120 min, BR3), minimum battery (20%, BR4), turnaround (10 min, BR22), no-show (15 min, BR21). Defaults come only from the product baseline; no other value is hard-coded. *(Source: Jira AC2; FR-C1; Table 3.1 tier (a); ADR 0010.)*
- **FR-006** The organization's deposit amount (BR12, default €10, "simulated, hold at start") MUST be stored with the rules and published to WW-87. Whether the client manager may change it in this story: `[NEEDS CLARIFICATION: Jira lists it as a per-organization parameter in the Design notes, not in AC2; see RQ-05]`. *(Source: Jira Design; Table 3.1; ADR 0012.)*
- **FR-007** A rule change outside the parameter's limits MUST be refused with a field-level reason and change nothing. The limits are: maximum duration `[NEEDS CLARIFICATION: min and max]`; minimum battery `[NEEDS CLARIFICATION: min and max percent]`; turnaround `[NEEDS CLARIFICATION: min and max minutes]`; no-show `[NEEDS CLARIFICATION: min and max minutes]`; deposit `[NEEDS CLARIFICATION: min and max amount, currency and precision]`. *(Source: Jira AC2 "within their limits"; Table 3.1 has no min/max columns, so no source exists. See RQ-01 to RQ-05.)*
- **FR-008** Whether the other Table 3.1 parameters with "Organisation" scope (booking horizon BR26, overtime grace and rate BR13, overdue factor BR25, hub margin A BR23) are client-editable in this story: `[NEEDS CLARIFICATION: see RQ-09]`. Until decided, this story publishes no value for them and changes none. *(Source: Table 3.1 Scope column; Appendix B item 2; Jira AC2 lists only four.)*
- **FR-009** Each rule change MUST be stored atomically (all submitted values or none). *(Source: engineering consequence of AC2 "refused"; mirrors D-09 tier (b) for bookings. Proposed, pending review.)*

Vehicle-type eligibility

- **FR-010** The client manager MUST be able to set, per department, which vehicle types its members may use. *(Source: Jira AC3; FR-C1 "who may use which vehicles"; N9; BR4 "of an eligible type for the user's department"; Scenario S3.)*
- **FR-011** The vehicle types offered for eligibility MUST be the fleet's vehicle types; an unknown type is refused. *(Source: BR4; code: `fleet/domain/VehicleType.java:3-7`, whose values are marked "PROPOSED … the Product Owner has not confirmed them".)*
- **FR-012** The eligibility of a department with no entries (new department, or all entries removed) MUST be `[NEEDS CLARIFICATION: all types allowed or none allowed; Jira cites "Q10 optional eligibility semantics", which does not exist in Appendix B; see RQ-08]`.

Hub rule capacity

- **FR-013** The client manager MUST be able to set the rule capacity of each hub of the organization; the hub's effective capacity is this rule capacity. A hub without a rule capacity has effective capacity `[NEEDS CLARIFICATION: equal to physical capacity? see RQ-11]`. *(Source: Jira AC4; FR-C1 "vehicles held per hub"; BR11; BR23; ADR 0011; Figure 3.1a text "Hub … with operator-set physical capacity and client-set rule capacity".)*
- **FR-014** A rule capacity above the hub's physical capacity MUST be refused. A rule capacity below the number of vehicles currently at the hub: `[NEEDS CLARIFICATION: see RQ-06]`. A negative value MUST be refused as invalid input; whether 0 is valid: `[NEEDS CLARIFICATION: see RQ-06]`. *(Source: Jira AC4; BR11; ADR 0011.)*
- **FR-015** A rule capacity change MUST be checked with the BR23 check owned by WW-105 (blocking: sum of effective capacities ≥ allocated vehicles; warning: A × sum ≥ allocated vehicles, A = 0.75), atomically against concurrent allocation, relocation and returns as WW-105 decides (F12). A blocking result refuses the change; a warning result saves it and returns the warning. This story MUST NOT reimplement the check. *(Source: Jira AC4 and Design "reuses the BR23 check from WW-105"; BR23; ADR 0011; PR #80 open point 3 (tier c).)*

Rules snapshot for bookings

- **FR-016** The published rules MUST carry a version that changes on every rule change, and a booking MUST keep the rule values it was created with, so that a later change applies only to new bookings. For values used after creation, the snapshot moment is `[NEEDS CLARIFICATION: minimum battery (checked at trip start, WW-87), deposit (held at trip start, WW-87) and no-show (applied at start + no-show) — taken at booking creation or read at trip start? And which turnaround separates an existing booking from a new one after a turnaround change? See RQ-10]`. Storage of the snapshot belongs to WW-30. *(Source: Jira AC2 "New values only apply to new bookings"; ADR 0010.)*

Access and isolation

- **FR-017** Only a client manager of the organization MUST be able to change its quotas, rules, eligibility and hub rule capacities; every other role is refused. *(Source: Jira AC6; FR-C1/C2; ADR 0014 separate roles.)* Who may read them: `[NEEDS CLARIFICATION: client manager only, or also the fleet manager (operator, cross-organization) and employees? see RQ-12]`; module consumers read through `organization.api`.
- **FR-018** Every value is owned by one organization and is never read or written from another organization; another organization's department or hub id answers as not found with no data. Tenant-owned tables have the row-level-security safety net. *(Source: BR17; ADR 0002; ADR 0016 and its WW-25 addendum.)*

Published contracts

- **FR-019** The organization module MUST publish, through `organization.api`, a rules query per organization (maximum duration, minimum battery, turnaround, no-show, deposit amount, version) and a per-department eligibility query, ready for WW-29, WW-30 and WW-87 on the first day of implementation. *(Source: Jira Design; ownership matrix; ADR 0001 modules expose only `api`.)*
- **FR-020** The organization module MUST publish, through `organization.api`, a per-department quota read and a quota lock that WW-30 calls inside its booking transaction to lock the department row before counting (`SELECT … FOR UPDATE`). *(Source: Jira Design; ADR 0003; §3.2.2 example "Booking locks the department row before counting quota".)*

### Key entities

- **Department quota** — a non-negative whole number per department; the lockable row of ADR 0003. Belongs to a department (WW-22) of one organization.
- **Rules of use** — one set per client organization: maximum duration, minimum battery, turnaround, no-show, deposit amount, and a version. Defaults from Table 3.1.
- **Department vehicle-type eligibility** — the set of vehicle types a department may use.
- **Hub rule capacity** — the client's limit for one hub (WW-105 entity), at most its physical capacity; it is the hub's effective capacity.
- **Margin warning** — a non-blocking result of a rule-capacity change (BR23).

### Dependencies

**Provided by this story (producer):**
- `organization.api` rules query per organization and eligibility query per department → WW-29, WW-30, WW-87 (deposit), WW-24. Shape: [contracts/organization-api-rules-and-quota.md](contracts/organization-api-rules-and-quota.md). Proposed, to be published day 1.
- `organization.api` department quota read and lock → WW-30 (lock), WW-24 (read). Same contract file.
- HTTP endpoints for the client manager: [contracts/rules-http-api.md](contracts/rules-http-api.md). Proposed.
- Hub rule capacity values → WW-105's hub query, which reports effective capacity (shape per WW-105 plan).

**Consumed:**
- Hub entity, physical capacity, hub query (effective capacity, current count) and RLS on hubs — WW-105 (per WW-105 plan).
- BR23 aggregate-capacity and margin check and its atomic enforcement (F12) — WW-105 (per WW-105 plan).
- Allocated-vehicle count per organization (BR2 bound) — source decided with WW-105, which needs the same count for BR23 (RQ-14).
- Departments and department membership — WW-22. The default department exists from `V8__default_department.sql`.
- Vehicle types — fleet module (`fleet/domain/VehicleType.java`); access path pending RQ-13.
- Client-manager identity and tenant scope — existing `organization.api.MembershipService`, `TenantContext`, `TenantContextFilter` (WW-25/WW-85).

## Out of scope / owned by other stories

- Enforcing quota, maximum duration, minimum battery, turnaround, no-show and eligibility in search and booking: WW-29, WW-30.
- The concurrent "last quota slot" test: WW-112 (WW-30 AC5).
- Holding and releasing the deposit; no-show release job; trip-start battery check: WW-87.
- Department usage against quota, current and historical: WW-24.
- Creating, renaming and deleting departments; moving employees (BR19): WW-22.
- Hubs, physical capacity, BR23 check, F12 locking: WW-105.
- Organization creation and vehicle allocation: WW-13.
- Overtime, overdue and full-hub allowance values in use: WW-118, WW-88.

## Success criteria

- **SC-001** Every Jira AC of WW-23 maps to at least one proposed test in [traceability.md](traceability.md), and the parts that only WW-29/WW-30/WW-87 can prove are named there.
- **SC-002** For each published value, the boundary pair is verified: quota = allocated accepted / allocated + 1 refused; rule capacity = physical accepted / physical + 1 refused; sum = allocated accepted / allocated − 1 refused; the §3.2.4 example 80 / 70 (warning) / 59 (refused). Parameter boundaries are added once RQ-01 to RQ-05 are decided.
- **SC-003** A new client organization reads exactly the Table 3.1 defaults, and no rule value appears as a literal outside the single defaults source.
- **SC-004** The two-organization test shows that no quota, rule, eligibility or hub rule capacity of organization A can be read or changed by any caller of organization B, including with a forgotten filter (row-level security).
- **SC-005** WW-30 can build and test its booking transaction against the published contract (lock before count) before this story's screens exist.
- **SC-006** A client manager completes each change on the backoffice screen with no axe violations at WCAG 2.2 AA.

## Assumptions

- Vehicle allocation to organizations exists only as `vehicle.organization_id` today (`V1__vehicle.sql`); WW-13 owns its management.
- Department rows exist per organization (`V3__identity.sql:12-17`); every client organization has a default department (`V8__default_department.sql`).
- The estimate suggested in Jira is 8 (not yet agreed); a split is described in plan.md as an option only.
