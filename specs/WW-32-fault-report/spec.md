# Feature Specification: WW-32 — Report a vehicle fault

**Feature branch:** `WW-32-fault-report` (stacked on `WW-28-telemetry-faults`, PR #119, for the shared priority rule W28-D1)
**Created:** 2026-12-13 | **Status:** Draft for approval, first slice implemented | **Owner:** Nuno Costa
**Input:** [WW-32](https://work-wheels-tqs.atlassian.net/browse/WW-32) (Jira text read on 2026-12-13, six criteria; it differs from the seven of [US12](../../doc/content/requirements/user-stories/us12.md), and Jira is followed), [product baseline](../../doc/content/requirements/product-baseline.md) FR-U7, FR-O4, BR6, BR7, BR18, BR20; WW-107 decision D-04 (fault during a trip); WW-116 (tickets, decision E6); W28-D1 (priority by category). Xray: one Test per criterion since 2026-12-13 (T002): AC1 = [WW-47](https://work-wheels-tqs.atlassian.net/browse/WW-47) (the former umbrella Test), AC2 to AC6 = [WW-173](https://work-wheels-tqs.atlassian.net/browse/WW-173) to [WW-177](https://work-wheels-tqs.atlassian.net/browse/WW-177) (AC4 = WW-175 has no scenario yet). Scenarios: `app/backend/src/test/resources/features/maintenance/fault-report.feature`.

**Second slice (T009, 2026-12-18).** With bookings (WW-30) and their reassignment (WW-91) on `main`, a blocking fault now also moves the vehicle's future bookings (AC2) and an owner whose booking cannot move is told in the app (AC4); see FR-005 below.

**Scope of the first slice.** An employee reports a fault on a vehicle of their organization from "My mobility"; the report becomes a maintenance ticket through the same opening rules as an operator's or telemetry's ticket, and a blocking fault takes the vehicle out of service. **Not in this slice** (each needs bookings, which do not exist yet): moving the vehicle's future bookings (second half of AC2, WW-91 and WW-30) and telling a booking's owner when no equivalent vehicle exists (AC4). The trip "ending normally at a hub" in AC3 is WW-88.

**Contradiction recorded on 2026-12-18.** The Jira text read today has seven criteria: since the D-04/R-4 decision (WW-107, PR #80), a recovery criterion sits between AC3 and AC4. When the vehicle cannot reach a hub safely, overtime stops once the fault is reported **and** the vehicle has stayed at the same GPS position for at least one minute; the deposit is released at operator closure; future bookings are reassigned as soon as the fault is known. This spec still follows the six criteria of 2026-12-13, and its AC numbers are those six. Only the last clause (immediate reassignment) is covered, by FR-005. Overtime and the deposit need trips (WW-87/WW-88) and overtime (WW-118); the stationary proof is WW-28. **Owner:** the Product Owner (Afonso) confirms the criterion and its Xray Test. This spec is updated before that part is implemented; nothing else is paused.

## Acceptance criteria and status

| Criterion (Jira) | This slice | Evidence |
|---|---|---|
| AC1 — reporting a fault on a vehicle I can access creates a ticket and shows me its reference | **done** | `FaultReportApiIT.ac1…`, `FaultReportServiceTest.ac1…`, feature `@AC1`, e2e `fault-report.spec.ts` AC1 |
| AC2 — a blocking category makes the vehicle unavailable and moves its future bookings; a cosmetic one only opens a ticket | **done** (booking move since T009) | `FaultReportApiIT.ac2…`, `FaultReportServiceTest.ac2…`, `FaultReportBookingMoveIT.ac2…`, feature `@AC2` |
| AC3 — a blocking fault during an active trip: the trip remains active; the vehicle enters maintenance after it (D-04) | **done for this story's part**: ticket opened, vehicle left `IN_USE`; the return and the move to maintenance at trip end are WW-88 | `FaultReportApiIT.ac3…`, `FaultReportServiceTest.ac3…`, feature `@AC3` |
| AC4 — no equivalent vehicle for an affected booking: its owner is told in the app | **done** (T009): the booking stays and carries the `VEHICLE_WITHDRAWN` warning, shown on the bookings page | `FaultReportBookingMoveIT.ac4…`, feature `@AC4` |
| AC5 — reporting the same unresolved fault again doesn't open a second ticket | **done** | `FaultReportApiIT.ac5…`, `FaultReportServiceTest.ac5…`, feature `@AC5`, e2e AC5 |
| AC6 — vehicles of another organization can't be reported | **done** | `FaultReportApiIT.ac6…`, `FaultReportServiceTest.ac6…`, feature `@AC6`, e2e AC6 |

## Requirements (second slice, T009)

- **FR-005:** when a blocking fault takes a vehicle out of service (it was not `IN_USE`), fleet tells booking after the commit (`VehicleWithdrawn`, reason `BLOCKED`), the same signal as a deactivation (WW-91). Booking then moves each confirmed future booking of that vehicle to an equivalent vehicle (same hub and type, eligible under the booking rules) right away, on one background thread: the reporting request (or the MQTT thread) never waits for it nor holds a second database connection, and simultaneous faults share one run. A booking without an equivalent vehicle stays confirmed on its vehicle, and its owner sees the derived `VEHICLE_WITHDRAWN` warning in "My bookings" (WW-30, XD-11). If the immediate move fails, the periodic sweep (`work-wheels.booking.reassignment-sweep-ms`, 60 s) retries it from the stored vehicle state. A cosmetic fault, a repeated report of an open fault, and a fault during a trip (AC3, the vehicle stays `IN_USE`) send nothing.

## Requirements (first slice)

- **FR-001:** `POST /api/v1/fault-reports` with `vehicleIdentifier`, `faultCategory` and an optional `note` (at most 1000 characters). 201 with a new ticket; 200 when the same fault (vehicle and category) already has an unresolved ticket (BR6). The answer carries the ticket id (the reference), the vehicle identifier, the category, whether it blocks, the ticket status, when it was reported and `outcome` (`CREATED`, `EXISTING`, `ESCALATED`). Priority, deadline and assignee are operator information and are not returned.
- **FR-002:** The report opens the ticket through `TicketService.open` (E6: lock, read the vehicle, store or reuse the ticket and block the vehicle in one transaction): kind `REPAIR`, the chosen category, blocking from the fault catalogue (`FaultCategories`), priority from W28-D1 (`FaultPriority`, shared with telemetry), created by the employee, description "Reported by an employee: <note>".
- **FR-003:** A blocking fault takes an `AVAILABLE` vehicle to `MAINTENANCE`; a vehicle `IN_USE` stays in use (D-04); a cosmetic fault leaves the state alone.
- **FR-004:** Only the employee's own organization's vehicles can be reported. A vehicle of another organization, an unallocated one and an unknown identifier all answer the same 404 `VEHICLE_NOT_FOUND`, so the route discloses nothing. Two layers: `FaultReportService` compares the vehicle's organization with the caller's scope, and the locked read inside the open runs under the caller's row-level security.
- **FR-005:** `GET /api/v1/fault-reports/categories` lists the catalogue categories with their severity, so the screen offers what the backend accepts.
- **FR-006:** "My mobility" (`/app/employee`) has a "Report a fault" form: vehicle identifier, what is wrong, optional note. Choosing a fault says whether the vehicle will be taken out of service. The confirmation shows the ticket reference and the vehicle; a repeat says the fault is already being handled.

## Decisions

- **W32-D1 (owner's proposal of 2026-12-13, accepted by the Product Owner on PR #128, 2026-12-14):** only the `EMPLOYEE` role reports through this route (the story's persona). Fleet managers already open tickets in the maintenance section; client managers are not given the route until the PO says so.
- **W32-D2 (owner's proposal of 2026-12-13, accepted by the Product Owner on PR #128, 2026-12-14):** the employee picks from the fault catalogue, including `UNKNOWN`, shown as "Something else", which blocks (fail-safe, as D-12 for telemetry). Severity and priority are not the employee's choice.
- **W32-D3 (owner's proposal of 2026-12-13, accepted by the Product Owner on PR #128, 2026-12-14):** the vehicle is identified by the code printed on it (its identifier), not chosen from a list, because employees have no vehicle list yet (bookings, WW-30). The reference shown is the ticket id.
- **W28-D1** (priority by category) is reused unchanged; accepted by the Product Owner on PR #119 (2026-12-14).

## Edge cases

- Same vehicle, different category: a different fault, so a second ticket (BR6 is per vehicle and category).
- A repeat after the first ticket was resolved opens a new ticket.
- A retired vehicle: 409 `VEHICLE_RETIRED`, as for an operator's ticket.
- An employee with no organization or more than one (no tenant scope): nothing can be reported (404).
