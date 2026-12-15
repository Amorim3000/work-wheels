# Feature Specification: WW-26 — Fleet operator dashboard

**Feature branch:** `WW-26-operator-fleet-dashboard` (from the WW-116 head, because the ticket panel needs its tickets)
**Created:** 2026-12-07 | **Status:** Draft for approval | **Reviewer:** to be named by the owner
**Input:** [WW-26](https://work-wheels-tqs.atlassian.net/browse/WW-26): description and five acceptance criteria pasted by the product owner on 2026-12-07. Requirements: FR-O3 (lifecycle with activation, monitoring only here), FR-O5 (operator dashboard with fleet status and open tickets), gap N6, UC8, UC10, [ADR 0013](../../doc/content/architecture/decisions/0013-vehicle-availability-faults-and-maintenance.md) (active flag independent of state), [ADR 0016](../../doc/content/architecture/decisions/0016-api-conventions-and-tenant-isolation.md), [ADR 0001](../../doc/content/architecture/decisions/0001-modular-monolith.md) (`reporting` reads public module APIs only). Historical input: [US06](../../doc/content/requirements/user-stories/us06.md) (seven criteria; Jira owns the five below). MoSCoW Must, suggested estimate 3 (not agreed). Depends on WW-116 (tickets). Xray: umbrella Test [WW-41](https://work-wheels-tqs.atlassian.net/browse/WW-41), to be split per criterion (task T002).

**Scope.** The Fleet area's Overview shows live counts of the fleet by lifecycle state, by active flag, by type and by client, highlights clients without an available vehicle, and shows a summary of maintenance tickets with a link to the ticket list of WW-116. It replaces the synthetic demonstration panel. **Out of scope:** activation and deactivation (WW-91), allocation of vehicles to clients (US01/US13), KPIs over time (utilization, availability against the SLA, time to repair: N6 KPIs, FR-C4), technical metrics (FR-C5), the client manager's own dashboard (US04), any write operation.

## User scenarios & testing

### US1 — Fleet counts by lifecycle state (P1) — Jira AC1
As a fleet operator, I see how many vehicles are in each lifecycle state, and separately how many are active.

**Independent test:** a fixture with one vehicle in every lifecycle state (AVAILABLE, RESERVED, IN_USE, MAINTENANCE, RETIRED) and both values of the active flag, allocated to a fresh client organization so the counts are exact in a shared database.

1. Given vehicles in every lifecycle state, when the dashboard opens, then each state shows its count, the five counts add up to the total, and each vehicle is counted in exactly one state.
2. Given active and inactive vehicles in the same state, then the active and inactive counts are shown apart from the states (ADR 0013: "active" is a flag, not a state) and add up to the same total.

### US2 — Client and type filters (P1) — Jira AC2
1. Given a client filter, when it is applied, then only vehicles allocated to that client are counted; unallocated vehicles and vehicles of other clients are excluded, and the dashboard says unallocated vehicles are excluded rather than showing 0.
2. Given a type filter, when it is applied, then only vehicles of that type are counted, in every group.
3. Given both filters, then only vehicles matching both are counted.
4. Without a client filter, unallocated vehicles are counted in the totals and shown in their own "Unallocated" row (decision W26-D6).

### US3 — Shortage (P1) — Jira AC3
1. Given a client with no available vehicle (including a client with no vehicle at all), when the dashboard loads, then that client is highlighted as a shortage, with text, not colour alone.
2. Given a client with at least one available vehicle, then it is not highlighted.

### US4 — Ticket panel (P1) — Jira AC4
1. Given unresolved tickets, when the dashboard loads, then a panel shows how many are open (unresolved), how many are unassigned and how many are close to their deadline, using the near-deadline rule of WW-116 (decision W26-D1), and links to the ticket list at `/app/fleet/tickets`.
2. Given the ticket source cannot be read, then the panel says the counts are unavailable and shows no 0 (N6, UC10).

### US5 — Committed state under concurrent changes (P1) — Jira AC5
1. Given vehicles changing state concurrently (blocking tickets moving them to maintenance), when the dashboard is read during and after the changes, then every read counts each vehicle exactly once (the state counts always add up to the number of vehicles), and a read after the changes commit shows the new counts.

### US6 — Access (P1)
1. Given an employee, a technician, a client manager or an administrator, when they read the dashboard endpoints, then the API refuses with 403; the fleet manager gets 200.

## Edge cases
- No vehicles at all: every count is 0 (real zero, the source was read), every client is a shortage.
- A client filter naming an organization that is not a client: 404 `CLIENT_NOT_FOUND`; a malformed id: 422 `VALIDATION_FAILED` with field `clientId`; an unknown type: 422 with field `type`.
- A vehicle allocated to an organization that is not a client (no path creates one today): counted in the totals and in an "Other organizations" count, never under a client and never as unallocated.
- Retired vehicles are counted in `RETIRED` and never as available. A retired vehicle stays allocated to its client, and counts in that client's total, until its physical removal is confirmed; it then leaves the client's total but stays in the global retired count (XD-12, approved by the Product Owner on 2026-12-09, PR #107). No deallocation operation exists yet (WW-91); the aggregation already follows the allocation it is given.
- The ticket count fails while the fleet counts succeed (or the reverse): each panel loads on its own; the failed one says "unavailable".

## Requirements
- **FR-001:** `GET /api/v1/dashboard/fleet` with optional `clientId` and `type` returns: the filter applied, the time of the read, the total, counts for every lifecycle state (all five, zero included, in the fleet's order), active and inactive counts, counts per vehicle type (all types), one row per client organization (total, available, shortage flag), the unallocated count and the other-organizations count (both `null` when a client filter is applied), the number of clients with a shortage, and the client list for the filter.
- **FR-002:** `GET /api/v1/dashboard/tickets` returns the counts open, unassigned and near deadline (decisions W26-D1, W26-D2) and the time of the read.
- **FR-003:** Each vehicle is counted once and one answer is one snapshot of committed rows: all vehicle facts come from one SQL statement, and the client list and the vehicles are read in one read-only REPEATABLE READ transaction (review finding W26-F-12), so a change committed between the two reads is not half visible. Nothing is cached. The ticket panel is a separate answer with its own single read.
- **FR-004:** Only `FLEET_MANAGER` reads the dashboard (W26-D7); routes are in the default-deny table with a HEAD rule. No write path is added.
- **FR-005:** The `reporting` module depends only on `fleet.api`, `maintenance.api` and `organization.api` read interfaces (no `FleetApi` or `MaintenanceApi`, which carry write or system-scope operations); its domain has no Spring, JPA or MQTT; nothing depends on `reporting`. Reads run in the caller's tenant scope (row-level security applies).
- **FR-006:** Errors are Problem Details with a stable `code`.
- **FR-007:** The UI replaces the demonstration panel of the Fleet Overview; it uses `role="status"` while loading and `role="alert"` on failure; a count that could not be read says "Unavailable", never 0; the page passes an axe check (no critical or serious violations) and does not overflow horizontally on a phone (375 px).

**Key entities:** FleetOverview (read model), ShortagePolicy, DashboardFilter, TicketSummary.

## Success criteria
- **SC-001:** Unit tests of the pure read model with a fixture containing every state (names carry FR-O3/FR-O5 and the criterion).
- **SC-002:** Integration tests over HTTP with real PostgreSQL: fixture with every state, two client organizations and unallocated vehicles, filters, shortage, ticket counts, the role matrix, and a concurrency test (US5).
- **SC-003:** Cucumber feature `features/reporting/fleet-dashboard.feature` tagged `@REQ_WW-26`, one scenario group per criterion, each scenario tagged `@TEST_WW-154` to `@TEST_WW-158` (AT-US06-AC1 to AC5; umbrella WW-41) since the atomic Tests exist.
- **SC-004:** ArchUnit rules for `reporting` pass; `make verify` exits 0.
- **SC-005:** Playwright: dashboard visible to the fleet manager, filters, shortage, ticket panel link, unavailable states, axe scan, phone width; endpoints in the authorization matrix.

## Decisions
Chosen by the agent on 2026-12-07 under the owner's instruction "pick what you find most fit, but make it easy to change later". None is confirmed by the Product Owner. Each lives in one property or one named function.

| Id | Decision | Why | Where to change it | Pinned by |
|---|---|---|---|---|
| W26-D1 | "Close to their deadline" uses WW-116's time threshold, not a second one (time left at most `near-deadline-fraction` of the current priority's SLA window, overdue included), but the panel counts **every unresolved ticket** (Open, Assigned, In progress) within it; the list still highlights only unassigned ones (WW-116 US3). **Decided by the Product Owner on 2026-12-10 (PR #107)**, replacing "exactly the highlighted rows" | Assigned or in-progress tickets about to breach their SLA are at risk too; the dashboard counts risk, the list asks for an assignment | Property `work-wheels.maintenance.near-deadline-fraction` (default 0.25, WW-116 D1); the time rule is `TicketService.isWithinDeadlineThreshold`, used by the list (with "unassigned") and by the summary | `TicketSummaryTest` (`maintenance` tests), `DashboardApiIT`, feature AC4 |
| W26-D2 | Panel counts: **open** = every unresolved ticket (Open, Assigned, In progress); **unassigned** = status Open; **near deadline** = W26-D1 | "Open tickets" in WW-116's list means unresolved | `TicketService.summary()` | `TicketSummaryTest`, `DashboardApiIT` |
| W26-D3 | Shortage = a client whose available count is at most a threshold, default 0 ("no available vehicle") | Story text; the threshold allows "1 or fewer" later without code; the answer carries `shortageThreshold` so the screen words it from the data | Property `work-wheels.reporting.shortage-threshold` (default 0); rule `ShortagePolicy.isShortage` | `ShortagePolicyTest`, `FleetOverviewTest`, `DashboardApiIT` |
| W26-D4 | "Available" for the shortage = state `AVAILABLE`, whatever the active flag. **Decided by the Product Owner on 2026-12-09 (PR #107):** a shortage means operational fleet availability, not booking eligibility, and the dashboard does not duplicate Booking's rules (battery, reservations, quotas, eligibility, activation) | PO decision. The `available-requires-active` setting was removed on 2026-12-10 | Rule `ShortagePolicy.countsAsAvailable` | `ShortagePolicyTest`, `FleetOverviewTest`, `FleetDashboardServiceTest` |
| W26-D5 | All five lifecycle states are always listed (zero included); active and inactive are a separate pair; there is no "inactive" state | ADR 0013 and Jira AC1 | `FleetOverview.of` | `FleetOverviewTest`, feature AC1 |
| W26-D6 | Without a client filter, unallocated vehicles count in the totals and get their own row (never a shortage); with a client filter they are excluded and reported as "excluded", not 0 | Jira AC2 and N6 ("unavailable, never 0") | `FleetOverview.of` | `FleetOverviewTest`, `DashboardApiIT`, feature AC2 |
| W26-D7 | Fleet manager only (GET and HEAD); other roles get 403 | Like the ticket routes; the client manager's view is US04/N6 | `SecurityConfiguration.routes()` (two lines) | `DashboardApiIT`, e2e matrix |
| W26-D8 | `/api/v1/demo/fleet` is kept unchanged but no longer shown | Existing tests use it as a role probe (`SecurityApiTest`, `invitations.spec.ts`, `authorization.spec.ts`); deleting it is a separate clean-up | Delete `DemoDashboardController.fleet`, its route and the test rows | none (unchanged) |
| W26-D9 | The ticket panel is fleet-wide and ignores the client and type filters, labelled as such. **Decided by the Product Owner on 2026-12-09 (PR #107)** for now; later the organization and type filters should carry over from the ticket summary to its ticket list (follow-up, not this story) | The link goes to the unfiltered ticket list; equal numbers on both sides | `FleetDashboardService.tickets()` | e2e, feature AC4 |
| W26-D10 | Two endpoints (`/dashboard/fleet`, `/dashboard/tickets`) loaded separately | One failing source shows "unavailable" without hiding the other | `FleetDashboard` in `Dashboard.tsx` | e2e unavailable tests |
| W26-D11 | Filter errors: unknown type 422 (`type`), malformed client id 422 (`clientId`), a well-formed id that is not a client 404 `CLIENT_NOT_FOUND` | Convention of `VehicleController` and `TicketController` | `FleetDashboardService.overview`, `DashboardExceptionHandler` | `DashboardApiIT` |
| W26-D12 | No cache: every request reads committed rows; the UI shows the time of the read and a Refresh button | Jira AC5; fleet size (about 100 vehicles) does not need a cache | `FleetDashboardService`, `ReportingConfiguration` (the snapshot transaction) | `DashboardConcurrencyIT`, `DashboardSnapshotIT`, `FleetDashboardServiceTest` |

## Assumptions
- The Jira role "fleet operator" is `FLEET_MANAGER` in code (persona Inês Duarte).
- Lifecycle states are those of `fleet.domain.VehicleState`; transitions other than "to maintenance" (WW-91, bookings) do not exist yet, so tests put vehicles in a state by writing the row through the repository, as WW-116 does.
- SLO5 (dashboard p95 under 800 ms at 25 users) is not measured by this story.
