> Status: **Draft / Pending independent approval.** Designed only, not executed. Xray keys: only the existing umbrella **WW-46**; `TBD-new-split-of-WW-46-n` are proposed splits (README table), not Jira keys.

# WW-31 — Oracle matrix

Levels: U unit/domain, P property (jqwik), I integration (Testcontainers PostgreSQL), C contract/API (REST), E2E, S stateful/model-based. Oracle source: PS = Product Specification (live document, baseline 27 Nov 2026), J = Jira WW-31, X = Xray WW-46 text, D = decision records D-xx in PR #80 (recorded, unmerged), C = public contract in `contracts/` (Proposed), XD = proposal. "Pend" = tagged `@pending_po` / `@pending_afonso`.

| Req | AC | Scenario (feature, short) | Xray | Level | Data | Oracle (independent source) | Expected result |
| --- | --- | --- | --- | --- | --- | --- | --- |
| FR-U5, BR9, UC5 | AC1 | cancel future booking releases vehicle and quota | WW-46 sc1 → split 1 | I, C | Sales quota 1 of 1, one vehicle, booking 12-15 14:00+60 | J AC1; PS BR9 | 200 CANCELLED; usage 0; colleague books same slot; no charge |
| BR9, BR21 | AC1 | cancelled booking readable with `cancelledAt` | split 1 | C | clock 09:30 | J AC1 (free, record kept) | CANCELLED, original interval, `cancelledAt`=09:30 |
| BR22, BR1 | AC1 | buffer of cancelled booking no longer blocks | split 1 | I | one vehicle, 14:00-15:00 cancelled | PS BR22 (buffer belongs to a live booking) | other booking 13:00+70 and 14:30+30 accepted |
| BR2 | AC1 | cancelling one booking releases only that one | split 1 | I | quota 2, two bookings | PS BR2 | usage 2 → 1 |
| BR9, J AC1 | AC1 | cancel ahead (30 d, 1 h, 1 min) | split 1 | C | 3 rows | J AC1 "before the start" | 200 CANCELLED |
| Q1 | AC1 | cancel at start instant / open window | split 1 | C | start 14:00, now 14:00 or 08:55 | J AC1 vs BR9 gap | 200 CANCELLED; vehicle and quota release once (Q1) |
| ADR 0013 | AC1 | cancel with vehicle in maintenance | split 1 | I | vehicle in maintenance | PS BR9 (cancel never refused for vehicle state) — spec FR-016 | 200; vehicle stays in maintenance |
| X sc1 "capacity" | AC1 | hub vehicle count unchanged | split 1 | I | hub with 3 vehicles | PS (booking holds no hub place) | Pend: count unchanged |
| D-09, J AC2 | AC2 | valid change of start/duration/both | WW-46 sc2 → split 2 | I, C | 4 rows | J AC2 | 200; same id/owner/dept; usage only on new interval |
| D-09 | AC2 | only the named field changes | split 2 | C | | J AC2 | other field kept |
| BR22 | AC2 | own old buffer ignored | split 2 | I | 14:10 within old 15:10 | PS BR1 (one *other* active booking) | 200 |
| BR19 | AC2 | department fixed at acceptance | split 2 | I | owner moved to Ops | PS BR19 | counted in Sales |
| BR1 | AC2 | cancelled booking of another does not block | split 2 | I | | PS BR1 ("active booking") | 200 |
| BR1, BR22 | AC2 | overlap + 10-minute buffer ±1 min (10:09 refused, 10:10 accepted) | WW-46 sc3 → split 3 | I, P | other ends 10:00 | PS BR22 + example "10:00→10:10 not 10:09" | 409 OVERLAP / 200 (Q18 approved; QA review pending) |
| BR1, BR22 | AC2 | buffer before a following booking (11:50 ok, 11:51 refused) | split 3 | I | next starts 12:00 | PS BR22 symmetric | 200 / 409 |
| D-09, SC-002 | AC2 | refusal leaves every column and `version` | split 3 | I | snapshot | J AC2 "unchanged"; D-09 | identical |
| BR2 | AC2 | quota simultaneity boundary (adjacent ok, overlap refused) | split 4 | I, P | quota 2 | PS BR2 "adjacent not simultaneous", "N accepted, N+1 QUOTA_EXCEEDED" | 409 QUOTA_EXCEEDED / 200 |
| BR2, BR22 | AC2 | buffer not counted for quota | split 4 | I | quota 1 | PS BR22 "quota excludes buffer" | 200 |
| BR2 | AC2 | extending into full slot | split 4 | I | | PS BR2 | 409; duration kept |
| BR2 | AC2 | lowered quota keeps booking, blocks move | split 4 | I | 2→1 | PS BR2 "lowering preserves accepted, blocks new" | stays CONFIRMED; move 409 |
| Q6 | AC2 | shortening above lowered quota | split 4 | I | | none (BR2 silent) | 200 for contained interval, other checks still apply (Q6) |
| BR3 | AC2 | max duration equal / +1 / 1 | WW-46 sc3 → split 5 | U, P, C | limit 120 | PS BR3 "equal accepted, +1 MAX_DURATION" | 200 / MAX_DURATION |
| BR3, D-09 | AC2 | start moved plus over-long duration | split 5 | C | | D-09 atomic | refused, no partial |
| BR26 | AC2 | horizon equal / +1 s | split 6 | U, C | 2027-01-13T09:00Z | PS BR26 | 200 / refused (422 per C, F-9) |
| FR-U5 | AC2 | invalid requests (empty, 0, negative, past, unparsable, no offset, "now") | split 6 | C | 8 rows | J AC2 ("valid new start or duration"), C | 422 VALIDATION_FAILED, unchanged |
| FR-006 | AC2 | start equal to now | split 6 | C | | C (engineering) | Pend: 422 |
| offsets | AC2 | `+02:00` keeps instant | split 6 | C | | C | same instant |
| security | AC2 | non-changeable fields in body | split 6 | C | | J "start or duration" only | unchanged |
| BR20, D-17 | AC2 | swap to equivalent vehicle | split 3 | I | 2 vehicles | PS BR20 "may be swapped until trip starts" | Pend: 200 + warning; old vehicle freed |
| BR20 | AC2 | no swap when current vehicle free | split 3 | I | | PS BR20 | same vehicle |
| BR20, BR1 | AC2 | no vehicle fits | split 3 | I | | PS BR1 | 409; old held |
| ADR 0003/0016 | AC2 | swap never crosses org, hub, type | split 3 | I | | PS (fleet isolation) | 409 |
| J AC2/AC3 | AC2 | CANCELLED/RELEASED/window-open cannot be changed | split 3 | I | | J "future booking"; BR21 | 409; not resurrected |
| idempotency | AC2 | same change twice, stale version | split 2 | C | | C (Proposed) | Pend |
| XD-09, Q5 | AC2 | max duration lowered; historical type deny-list case out of MVP | splits 5, 3 | I | | XD-09 | current admission, precise snapshot mapping Q12; deny-list excluded |
| BR26 (2nd) | — | extension of trip in progress | split 7 | — | 4 rows | PS BR26 text only | Out of MVP, not executable (Q2) |
| BR9 | AC3 | cancel with trip IN_PROGRESS/OVERDUE | WW-46 sc4 → split 8 | I, C | | J AC3; PS BR9 | 409 BOOKING_IN_PROGRESS; "end the trip"; tripId; nothing changed |
| BR9 | AC3 | refused cancel leaves no side effect | split 8 | I | deposit hold | J AC3 | hold untouched |
| BR9 | AC3 | change of in-progress booking | split 8 | I | | J "future booking" | 409 |
| BR21 | AC3 | cancel after RELEASED | split 8 | I | | PS BR21 (no fee) | 409 BOOKING_RELEASED |
| Q13 | AC3 | cancel after trip ended | split 8 | I | | none | Pend: 409, nothing changed |
| FR-U5 | AC4 | colleague change/cancel denied | WW-46 sc5 → split 9 | I, C | | J AC4 | 4xx, no data, unchanged |
| Q7, XD-14 | AC4 | 404 indistinguishable from unknown id | split 9 | C | | XD-14, ADR 0016, Q7 | 404, indistinguishable from unknown id |
| ADR 0016, ADR 0003 | AC4 | other organization | split 9 | I, C | | J AC4; tenant isolation | equals unknown id; Org-B untouched |
| ADR 0014 | AC4 | non-employee roles | split 9 | C | 5 roles | C (spec) | 403 |
| ADR 0014 | AC4 | unauthenticated | split 9 | C | | RFC 9457/ADR 0016 | 401 |
| WW-86, XD-17 | AC4 | deactivated account | split 9 | I | | D-10 | Pend |
| XD-15d | AC4 | role removed, token valid | split 9 | I | | XD-15d | Pend |
| J AC4 | AC4 | owner never from request | split 9 | C | | J AC4 | denied |
| J AC5 | AC5 | second cancel returns first answer | WW-46 sc6 → split 10 | I, C | | J AC5 | 200 same body; no release |
| BR2 | AC5 | usage never below zero | split 10 | I, P | | PS BR2 | usage ≥ 0, equal expected |
| J AC5 | AC5 | lost response retry | split 10 | C | | J AC5 | single release |
| P-4 | AC5 | one DEPOSIT_RELEASE | split 10 | I | | D (P-4) | Pend |
| J AC4+AC5 | AC5 | replay by another user | split 10 | C | | J AC4 | denial, not 200 |
| J AC5, SC-001 | AC5 | 50 simultaneous cancels | split 10 | I | | J AC5 | one transition |
| BR1, BR2, D-09 | AC1/2 | concurrency pairs (cancel/create, change/create ×2, change/quota, change/cancel, two changes, swap) | split 11 | I | 100 repeats | PS BR1 and BR2 "concurrent requests cannot violate" | invariants on committed data |
| BR9, BR21 | AC3/1 | cancel vs start; cancel vs no-show | split 12 | I | | PS BR21; WW-87 AC (start vs release) | one winner |
| BR21 | AC1/2 | no-show after cancel; deadline moves with start | split 12 | I | | PS BR21 | per table |
| P-4 | AC1 | pending hold, late confirmation, no hold, provider down | split 13 | I | | D (P-4, ADR 0020) | Pend |
| D-10 | AC1/5/3 | deactivation cancels, repeat 0, active trip skipped/refused, only own, rollback | split 14 | I | | D (D-10) | per scenarios |
| XD-15b/c | AC1/3 | open-window cancel, role removal | split 14 | I | | XD-15b/c, Q3/Q4 | cancel on actual role-change commit; offer scheduling if active trip |
