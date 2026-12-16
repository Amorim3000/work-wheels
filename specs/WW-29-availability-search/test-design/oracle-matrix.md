> Status: Draft / Pending independent QA approval. The oracle matrix remains design input; executed coverage is summarized in [handoff.md](../handoff.md). Xray approvals and import are not claimed. Independent test designer, 2026-12-13; implementation evidence added 2026-12-16.

# WW-29 oracle matrix

Xray keys: no atomic Tests exist for WW-29. The only Test is the umbrella **WW-44** (AT-US09). Every row below uses `TBD-new-split-of-WW-44-<part>`; QA creates the Tests and replaces the placeholder before any import. Existing keys WW-108 to WW-115 belong to WW-30 and are cited only as related oracles.
Levels: U unit, P property (jqwik), I integration (Testcontainers PostgreSQL), C contract/OpenAPI, A API (Cucumber), E E2E (Playwright + axe), Perf (k6, design only).
Times: clock fixed at 2026-12-14T09:00:00Z; "tomorrow" 2026-12-15. Defaults: max duration 120, min battery 20, turnaround 10, horizon 30 days, stale limit L (see README F-09).

| Requirement | AC | Scenario (feature file: title) | Xray Test | Level | Data | Oracle (independent source) | Expected |
|---|---|---|---|---|---|---|---|
| FR-U1, BR4, BR17, UC1 | AC1 | search: only the vehicle that satisfies every condition | TBD-new-split-of-WW-44-AC1 (WW-44 sc.1) | A, I | 7 vehicles at OC (inactive, maintenance, retired, relocating, in use, other type) | Jira AC1; BR4; ADR 0013 | list = {EB-1}, battery 80 |
| BR4, BR17 | AC1 | other hub / unallocated vehicle not listed | same | A | EB at MB; unallocated EB | Jira AC1 ("at that hub", "allocated to my organization") | not listed |
| BR1, BR22 | AC1 | overlap by status (Confirmed, Started listed out; Cancelled, Released, Completed in) | same | A, I | 7 booking rows | BR1 (exclusion over active bookings); lifecycle statuses | not listed for CONFIRMED/STARTED, listed otherwise |
| BR2, S2 | AC1 | quota outline (PO-approved RQ-04) | same | A, I | quota 1, one dept booking 14:00-15:00 | BR2: N accepted, N+1 QUOTA_EXCEEDED; adjacent intervals not simultaneous; turnaround excluded | 14:30 none/QUOTA_EXCEEDED; 13:00 and 15:00 listed; 13:01 none |
| BR2 | AC1 | simultaneity not overlap count (PO-approved RQ-04) | same | P, I | quota 2, back-to-back bookings | BR2 (simultaneous) | listed |
| BR20 | AC1 | ranking | same | U, P | 4 vehicles | BR20 as decided on 2026-12-16 (a gap of 60 minutes puts the battery first) | EB-A, EB-D, EB-C, EB-B (tie-break: WW-30's `VehicleSelector`, lowest identifier then id; not asserted here) |
| BR17, ADR 0010 | AC1 | public view only | same | A, C | one vehicle | ADR 0010; ADR 0016 (no internal ids) | fields identifier, type, battery view |
| BR22 | AC2 | turnaround boundary 10:30/11:00/11:09/11:10/11:11 | TBD-new-split-of-WW-44-AC2 | U, P, A | booking 10:00-11:00 | BR22: end 10:00 allows 10:10, not 10:09 | 11:09 not listed, 11:10 listed |
| BR1, BR22 | AC2 | turnaround before a later booking (40/41/39 min) | same | U, A | booking from 12:00 | BR1: end plus buffer equal to next start accepted, one minute less refused | 40 listed, 41 not |
| BR22 | AC2 | rule change after acceptance (PO-approved RQ-23/XD-09) | same | A | turnaround 10 -> 15 | earlier booking keeps the 10-minute buffer stored at acceptance | 11:10 and 11:14 listed; 11:15 listed |
| BR2, BR22 | AC2 | turnaround does not consume quota | same | A | quota 1 | BR22 "quota excludes buffer" | listed |
| BR4 | AC1 | battery for now 0/19/20/100; future start never filtered | TBD-new-split-of-WW-44-AC1 | U, P, A | outline | BR4: 19 refused, 20 accepted, at booking only for now; ADR 0010 no forecast | now: 19 not listed, 20 listed; future: all listed with their battery |
| BR4 | AC1 | minimum follows the organization rule | same | A | min 30/31/10 | BR4 "per organization" | 30 listed, 31 not |
| BR5, D-02 | AC3 | stale or never-reported -> "battery unknown", no number (PO-approved RQ-02/RQ-22) | TBD-new-split-of-WW-44-AC3 | U, A | reading ages 49/50/51 s, 2 days, none | BR5 "older than limit = unknown"; equal is fresh | 49/50 shows %, 51 etc. unknown |
| BR5 | AC3 | worse of observed and received clocks (@pending_po) | same | U, P | observed vs received | PR #105 (agreed with Nuno) | stale when either is older |
| D-02 | AC3 | now + stale/unknown not listed (PO-approved RQ-03) | same | A | 2 vehicles | D-02 "unknown or stale counts as insufficient" | none listed, no number |
| BR5 | AC3 | telemetry failure | same | I (failure injection) | stub throws | fail closed (no guessed battery) | 500, no partial list |
| UC1, S2 | AC4 | no vehicle: next free start + other hub | TBD-new-split-of-WW-44-AC4 | A, I | 2 EB booked 13-15, MB free | UC1; WW-30 AC7 / Test WW-114 data | 200, NO_VEHICLE_AVAILABLE, next 15:10-16:10 at OC, other hub MB |
| UC1 | AC4 | next free start is earliest passing; gap too short | same | A, P | bookings 14-15, 15:30-16 | UC1 + BR22 + BR3 duration | 16:10-17:10; searching it lists; 16:09 does not |
| UC1 | AC4 | nothing within horizon | same | A | EB booked 30 days | BR26 horizon | empty, no alternatives |
| UC1, BR26 | AC4 | suggestion not beyond horizon (PO-approved RQ-12) | same | A | | BR26 | absent or <= now+30d |
| UC1 | AC4 | other hubs bookable & nearest first (PO-approved RQ-12) | same | A | OC, MB 850 m, AX 3 000 m | UC1 "another hub", nearest first | {MB} |
| BR2 | AC4 | quota cause: no other hub, next start from quota (PO-approved RQ-04) | same | A | quota 1 | S2 | QUOTA_EXCEEDED, no hubs, 15:00 |
| FR-016 (spec) | AC4 | suggestion creates nothing | same | I | row counts | Spec 3.1 (booking = accepted plan) | unchanged |
| BR3 | AC5 | duration 1/119/120/121/0/-30 | TBD-new-split-of-WW-44-AC5 (WW-44 sc.4) | U, P, A | outline | BR3: equal accepted, +1 minute refused | 120 ok, 121 -> 422 durationMinutes |
| ADR 0016 | AC5 | non-integer duration | same | A | 1.5, abc, blank | ADR 0016 field errors | 422 |
| BR26 | AC5 | start boundaries +30d, +30d+1 s, past | same | U, P, A | clock fixed | BR26 | +30d ok; +1 s 422 start |
| BR3, Jira AC5 | AC5 | "end before start" = non-positive duration (@pending_afonso RQ-06) | same | A | -60 | Jira wording | 422 durationMinutes |
| ADR 0016 | AC5 | malformed start, hub, type | same | A | outline | ADR 0016 | 422 on the field |
| ADR 0016 | AC5 | all fields reported together; nothing stored | same | A, I | | ADR 0016 (fields[]) | one 422, four fields, row counts unchanged |
| BR3 | AC5 | maximum follows the organization rule | same | A | 45/46 | BR3 "per organization" | 45 ok, 46 422 |
| XD-14 | AC5/AC6 | order 422 before 404 | same | A | | XD-14 + contract order | 422 |
| BR17, ADR 0002, §5.2 | AC6 | other organization's hub | TBD-new-split-of-WW-44-AC6 (WW-44 sc.5) | A, C, I | North Depot | §5.2 "must not disclose existence"; XD-14 | 404 HUB_NOT_FOUND identical to a random id |
| BR17 | AC6 | same hub name in both orgs (identifiers are unique) | same | I | hub "Central" in both | BR17 | only own data |
| BR17 | AC6 | alternatives leak | same | A | other org hub 100 m away | BR17 | never named or counted |
| BR17 | AC6 | next free start from own bookings only | same | A | | BR17 | 15:10 |
| ADR 0016 | AC6 | organization not a parameter | same | A | extra params | ADR 0016 | extra ignored |
| XD-16 | AC6 | RLS without scope reads zero rows | same | I | non-BYPASSRLS user | XD-16 | 0 rows |
| XD-14 | AC6 | role matrix 401/403 (@pending_po RQ-10) | same | A | 5 callers | XD-14 | 401/403/403/403/200 |
| WW-29 design / §5.1 | n/a | inventory unchanged (golden master) | TBD-new-split-of-WW-44-INVENTORY | A, C | 5 vehicles | baseline main 20e7711 + Jira "don't change" | identical to baseline |
| §3.1, FR-016 | n/a | no-store, no write, repeatable | TBD-new-split-of-WW-44-ADVISORY | A, I | | Spec 3.1 | header; unchanged rows |
| BR1, BR2, BR4, BR20, BR22 | n/a | search-booking agreement (11 rows + quota + order + next free start) | TBD-new-split-of-WW-44-AGREEMENT (related WW-108, WW-111, WW-113, WW-114) | A, P, I | states | Jira AC1 "actually book"; BR rules | search lists >= 1 iff booking accepted (no concurrency) |
| §3.1 | n/a | search advice under concurrency | TBD-new-split-of-WW-44-ADVISORY | I | 2 users | §3.1; BR1 invariant | booking refused or another vehicle; no overlapping bookings committed |
| SLO2, ADR 0017 | n/a | p95 < 300 ms (design only) | TBD-new-split-of-WW-44-PERF | Perf | 60 vehicles, 10 000 bookings, 50 users | Product Specification Table 4.2 SLO2 | see performance-slo2-design.md |
| SLO8 | AC1 | page: search + booking within three screens, axe | TBD-new-split-of-WW-44-E2E | E | | SLO8, ADR 0017 | see README, Playwright section |

## Existing umbrella scenarios and where they went
| WW-44 scenario | Maps to | Note |
|---|---|---|
| 1 valid slot, department, only free vehicles | AC1 | kept |
| 2 adjacent [10:00,11:00) / [11:00,12:00) accepted | AC2 | **outdated**: the 27 Nov note, AC2 and BR22 say 11:00 is not available, 11:10 is |
| 3 overlap [10:30,11:30) excluded | AC1/AC2 | kept |
| 4 invalid start and end rejected | AC5 | kept; "end" becomes duration (F-05) |
| 5 other organization's department id | AC6 | kept; reworded: the hub id, not the department id, is the request parameter |
| none | AC3, AC4 | missing |
