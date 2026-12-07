# Feature Specification: WW-34 — Technician ticket list

**Feature branch:** `WW-34-Technician-ticket-list` (stacked on `WW-116-Open-and-assign-maintenance-tickets`; WW-34 depends on WW-116)
**Created:** 2026-12-07 | **Status:** Draft for approval | **Reviewer:** Nuno Costa
**Input:** [WW-34](https://work-wheels-tqs.atlassian.net/browse/WW-34) as pasted by the owner on 2026-12-07; [US14](../../doc/content/requirements/user-stories/us14.md); product specification §3.3.3 and the product baseline (FR-O4, FR-O6; BR5, BR16, BR17; UC7; N7; scenario S5).

**Scope.** A technician sees the maintenance tickets assigned to them, most urgent first, with the vehicle, its location (hub) and its fault, can group them by hub, and opens a ticket to see the vehicle, location, faults, battery with its freshness, priority and SLA deadline. **Out of scope:** status changes and history (WW-35), assignment (WW-116), maps or coordinates (telemetry carries a hub, not coordinates), offline use (D-11).

## User scenarios & testing

### US1 — My tickets, most urgent first (P1)
1. Given a signed-in technician, when they open their ticket list, then only the unresolved tickets assigned to them are shown (never another technician's, never unassigned ones).
2. Given several assigned tickets, then they are ordered by priority (P1 first), then deadline (earliest first), then creation time, then id, so the order is the same on every call whatever the storage order.
3. Given tickets whose vehicles are at different hubs, when the technician groups by hub, then each ticket is listed under the hub of its vehicle's latest telemetry; a vehicle that never reported is listed under "Unknown location".
4. Given no assigned ticket, then the list says so; given a failed load, then it says so (not an empty list).

### US2 — Ticket detail (P1)
1. Given an assigned ticket, when the technician opens it, then they see the vehicle identifier, the location (hub), the fault (ticket category and description, plus the fault codes the vehicle reports with their category and whether they block), the battery percentage with the time of the reading and how old it is, the priority and the SLA deadline with the time left.
2. Given a reading older than the staleness limit (BR5), then the battery is marked **stale** with its last-update time and is never presented as a fresh value; given no telemetry at all, then battery and location are shown as unknown.

### US3 — Access (P1)
1. Given a technician, when they request a ticket assigned to someone else, an unassigned ticket, or an id that does not exist, then the API answers the same 404 `TICKET_NOT_FOUND` and reveals nothing.
2. Only the `TECHNICIAN` role may use the technician routes; every other role receives 403 and no token 401.

## Requirements
- **FR-001:** `GET /api/v1/technician/tickets` returns the caller's unresolved assigned tickets in the order of US1.2, each with id, vehicle identifier, hub (nullable), kind, priority, blocking flag, fault category, status, deadline and time left (server `Clock`).
- **FR-002:** `GET /api/v1/technician/tickets/{id}` returns the detail of US2; battery has percentage, `observedAt`, `ageSeconds` and `stale`; faults come from the telemetry catalogue (`telemetry.api.FaultCategories`).
- **FR-003:** The technician is identified by the token subject, never by a request parameter, so a technician cannot name someone else.
- **FR-004:** Routes are added to the default-deny table, `TECHNICIAN` only. No new primary navigation link: the list replaces the demonstration panel in the technician area.
- **FR-005:** Errors use Problem Details with stable codes; domain classes have no Spring or JPA; `maintenance` uses only the `api` packages of other modules (`fleet`, `telemetry`).
- **FR-006:** The UI is usable on a phone-sized viewport (no horizontal scrolling of the page, touch-sized controls) and passes an axe scan.

## Decisions (agent choices, to be confirmed by the Product Owner; none is an approval)
- **W34-D1 Location is the hub of the latest telemetry** (`hub_id` of `vehicle_telemetry_state`). The vehicle has no other location today (WW-107 D-05 `currentHub` is not merged). A vehicle that never reported has an unknown location.
- **W34-D2 Another technician's ticket is a 404, not a 403** (US14 AC6 "the API refuses access"): the same answer as for an unknown id, in line with the 404 for cross-organization reads (BR17), so a technician cannot learn which ids exist.
- **W34-D3 Tie-break** (US14 AC5): priority, deadline, creation time, id.
- **W34-D4 Staleness (BR5), pending Product Owner:** the baseline says an old reading "is shown as unknown", while US14 AC7 asks for a flag; the agent chose to keep the last value and flag it with its age (a technician can use "31%, last reading 12 min ago"), so this is not yet confirmed as compliant. It is a setting: `work-wheels.maintenance.stale-reading` = `SHOW_FLAGGED` (default) or `UNKNOWN` (battery and location shown as unknown when stale); see [open product decisions as settings](../../doc/content/development/product-decisions.md). The limit is a technical parameter, default five publish intervals; the simulator publishes every 10 s, so the default is `PT50S` (`work-wheels.maintenance.telemetry-stale-after`). A reading is stale when it is **older** than the limit. A stale battery is still shown (technicians want the last known value) but flagged and labelled with its age.
- **W34-D7 Stale location (BR5, US14 AC7):** the hub comes from the same reading as the battery, so it is as old as that reading. The API returns `locationStale` and `locationAgeSeconds` next to `hub`; the screen shows a stale hub only as "Last seen at <hub>, <age>" and, when grouping, lists such tickets under the unknown location. The age is the worse of the device's `observedAt` and the server's `receivedAt`, so a device clock that runs fast cannot make an old reading look fresh. Fault codes shown in the detail are those of the latest reading and are shown with the battery's age.
- **W34-D5 Which tickets:** unresolved tickets in status `ASSIGNED` or `IN_PROGRESS` (an `OPEN` ticket has no assignee). Resolved tickets are not listed.
- **W34-D6 Grouping** is a presentation choice made in the browser from the `hub` of each ticket; the server order is kept inside each group, and groups are ordered by their most urgent ticket.

## Success criteria
- **SC-001:** unit tests show the order and its determinism (shuffled storage order, ties), own-tickets-only, and the freshness boundary; test names carry BR5/BR16/BR17.
- **SC-002:** integration tests show the role matrix, that technician A cannot read technician B's ticket (404, same body as an unknown id) and the detail content with seeded telemetry.
- **SC-003:** Gherkin scenarios carry `@REQ_WW-34` and one `@TEST_` each (the atomic Tests AT-US14-AC1 to AC5 are WW-146 to WW-150; the umbrella WW-49 stays linked to the story); Playwright on a phone viewport with axe.

## Edge cases
- Telemetry arrives for the vehicle while the detail is open: the screen shows what it loaded; reopening reloads (no push).
- A ticket is reassigned while listed: the next list call no longer contains it and a direct read answers 404.
- The vehicle row is missing (should not happen): the identifier is `null` and the list still renders.
