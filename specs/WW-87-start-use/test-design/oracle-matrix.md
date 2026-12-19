> Status: **Draft / Pending independent approval.** Independent test design, 2026-12-13. Designed, not executed, not approved. QA must approve these oracles first (QA Manual §2.3, D16).

# WW-87 — Oracle matrix

Columns: requirement | AC | scenarios (ids in `features/WW-87-start-use.feature`) | Xray | level | data | oracle source (independent of the implementation) | expected result.

Xray: `WW-94` is the only existing Test key (umbrella, 6 items for 8 ACs). No key is invented. `TBD-new-split-of-WW-94` is followed by the proposed atomic Test: `-AC1` … `-AC7`, `-AC8a` (refusal), `-AC8b` (timeout), `-AC8c` (reconciliation), `-X` (cross-cutting races, restart, SLO7, isolation). Level: U unit/property, I integration with real PostgreSQL (Testcontainers), C contract, A API (Cucumber), E E2E (Playwright + axe), P perf/SLO protocol, T opt-in test mode.
Layer: B behaviour (provider-neutral), S HTTP stub, T Stripe test mode, E acceptance evidence.
`PD` = provider-dependent: verify in test mode. `PO` = oracle pending Product Owner. `Af` = pending Afonso (engineering).

## 1. Business rules and requirements

| Requirement | AC | Scenarios | Xray (existing / proposed) | Level | Layer | Data (concrete) | Oracle source | Expected result |
|---|---|---|---|---|---|---|---|---|
| FR-U3 start of a booked use | AC1 | A1.01, A1.05, A1.06 | WW-94 item 1 / `-AC1` | A | B | booking 14:00–16:00, vehicle 80%, clock 14:00 | Jira AC1; D-16 | 201; trip active; booking `STARTED`; vehicle `IN_USE`, no current hub |
| BR12 deposit held at start, not before | AC1 | A1.01, A1.03, A1.04 | WW-94 item 1 / `-AC1` | I, A | B, S | held provider answer | BR12; D-16; ADR 0020 | no active trip, vehicle `RESERVED/AVAILABLE`, hub unchanged until the hold is recorded accepted |
| BR14 intent recorded before the provider call | AC1 | A1.02 | `-AC1` | I | S | stub records ledger state at each request | BR14; D-08 | every provider request for the trip finds a committed ledger entry |
| BR12 amount €10 (per-organisation) | AC1 | A1.01, A1.10, A8b.03 | `-AC1` | A, U | B, S | deposit 10.00 EUR, then changed to 25.00 | BR12; WW-23 default; Q-23/F-19 | ledger and provider show 10.00 EUR, unchanged by later edits or retries |
| BR21 window half-open | AC1, AC6 | A1.06, A6.01, A6.03 | `-AC1`, `-AC6` | U, A | B | 13:59:59 / 14:00:00 / 14:14:59 / 14:15:00 | Jira AC6; BR21; XD-09; Q-23/TD-16 | no new start accepted at stored deadline `min(start + noShow, end)`; pre-deadline in-flight request retains 45-second grace |
| XD-09 short booking | AC1, AC6 | A1.07 | `-AC1` | A | B | booking 14:00–14:10, start 14:12 | XD-09 (proposal) | **PO**: refused after end |
| BR19 / BR15 department attribution | AC1 | A1.09 | `-AC1` | I | B | marta moved to Oncology | BR19; XD-08 (PO) | ledger entry attributed to the booking's department |
| AC role check | AC1 | A1.11, A1.12 | `-AC1` | A | B | 4 other roles; unauthenticated | ADR 0016; XD-14 | 403 `ACCESS_DENIED`; 401; no side effect |
| one active trip per person | AC1 | A1.13 | `-AC1` | A | B | marta already in a trip | none in sources | **PO** (F-13); invariant: funds held = active trips |
| BR4 battery 19/20 | AC2 | A2.01, A2.03 | WW-94 item 2 / `-AC2` | U, A | B | 0, 19, 20, 21, 100 | BR4; Jira AC2 | 19 refused (no alternative): `VEHICLE_UNAVAILABLE`, 0 ledger, 0 provider requests; 20 accepted |
| BR5 / D-02 / P-3 stale and unknown | AC2 | A2.02, A2.06 | WW-94 item 2 / `-AC2` | U, A | B | none, 299 s, 300 s, 301 s, 3600 s with limit 300 s | BR5; D-02 | none, 301 s, 3600 s insufficient; 299 s fine; 300 s **PO** |
| BR20 / D-17 substitution | AC2 | A2.04, A2.06, A2.07, A2.09, A4.09 | `-AC2` | A | B | spare vehicle 60% at same hub/type | BR20; D-17 via XD-11 | swap, `vehicleSwapped` true; old vehicle at hub and not reserved; one ledger entry; hub −1 |
| BR20 ranking | AC2 | A2.05 | `-AC2` | A | B | spares 45% and 90% | BR20; Q-23/F-09 | WW-30 shared selector: slack first below 60 min; battery then actual slack at/above 60 min; deterministic ties |
| ineligible equivalents | AC2 | A2.06 (14 defects) | `-AC2` | A | B | other hub/type/org, inactive, maintenance, retired, in use, in transit, 19%, no/stale telemetry, overlapping, buffer (department row removed, Q-13) | D-17; BR22; D-05 | never swapped in; refusal; no ledger; no provider request |
| "not returned yet" | AC2 | A2.08, X.03 | `-AC2` | A | B | `IN_USE` by `rui`, in transit, other hub, maintenance | D-05 (current hub) | refused / swapped; vehicle unchanged |
| refusal leaves no trace | AC2 | A2.01, A2.06, A2.08, A2.10 | `-AC2` | A | B | — | Jira AC2 "no deposit is held" | 0 ledger rows, 0 provider requests, booking `CONFIRMED` |
| last spare vehicle | AC2 | A2.10 | `-X` | I | B | 2 bookings, 1 spare, barrier | BR20; invariants | exactly one swap; other `VEHICLE_UNAVAILABLE`; 1 hold total |
| vehicle changes during start | AC2 | A2.12, A2.13, X.01, X.04, X.07 | `-X` | I | B, S | blocking ticket / battery drop / deactivation / reassignment during provider call | BR18; BR4; D-05; Q-23/F-10 | battery/freshness checked immediately before hold; a drop during payment alone is not refusal; hard safety/authorization/lifecycle checks remain mandatory at activation |
| BR8 immediate use | AC3 | A3.01, A3.02 | `-AC3` (none in WW-94) | A | B | 30 min, now 14:00 | BR8; Jira AC3 | booking 14:00–14:30 `STARTED`; trip active; 1 hold |
| BR8 duration limits | AC3 | A3.02 | `-AC3` | U, A | B | 1, 120, 121, 0, −5 | BR8; WW-30 codes | 121 `MAX_DURATION`; 0/−5 `VALIDATION_FAILED`; nothing persisted |
| battery for "now" | AC3 | A3.03 | `-AC3` | A | B | 19, 20, missing, 301 s | BR4 | as AC2; no booking created on refusal |
| turnaround and overlap | AC3 | A3.04 | `-AC3` | A | B | next booking at 14:39 / 14:40, use ends 14:30, buffer 10 | BR22 | 14:39 refused, 14:40 accepted |
| quota | AC3 | A3.05 | `-AC3` | A | B | quota 3, 3 overlapping | BR2 | `QUOTA_EXCEEDED`; nothing persisted |
| immediate use validation | AC3 | A3.06 | `-AC3` | A | B | unknown hub, other-org hub, bad type, no key, bad key | XD-14; contract | 404 `HUB_NOT_FOUND` / 422; no side effect |
| immediate use idempotency | AC3, AC4 | A3.07, A3.08, A3.09, A3.10 | `-AC3` | A, I | B | same key repeated, different body, two users, 20 parallel | Jira AC4; contract | same booking and trip; 409 `IDEMPOTENCY_KEY_REUSED` (contract); independent per user; 1 hold |
| immediate use refused | AC3, AC8 | A3.11, A3.12 | `-AC3` | A | B | provider refuses | D-03 literal | D-03 (supersedes Q-06): booking kept; retry with same key; released at limit |
| D-08 / AC4 double tap | AC4 | A4.01, A4.01b, A4.02, A4.03, A4.04, A4.08, A4.09 | WW-94 item 6 / `-AC4` | I, A | B, S | 2, 20, 100 parallel; restart | D-08; BR14; SLO7 | all 2xx or `PAYMENT_PENDING`, same trip id; 1 trip, 1 ledger entry, 1 PaymentIntent |
| retry after lost response | AC4, AC8b | A4.05 | `-AC4` | I | S | provider executes then drops | D-03; D-08 | one trip, one hold |
| start after the trip ended | AC4 | A4.06 | `-AC4` | A | B | trip `COMPLETED` | none (F-14) | **PO**: 4xx; nothing new created |
| refusal then success | AC4, AC8a | A4.07, A8a.04 | `-AC4`, `-AC8a` | A | B | first refused, second accepted | D-03 ("booking kept") | 201; total active holds 1 (attempt identity not asserted, F-12) |
| BR19 / AC5 ownership | AC5 | A5.01, A5.02, A5.03, A5.05 | `-AC5` (none in WW-94) | A | B | owner vs colleague vs other org | Jira AC5; XD-14; XD-16 | 404 identical to unknown id; nothing changed, no data leaked; 404 vs 403 **PO** (Q-15) |
| deactivated owner | AC5 | A5.04 | `-AC5` | A | B | account deactivated | D-10 | 403 `ACCESS_DENIED` (spec; 409 `ACCOUNT_DEACTIVATED` only in the A8c.08 race) |
| BR21 release | AC6 | A6.01, A6.02, A6.03, A6.04, A6.05, A6.06, A6.07 | `-AC6` (none in WW-94) | I, A | B | 14:14:59 / 14:15:00; limits 10, 30; DST 2027-03-28 | BR21; Jira AC6 | released; vehicle `AVAILABLE`; quota freed; no fee; idempotent; per-organisation; elapsed duration |
| start vs release | AC6 | A6.08, A6.08b, A6.09 | `-AC6`, `-X` | I | B, S | 200 repetitions, barrier | Jira AC6 ("can't both happen") | trip active xor `RELEASED`; never an active hold on `RELEASED`; which wins is not fixed (F-11) |
| release voids hold | AC6, AC8c | A6.10 | `-AC6`, `-AC8c` | I | B, S | hold absent / PENDING not received / PENDING held / accepted / refused | P-4 | 0 funds held; void executed 0 or 1 times as the table says; entry final |
| FR-O3 Reserved at window | AC7 | A7.01–A7.10 | `-AC7` (none in WW-94) | I, A | B | 13:59:59 / 14:00:00 / 14:00:30; maintenance, in use, in transit, inactive | FR-O3; Appendix B 8; Jira AC7 | `RESERVED` within one tick; idempotent; re-reserved after maintenance; never `RESERVED` under a blocking condition; late return **PO** (F-15) |
| D-03 refusal | AC8a | A8a.01–A8a.07 | WW-94 item 3 / `-AC8a` | A | B, S | decline, insufficient funds, authentication required | D-03 | 409 `PAYMENT_REFUSED`; no trip; booking `CONFIRMED` to 14:15; 0 funds held; response without provider data; the status code 409 vs 402 **PO** (Q-20) |
| D-03 timeout | AC8b | A8b.01–A8b.09 | WW-94 item 4 / `-AC8b` | I | S | F1..F8 faults | D-03; D-08 | `PAYMENT_PENDING`; no trip; entry `PENDING`; retry resolves; one hold; same operation key on every request of the operation |
| P-4 reconciliation | AC8c | A8c.01–A8c.08 | WW-94 item 5 / `-AC8c` | I | B, S | cancellation, no-show, deactivation × pending/accepted/refused/not received | P-4 | 0 funds held; ≤ 1 void executed; no creation; entry final; idempotent; survives faults and key expiry |
| FR-P1 fail closed | AC8b | A8b.07, A8b.07b, T.07 | `-AC8b` | I | B, T | missing / non-test / empty key (fake) | ADR 0019 (recorded, not merged) | missing/empty: 503 `PAYMENT_NOT_CONFIGURED`; non-test key: application does not start (A8b.07b); no trip; key never in output |
| D-05 hub capacity | AC1, AC2 | X.08, X.09, X.10, A1.01 | `-X` | I | B | hub 10 of 10 | D-05; BR11 | −1 once on success; unchanged on any failure; swap frees the used vehicle's place |
| restart | AC4, AC8 | A4.08, R.01–R.05 | `-X` | I | S | 4–5 stop points × 2 continuations | D-03; P-4; SLO7 | no stuck entry; no duplicate; no trip without hold |
| SLO7 | AC4, AC8 | L.02, L.03, L.04 | `-X` | P | S | 100 faults + 100 retries, seed 87100 | SLO7; P-5 | 0 duplicates; harness validity; negative control detects duplicates |
| ledger invariants | AC4, AC8 | L.01 | `-X` | I | B | generated sequences | BR14; D-08 | INV-1..INV-11 |
| tenant isolation | AC5 | I.01–I.05, A7.09, A6.06 | `-X` | I | B | Org-A / Org-B, non-privileged DB role | XD-16; ADR 0016 | no cross-tenant read, write or start; RLS forced; jobs bound |
| privacy | — | I.04 | `-X` | I | S | provider request log | data minimisation (project rule) | no employee data in provider payload |
| a11y / E2E | AC1, AC4, AC8 | E.01, E.02 | `-X` | E | E | six screen states | QA Manual (axe, keyboard) | 0 serious/critical axe violations; keyboard operable; one trip on double click; **no UI contract in the spec** (F-16) |
| Stripe test mode | AC1, AC4, AC8 | T.01–T.07 | `-X` | T | T | test keys only, never run now | provider documentation (verify) | PD: verify in test mode |

## 2. Umbrella WW-94 mapping

| WW-94 item | Covered by | Gap |
|---|---|---|
| 1 accepted hold before activation | `-AC1` (A1.01–A1.04) | none |
| 2 battery / unknown / stale / equivalent | `-AC2` (A2.01–A2.14) | none |
| 3 refused hold | `-AC8a` | none |
| 4 timeout | `-AC8b` | none |
| 5 pending reconciliation | `-AC8c` | wording "query the provider with the same key" is a mechanism; the oracle here is the outcome (F-02) |
| 6 idempotency | `-AC4` | none |
| (not in WW-94) AC3 immediate use | `-AC3` | **new Test** |
| (not in WW-94) AC5 not someone else's | `-AC5` | **new Test** |
| (not in WW-94) AC6 no-show and race | `-AC6` | **new Test** |
| (not in WW-94) AC7 Reserved at window | `-AC7` | **new Test** |
| (not in WW-94) restart, SLO7, isolation, races | `-X` | **new Test(s)** |
