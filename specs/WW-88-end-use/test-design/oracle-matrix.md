> Status: Draft / Pending independent approval. Designed only. Xray: only WW-95 exists (umbrella); `TBD-new` = proposed split of WW-95, no key invented. Levels: U unit/domain, P property (jqwik), I integration (Testcontainers PostgreSQL), C contract/ArchUnit, A API (Cucumber), E E2E (Playwright+axe).

# WW-88 — Oracle matrix

Oracle sources: JIRA = WW-88 text; PS = Product Specification (live copy 2026-12-13); DD = decisions of PR #80 and PR #102; ADR = architecture decision. "Hold" = the oracle holds for any correct implementation. "Spec" = taken from this story's spec/contracts only (needs approval).

| Requirement | AC | Scenario (feature, short name) | Xray | Level | Data | Oracle | Expected |
| --- | --- | --- | --- | --- | --- | --- | --- |
| FR-U4, BR10, BR12, Table 3.8 "Valid return" | AC1 | Returning to a hub with a free place | WW-95 item 5 + TBD-new (AC1) | A, I | South 3/4, T1 | PS Table 3.8, JIRA AC1 | 200; COMPLETED; at South AVAILABLE; South 4/4; 1 release |
| D-05 (DD) | AC1 | In use has no current hub; end hub on return | WW-95 item 2 | A | East 2/6 | DD D-05; WW-95 item 2 | none -> East; East 3/6; South unchanged |
| BR18, ADR 0013 | AC1 | Condition outline (8 rows) | TBD-new (AC1 maintenance) | A, U | blocking/cosmetic ticket and fault combinations | PS BR18 ("distinguish blocking from cosmetic"), JIRA AC1 | blocking -> MAINTENANCE; cosmetic/none/resolved -> AVAILABLE |
| BR18, D-04 | AC1 | Blocking ticket opened during trip | TBD-new | A | ticket at 09:20 | DD D-04 (trip continues, no extra charge) | IN_USE until return; then MAINTENANCE; no charge |
| D-04, D-17 | AC1 | Return into maintenance reassigns future booking | TBD-new | I | bob's 11:00 booking, equivalent vehicle | DD D-04, D-17 | same booking id/user/interval, new vehicle; return not delayed |
| BR18, Table 3.8 "restore only without blocker" | AC1 | Vehicle already in maintenance stays | TBD-new | A | state MAINTENANCE while IN_USE | PS Table 3.8 | MAINTENANCE kept |
| ADR 0013 | AC1 | Active flag untouched | TBD-new | A | active vehicle | ADR 0013 (active independent of state) | still active |
| BR11, XD-03 | AC1 | Effective capacity outline (5 rows) | TBD-new (AC1 capacity) | A, U, P | physical/rule/held | PS BR11, DD XD-03 | accepted iff held < min(rule, physical) |
| XD-03 | AC1 | Capacity changed since booking | TBD-new | A | rule 8 at booking, 4 now | DD XD-03 ("never a value stored in a booking") | decided on current value |
| BR18, Q88-5 | AC1 | Old blocking fault | TBD-new | A | stale reading | Published PO decision: any blocking fault code blocks return without waiting for a ticket | return completes into maintenance |
| XD-22 | AC1 | Early return and quota | TBD-new | I | 09:50 vs 10:00 | PO decision: shrink `quota_end`, preserve `blocked_until` | counted quota frees at actual end; vehicle blocking time is unchanged |
| BR10, BR24, Table 3.8 "Full hub" | AC2 | Full hub refuses, trip active, extension | WW-95 item 1 | A | North 5/5 | JIRA AC2, PS BR24, Table 3.8 | 409 HUB_FULL; trip IN_PROGRESS; vehicle IN_USE; no release; booking STARTED; return-by 10:25 (Spec) |
| D-06, P-2 | AC2 | Extension once | WW-95 item 1 | A | North then West | DD D-06 | second refusal, no second grant, return-by unchanged |
| D-06, P-2b | AC2 | After grace elapsed | WW-95 item 1 | A | clock 10:30 | PO decision PR #126 | extension granted; return-by `plannedEnd + grace + 15 min` (10:25) |
| D-06 | AC2 | Other trips unaffected | WW-95 item 1 | A | T2 | per-trip rule | T2 no extension |
| BR24 | AC2 | Alternatives nearest first, own org, with space, max 3 | WW-95 item 1 | A, P | fixture distances | JIRA AC2 ("nearest hub with space"), Spec FR-008 (metric, 3) | South, Central, East; no North/West/B-Central/Far |
| BR24 | AC2 | Deterministic tie order | WW-95 item 1 | A | Central = East 1200 m | JIRA ("deterministic") | identical twice; order `@pending_afonso` |
| BR23, D-07 | AC2 | All other hubs full | WW-95 item 3 (rationale) | A | all full | DD D-07 | 409; empty list; `@pending_afonso` |
| BR24 | AC2 | Retry succeeds | WW-95 item 1 | A | South | JIRA AC2 | 200; extension kept; 1 release |
| BR11 | AC2 | Alternative filled before retry | WW-95 item 1 | A | South taken | BR11 | 409 again; not granted again |
| BR11, XD-03 | AC2 | Capacity lowered to occupancy | TBD-new | A | South 4->3 | BR11 | 409; 3/3 |
| XD-05 | AC2 | No exceptional capacity | WW-95 item 1 | A | all full | Published PO decision: physical capacity remains hard | 409; 5/5 |
| PR #80 Q2/Q3 | AC2 | Overdue trip meets full hub | TBD-new | A | OVERDUE | PO decision PR #126: preserve cap, one extension per trip | 409, active trip; no second extension or movement of frozen threshold |
| BR11 | AC3 | Two races for last place | WW-95 item 4 | I | South 3/4, T1 T2 | PS BR11 ("at most one accepted"), JIRA AC3 | one 200, one 409 HUB_FULL; South 4/4; 1 release; loser unchanged |
| BR11, SLO7 | AC3 | N races, k places | WW-95 item 4 | I | N in {10,10,6,5}, k in {1,3,6,0} | BR11 | exactly k completed; occupancy = capacity; releases = k |
| BR11, BR23 | AC3 | Return vs capacity decrease | TBD-new | I | South 3/4 -> 3 | BR11/BR23 | only two coherent outcomes; never over capacity |
| BR11 | AC3 | Return vs capacity increase | TBD-new | I | North 5 -> 6 | BR11 | no overshoot, no lost return |
| BR11, XD-13 | AC3 | Return vs relocation, one place | TBD-new | I | WW-33 + WW-88 | BR11 | exactly one accepted; South 4/4 |
| BR17 (WW-33 AC4) | AC3 | Relocation of in-use vehicle refused | TBD-new | A | T1 active | WW-33 AC4 | 409 VEHICLE_IN_TRIP |
| BR11 | AC3 | Different hubs independent | TBD-new | I | South, East | liveness | both 200 |
| BR11 | AC3 | Stub admits / stub refuses | TBD-new | C | stub vs stored rows | rule delegated, not re-implemented | stub's decision wins both ways |
| AGENTS.md | AC3 | Architecture rule | TBD-new | C | compiled classes | modules talk via `api`; single capacity rule | no capacity arithmetic outside organization |
| BR10, ADR 0016, XD-14 | AC4 | Unknown / other-org / non-leak | TBD-new (AC4) | A, I | B-Central | JIRA AC4; ADR 0016; Spec code | 404 HUB_NOT_FOUND, identical, nothing changes (Spec for code) |
| ADR 0016 | AC4 | Not my trip, other org, STARTING | TBD-new | A | T3, T4, T5, T6 | ADR 0016 | 404 TRIP_NOT_FOUND (`STARTING`, `START_FAILED` rows: `@pending_afonso`) |
| XD-14 | AC4 | Roles | TBD-new | A | anonymous/manager | PS roles | 401/403 |
| BR12, BR14, Table 3.8 | AC5 | Twice -> once | WW-95 item 5 | A, I | T1 | JIRA AC5 | both 200 same body; 1 completion; 1 release |
| BR14 | AC5 | Concurrent duplicates (2 and 10) | WW-95 item 5 | I | T1 | BR14 | 1 completion; 1 release; 50 rounds |
| BR14, D-08 | AC5 | Provider failure outline | TBD-new (AC5 failures) | I | 4 failure modes | BR14, UC4, SLO7 | one idempotency key; net 1 release; PENDING until success |
| UC4, SLO7 | AC5 | Down / slow / restart / crash | TBD-new | I | provider stub | UC4 "ledger pending"; SC-005 (Spec) | 200 return; release PENDING then RELEASED once |
| Q88-2, Q88-3, Q88-6 | AC5 | Other hub / overdue / no hold | TBD-new | A | variants | Q88-3: published PO decision permits return and releases deposit; Q88-2/Q88-6 per decisions register | Q88-3 completes once and queues one release; others assert their recorded outcome |
| BR13 | AC6 | 5-minute warning boundaries (4 rows) | TBD-new (AC6) | U, A | 09:54:59..10:00:00 | PS BR13 | shows in [-5 min, planned end) |
| BR13 | AC6 | Bookings 15/16/30 min | TBD-new | U, A | durations | PS BR13 ("longer than 15 minutes") | 15: no; 16, 30: yes |
| BR13, Q88-1 | AC6 | End warning "return by HH:MM" | TBD-new | U, A | 10:00 | PO decision PR #126; ADR 0012 | final warning shows grace end; display time-zone oracle awaits QA |
| BR13 | AC6 | Overtime flag boundary | TBD-new | U | 10:10:00 / 10:10:01 | PS BR13 ("exactly planned end plus grace: no charge") | none at 10:10:00, flag after |
| Q88-9 | BR13 | 15-minute reminders | TBD-new (QA split) | U, A, E | 10:10:30, 10:24:30, 10:25:30, 10:41 | PS BR13; PO decision PR #126 (2026-12-17) | reminder at `returnBy`, then every 15 min (`returnBy + n·15 min`), none at exactly `returnBy`; shown once per reminder in the app |
| ADR 0012 | AC6 | Restart, completed, others | TBD-new | A | restart | computed from clock | no hidden state; empty after completion; 404 for others |
| BR13, SLO8 | AC6 | E2E with axe | TBD-new | E | 3 screens | QA Manual (axe) | warning, alternatives, confirmation; no serious axe violation |
| Jira WW-88/WW-118 scope, P-1 | AC1/AC5 | Settlement facts once; hook failure rollback; late return | TBD-new | C, I | hook stub | WW-118 split | facts once; rollback atomic; no overtime logic in WW-88 |
| WW-24 | AC1 | Completed trips to reports | TBD-new | I | T1, T3 | JIRA ("WW-24 uses completed trips") | only completed, once |
| XD-16 | AC4 | Cross-org parallel / RLS | TBD-new | I | Org-A, Org-B | XD-16 | no cross rows; foreign insert rejected |
