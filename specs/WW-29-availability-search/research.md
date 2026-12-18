> Status: Draft / Pending independent approval. Approver: none.

# Research: WW-29 alternatives considered

## R1 — The route measured by SLO2

**Facts (verified at `origin/main` 20e7711).**

| Source | What it says |
|---|---|
| Product Specification Table 4.2 (SLO2), `doc/content/requirements/product-baseline.md:85`, archived `product-specification.md:264` | SLO2: p95 of `GET /api/v1/vehicles (hub, type, start, duration)` below 300 ms; 50 users, 60 vehicles, 10,000 bookings |
| archived `product-specification.md:347` | planned route table: `/api/v1/vehicles (filters: hub, type, start, duration)` for "Inventory, availability, lifecycle, latest state" |
| Live Specification §5.1 | the route table was replaced by resource families; the inventory interface "must not be confused with availability search"; availability by hub, type and slot "is a distinct behaviour"; exact routes are owned by generated OpenAPI and contract tests |
| ADR 0017 | SLO2 is "search and availability", below 300 ms; no route named |
| `doc/content/qa/slo-and-load.md:22` | SLO2 on `GET /api/v1/vehicles (slot filter)` |
| `app/load/k6-booking-flow.js:23,63,79` | calls `GET /api/v1/vehicles?hub&type&start&duration` with employee tokens, expects a JSON array, default type `e-bike` |
| Code: `VehicleController.java:57-62`; `SecurityConfiguration.java:126-129` | `GET /api/v1/vehicles` has no query parameters (ignored), lists every vehicle in scope, roles `FLEET_MANAGER` and `CLIENT_MANAGER` only |
| Jira WW-29 | do not change the inventory endpoint; confirm the final route in the plan and keep SLO2 attached to it |

**Divergences.** (1) The Table 4.2 text, the baseline, `slo-and-load.md` and the k6 script name a route whose current meaning is inventory. (2) The live §5.1 says availability is distinct and routes are owned by OpenAPI, which supports a separate route. (3) The k6 script cannot work as written: employees get 403 on that route, and a client-manager token would get a 200 with the whole inventory, which the script's `Array.isArray` check would accept as "found vehicles" (a false pass of the search probe).

| Option | For | Against |
|---|---|---|
| A. New `GET /api/v1/availability` (**recommended**) | inventory semantics, roles and tests untouched; EMPLOYEE access; response can carry reason and alternatives; follows §5.1 | SLO2 wording, baseline, `slo-and-load.md` and k6 change; PO approval for the SLO text |
| B. Add the four filters to `GET /api/v1/vehicles` | SLO2 text stays as is | changes what an existing route means depending on parameters, silently (forbidden by Jira); roles must open to EMPLOYEE, exposing fleet inventory fields; two response shapes on one route; inventory consumers (dashboards) risk regressions |
| C. `GET /api/v1/hubs/{hubId}/availability` | hub 404 is natural | hub is already a query input of the booking; breaks symmetry with `POST /bookings` body names; no other benefit |
| D. `POST /api/v1/availability/search` | long parameter lists | a read should be a safe, cacheable-by-nobody `GET`; harder for k6 and logs |

**Who must approve.** The route is an engineering decision recorded in the OpenAPI contract (spec §5.1), proposed by the story developer (Afonso) and reviewed by Francisco. The SLO2 wording is part of the PO-agreed SLO table (ADR 0017, agreed 2026-11-25): changing the route named in it needs the **Product Owner**, and the Google Doc and `product-baseline.md` must follow (the Doc owner). The target (300 ms) does not change, so this is a re-attachment, not a relaxation (QA Manual: recalibration is a human review). QA owns the k6 script and `slo-and-load.md` (WW-84, Francisco). Tracked as RQ-01 and RQ-13.

## R2 — Where the "unknown battery" decision sits

| Option | Result |
|---|---|
| A. Flag only: `batteryUnknown`, no number, reading time (**recommended**) | meets AC3 and BR5 ("never a fresh value"), keeps P-3's "no history, no detail" |
| B. Flag plus the last value and its age | PR #105 says the last value stays visible for diagnosis; for an employee choosing a vehicle it invites reading a stale number; larger than P-3 allows |
| C. No flag in I4 (follow P-3 literally) | AC3 would be dropped from WW-29 and moved to WW-27 |

For `start = now` unknown or stale is not listed (D-02, BR4), so the flag appears on future starts only. Alternative for `now`: list the vehicle flagged and let the trip start swap it. Rejected: the booking itself would refuse an immediate use that start would refuse, so search and booking would disagree (spec US3.3, RQ-03).

## R3 — Quota in the search

Option A (**recommended**): decide quota once per search, department-level, with the same predicate as booking; if blocked, list nothing and say why. Option B: ignore quota in search and let booking refuse with `QUOTA_EXCEEDED`; simpler and cheaper but lists vehicles the user cannot book, against AC1. Option C: list vehicles and add a warning; confusing. The department quota read exists without a lock (`DepartmentQuotaQuery.quotaOf`); the maximum-simultaneity count is the only new SQL and is shared.

## R4 — Candidates for a future start

A: vehicles at the hub now (**recommended**; D-05 gives no hub to a vehicle in a trip). B: predict returns from planned ends of running trips. Rejected: BR4 and ADR 0010 rule out forecasting; a late return would break the promise (BR20 handles it by swapping at start). C: allocation "home hub". There is no such concept in the model.

## R5 — Alternatives algorithm

Next free start by **gap openings** (bookings' `blocked_until` and the department's quota ends), tested with the full rules, bounded to 20 probes: deterministic, matches the example 14:00 request to 15:10 in Test WW-114, and avoids stepping minute by minute (a 30-day scan at one-minute steps is 43,200 evaluations). Rejected: fixed 15-minute steps (misses 15:10 and wastes probes). Other hubs: evaluate the same interval, nearest first, because suggesting a hub at a different time would confuse the user (the time change is the first alternative).

## R6 — Eligible types for the form

The page needs the vehicle type catalogue and no employee-readable rules route exists (rule and quota routes are `CLIENT_MANAGER` only). Options: a tiny `options` read (**recommended**); hard-coded catalogue in the frontend (a renamed type would break it); inferring from empty results (bad experience). Open as RQ-11.

## R7 — Ranking and listing a vehicle the user does not choose

BR20 and ADR 0010 say the system assigns the vehicle. The list is still required by Jira AC1 ("with their battery level"). The list is informational and ordered so that the first entry is the likely assignment; the booking request carries no vehicle. A list of identifiers also lets the user see that capacity exists.

## R8 — Consistency with the booking-time check

The search may be wrong a moment later. Options: hold a soft reservation (rejected: adds a state with no official source; BR21/no-show and quota interplay); return a token that the booking presents (rejected: complexity, and the booking must still re-check); accept advice (**chosen**) plus the agreement property tested with WW-30.
