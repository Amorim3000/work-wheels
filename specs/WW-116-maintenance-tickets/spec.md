# Feature Specification: WW-116 — Open and assign maintenance tickets

**Feature branch:** `WW-116-Open-and-assign-maintenance-tickets`
**Created:** 2026-12-06 | **Status:** Draft for approval | **Reviewer:** Nuno Costa
**Input:** [WW-116](https://work-wheels-tqs.atlassian.net/browse/WW-116): description, acceptance criteria and *Implementation details* (pasted by the owner on 2026-12-06). Requirements: FR-O4, FR-O5 (open tickets), BR6, BR16, BR17, BR18, UC7, UC8, gap N7, scenarios S4 and S5, MoSCoW Must (guidelines §4.1), suggested estimate 5 (not yet agreed; stays in Jira under label `estimate-suggested`). [Product baseline](../../doc/content/requirements/product-baseline.md); Product Specification §3.2.5 Table 3.5, §3.3.3 (Open → Assigned → InProgress → Resolved) and Table 3.8 (Google Doc, cited from the Jira text); [ADR 0013](../../doc/content/architecture/decisions/0013-vehicle-availability-faults-and-maintenance.md), [ADR 0016](../../doc/content/architecture/decisions/0016-api-conventions-and-tenant-isolation.md), [ADR 0002](../../doc/content/architecture/decisions/0002-multi-tenancy.md); WW-107 decisions D-04 and D-12 ([product-decisions-i4](https://github.com/Amorim3000/work-wheels/blob/origin/WW-107-open-product-decisions-for-i-4/doc/content/requirements/product-decisions-i4.md), unmerged). Xray: umbrella Test [WW-120](https://work-wheels-tqs.atlassian.net/browse/WW-120) (AT-US24, manual type); Jira asks to add a case for the ticket list and to **split it per criterion before implementation** (task T002).

**Scope.** Operators open maintenance tickets for vehicles with a kind, priority, blocking flag and an SLA deadline, and assign them to a technician; a blocking ticket takes the vehicle out of service. **Out of scope:** tickets from telemetry (WW-28) or user reports (WW-32), the technician's own list and work (WW-34, WW-35), the fleet dashboard ticket panel (WW-26). **Blocks:** WW-34, WW-118, WW-26, WW-28, WW-32, WW-35.

## User scenarios & testing

### US1 — Open a ticket (P1)
As a fleet operator, I open a maintenance ticket for a vehicle and know its deadline.

**Independent test:** API and UI as a fleet manager against seeded vehicles, with a fixed `Clock` in unit tests.

1. Given a fleet manager and an existing vehicle, when they open a ticket with kind (repair, relocation or recovery), priority P1–P3, blocking flag, fault category and description, then the ticket is created `OPEN` with deadline = creation time + SLA (P1 4 h, P2 24 h, P3 72 h).
2. Given a blocking ticket on an available vehicle, when it is created, then the vehicle is in `MAINTENANCE` and is not offered.
3. Given a cosmetic (non-blocking) ticket, when it is created, then the vehicle's state is unchanged and it stays available.
4. Given an unresolved ticket for the same vehicle and fault category, when a second request is made, then the existing ticket is returned and no second ticket exists, including under concurrent requests.

### US2 — Assign a ticket (P1)
As a fleet operator, I assign an open ticket to a technician so the work is planned.

1. Given an `OPEN` ticket and a technician of the operator organization, when the operator assigns it, then it becomes `ASSIGNED` with that technician recorded and it is returned as that technician's (query for WW-34 exists in the data, not in this story's UI).
2. Given a retried or concurrent identical assignment, then the result is the same ticket and state with no duplicate history.
3. Given a subject that is not a technician, when assigned, then the request is refused and the ticket is unchanged.

### US3 — Operator ticket list (P1)
As a fleet operator, I see open tickets with priority, deadline and time left, and unassigned tickets close to their deadline stand out.

1. Given tickets in several states, when the operator lists them, then open (unresolved) tickets are shown with priority, deadline and time left computed from the server `Clock`, ordered by priority then deadline then id.
2. Given an unassigned ticket whose time left is at or below the near-deadline threshold, then it is flagged in the list. The threshold is one configuration value (decision D1) read in one place, so it can be changed without touching code.
3. This story owns the operator ticket list, shown in the Maintenance section of the Fleet area (`/app/fleet/tickets`, reached from a section navigation); WW-26 only shows a summary panel on the dashboard that links to it.

### US4 — Access and isolation (P1)
1. Given an employee or a technician, when they open or assign a ticket, then the API refuses (403) and nothing changes.
2. Given tickets of vehicles of another organization, when a caller scoped to one organization reads tickets, then those tickets are not returned (404 for a direct read, absent from lists). Operator roles cross organizations (BR17).

## Edge cases
- Vehicle does not exist → 404. Vehicle retired → refused. **[OPEN DECISION D4]**
- Blocking ticket on a vehicle that is `IN_USE` (decision D2, following WW-107 D-04): the ticket is created and stays blocking, the trip is **not** interrupted and the vehicle state is unchanged until the trip ends; `MaintenanceApi.hasUnresolvedBlockingTicket(vehicleId)` lets the trip-end story (WW-88) move the vehicle to `MAINTENANCE` after the return. On `AVAILABLE` or `RESERVED` the vehicle goes to `MAINTENANCE` at once.
- Vehicle without an organization (unallocated): ticket has no organization and is visible only to operator roles.
- The vehicle update fails while a ticket is opened: nothing is stored (ticket and block are one transaction, decision E6 of the [WW-153 register](https://github.com/Amorim3000/work-wheels/blob/WW-153-consolidated-review-decisions/doc/content/requirements/review-decisions-i4.md#engineering-decisions-taken-by-francisco-correia-2026-12-11), 2026-12-11), and a retry opens the ticket and blocks the vehicle.
- The vehicle changes organization while a ticket is opened: the open reads the vehicle after taking the vehicle's maintenance lock, which WW-13 also takes before allocating (decisions E1, E3), so the ticket carries the organization the vehicle has at commit.
- Optimistic-lock conflict on assignment → 409 with the stored version. Exception: a repeat of an assignment that already took effect (same technician, ticket still `ASSIGNED`) is a retry, not a conflict, and is answered 200 with the ticket unchanged and no second history entry, even with the stale version (commit `4907cbe`; `TicketApiIT.aRetriedAssignmentIsIdempotentAndAStaleVersionToSomeoneElseIsAConflict`). Noted after the exploratory session EXP-I5-MAINT-01 (Q-01, 2026-12-17).
- Invalid kind/priority/missing description → 422 `VALIDATION_FAILED` with field errors (convention of `VehicleController`).
- Clock: all deadlines and "time left" use the injected `Clock`; no `Instant.now()` in domain code.

## Requirements

- **FR-001:** A ticket has id, vehicle, organization (copied from the vehicle, nullable), kind (`REPAIR`, `RELOCATION`, `RECOVERY`), priority (`P1`–`P3`), blocking flag, fault category, description, status, assignee subject, created-at, deadline, created-by and version. Statuses `OPEN`, `ASSIGNED`, `IN_PROGRESS`, `RESOLVED` exist in the model; this story reaches only `OPEN` and `ASSIGNED` (FR-O4, BR16).
- **FR-002:** Deadline = creation time + SLA of the priority. Default hours P1 4, P2 24, P3 72, from configuration (a client contract term per BR16; no per-organization store exists, see po-divergences row 4).
- **FR-003:** At most one unresolved ticket per vehicle and fault category, enforced by a database partial unique index; a second request returns the existing ticket (BR6).
- **FR-004:** A blocking ticket puts the vehicle in `MAINTENANCE` through `fleet.api` (BR18 is honoured by WW-35 when leaving maintenance); a non-blocking ticket never changes vehicle state.
- **FR-005:** Only `FLEET_MANAGER` opens, assigns and lists tickets in this story. `EMPLOYEE`, `TECHNICIAN`, `CLIENT_MANAGER` and `ADMIN` receive 403. New routes are added to the default-deny table (`SecurityConfiguration.routes()`).
- **FR-006:** Tenant safety net: the ticket table has row-level security (ENABLE and FORCE, policy like `vehicle`) and a two-organization test; cross-organization reads return 404 (BR17, ADR 0016).
- **FR-007:** Assignment accepts only a subject with a `TECHNICIAN` membership **in the operator organization** (`MembershipService.findOperatorMembersByRole`, the same query as the picker; a technician of a client organization is refused with `NOT_A_TECHNICIAN`), takes the ticket `version`, and is idempotent.
- **FR-008:** The operator list returns time left and a near-deadline flag computed server-side; the UI shows them in the Fleet area (no new nav link).
- **FR-009:** Errors use Problem Details with stable codes; no domain class depends on Spring, JPA or MQTT; other modules use only `maintenance.api`. The module may depend only on the `api` packages of `fleet`, `booking`, `organization` and `telemetry` (the fault catalogue, FR-010; Specification Table 4.4 plus `telemetry.api`), and on the shared `iam.Identity` and `api.Problems` like the other controllers.
- **FR-010:** Fault categories are those of `telemetry.domain.FaultCatalog` (approved by the Product Owner on 2026-11-27, documented in `doc/content/architecture/telemetry-contract.md`); they are exposed through `telemetry.api` and **not duplicated**. Unknown codes block (D-12, fail-safe). A relocation or recovery ticket uses its kind as category.
- **FR-011:** The ticket-list page passes an axe accessibility check in Playwright (no critical or serious violations).

**Key entities:** Ticket; SlaPolicy (priority → duration); TicketKind; TicketStatus; fault category.

## Success criteria
- **SC-001:** Unit tests with a fixed `Clock` show the deadline for P1/P2/P3 and the boundary of the near-deadline flag; test names carry BR6/BR16 ids. FR-001/002.
- **SC-002:** Integration and Cucumber tests show US1–US4 end to end over HTTP, including the duplicate request, the concurrent duplicate (single row), the vehicle state effect (blocking vs cosmetic) and the role matrix. FR-003–005.
- **SC-003:** A two-organization test shows a ticket of another organization is invisible and a direct read returns 404, with the application connecting as the non-owner role. FR-006.
- **SC-004:** ArchUnit rules for the new module pass; `make verify` passes at the PR head. FR-009.
- **SC-005:** Playwright: a fleet manager opens and assigns a ticket in the UI; employee and technician cannot reach the actions; the new endpoints are in the authorization matrix. FR-005/008.

## Decisions
Recorded by the owner on 2026-12-06. D1 (25%) was confirmed by the owner. D8 was approved by the Product Owner on 2026-12-07, and D2, D8, F-23, the SLA scope and the ticket's organization were decided by the Product Owner on 2026-12-09 (Afonso Amorim, PR #84). None of these is a setting: each is fixed behaviour pinned by `TicketDecisionsTest`.
- **D1 (decided, confirmed by the owner on 2026-12-06):** "Close to their deadline" = remaining time ≤ 25% of the SLA window, as one configuration property (`work-wheels.maintenance.near-deadline-fraction`, default 0.25) used by one function. Changing it is a config change only.
- **D2 (decided by the Product Owner on 2026-12-09):** follow WW-107 D-04: a blocking ticket on an in-use vehicle does not interrupt the trip; the block is applied after the return (see edge cases).
- **D3 (decided):** categories come from `FaultCatalog` (see FR-010); documented in `telemetry-contract.md`, authority is the Product Specification.
- **D4 (decided):** a ticket on a `RETIRED` vehicle is refused with 409.
- **D5 (decided):** re-assigning an `ASSIGNED` ticket to another technician is allowed while the ticket is not `IN_PROGRESS`.
- **D6 (decided):** a duplicate request returns the existing ticket with 200 (the creating request returns 201). The response carries `outcome`: `CREATED`, `EXISTING` or `ESCALATED`.
- **D8 (approved by the PO on 2026-12-07; first chosen by the agent on the owner's instruction "pick whatever you see most fit", 2026-12-06):** a repeated request that is stricter than the existing ticket **raises** it instead of being ignored: the priority becomes the more urgent of the two, and the ticket becomes blocking if the request is blocking. Nothing is ever lowered. A raised priority gets the new priority's window counted from the moment of the request, but the deadline never moves later, and the near-deadline highlight is measured against the window of the current priority. Status, assignee and version history are kept, and a newly blocking ticket takes an available or reserved vehicle out of service (D2 still protects a vehicle in use). Reason: the rejected alternative (ignore) can leave a vehicle rentable although someone just reported it as blocking. Approved by the Product Owner on 2026-12-07 and confirmed as the only behaviour on 2026-12-09 (no alternative is configurable).
- **F-23 (decided by the Product Owner on 2026-12-07 and 2026-12-09):** the operator chooses blocking or non-blocking. The category only sets the initial value of the Blocking checkbox in the form; the backend never derives or enforces the flag from the category.
- **SLA scope (decided by the Product Owner on 2026-12-09):** the SLA hours are global defaults per priority (BR16: P1 4 h, P2 24 h, P3 72 h) for the MVP. SLAs per organization or per contract (ADR 0013 calls them a contract term) are out of scope for now.
- **Ticket organization (decided by the Product Owner on 2026-12-09):** `maintenance_ticket.organization_id` records the organization the vehicle belonged to when the ticket was opened. It is historical and does not follow the vehicle. A vehicle with an unresolved ticket must not be transferred to another organization; WW-116 has no allocation operation, so the check belongs to WW-13 (and any later allocation change), which can ask `MaintenanceApi`.
- **D7 (partly resolved 2026-12-06, owner action):** Xray. The umbrella Test WW-120 (manual) had to be split per criterion. The owner imported the atomic Tests; the agent drafted their text and never creates or edits Tests. As read by the owner from Jira, AT-US24-AC1 to AC6 are **WW-139 to WW-144** and the scenarios carry those `@TEST_<key>` tags. The manual UI Test AT-US24-UI is **WW-145** (reported in the PR #84 review, 2026-12-08). Still open: the first import left a duplicate set (WW-133 to WW-138, titled "WW-116 ACn"), which the owner deletes. WW-120 stays as the umbrella until the owner decides.

## Assumptions
- Seeded fleet manager `ines.duarte` and technician `carlos.mendes` exist for demos; the operator organization is "Work Wheels".
- The Jira role named "operator" is the `FLEET_MANAGER` role in code (`organization/api/Role.java`).
