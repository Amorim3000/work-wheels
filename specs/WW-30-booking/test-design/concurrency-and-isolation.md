> Status: Draft / Pending independent approval. Independent test design, 2026-12-13. Designed, not executed, not approved. Written from the requirements and the public contract only; no WW-30 implementation was read or exists.

# WW-30: concurrency, isolation, idempotency and failure-injection design

Complements [features/ac5-concurrency.feature](features/ac5-concurrency.feature), [features/ac8-tenant-isolation.feature](features/ac8-tenant-isolation.feature) and [features/cross-cutting-interference.feature](features/cross-cutting-interference.feature). Official basis: SLO4 and the verification note of Product Spec §3.2.2 ("independent transactions against real PostgreSQL, synchronize competing attempts, assert committed booking ranges, quota and stable refusal codes, not only HTTP success counts"), BR1, BR2, BR17, ADR 0003, ADR 0016, QA Manual §5.5.

## 1. Environment

* Real PostgreSQL of the production image (Testcontainers), as ADR 0003 requires. The application connects as the application role (`NOSUPERUSER NOBYPASSRLS`), checked at test start (`rolsuper = false`, `rolbypassrls = false`); a second, **observer** connection uses the schema owner or a read-only role in system scope and reads **committed** rows only (`READ COMMITTED`, new transaction per read, after all attempts have finished and the application has gone quiet).
* The fixed clock of the scenarios is injected into the application; wall-clock time is never used to order events.
* `track_commit_timestamp = on` in the test database (used by the quota-change oracle, section 4.4).
* Synthetic data only. Employees are distinct subjects (200 accounts) so that a possible per-person rule (RQ-07, "no rule found") cannot change the result.

## 2. Technique

1. **Barrier start.** N client threads each hold a ready HTTP request and a pre-authenticated token; one `CountDownLatch` (or `CyclicBarrier`) releases all of them. Client connection pool size >= N and the server's worker threads and database pool are sized so that the **database** and not the server queue serialises the attempts (otherwise the test degenerates into a sequence). A warm-up round on a throw-away fixture precedes the measured rounds.
2. **Forced interleaving (deterministic, for pairs of operations).** Where two operations race (booking vs ticket, booking vs quota change, booking vs relocation), run **both orders** deterministically using a probe session: the probe takes the lock the first operation needs (a row lock on the department or vehicle row, as ADR 0003 states that booking locks both) or a latch placed in a test-only seam; poll `pg_stat_activity` until the second backend shows `wait_event_type = 'Lock'`, then release. If no wait is observed (a design that serialises differently, for example an optimistic constraint or an advisory lock without a visible wait), report a warning "no contention observed" and still check the result with the linearizability check of this pair; fail only when that check also fails. Timeout 5 s.
3. **Free races.** Then 100 rounds (50 for the 200-attempt scenarios) with fresh rows, the latch only. Seeds, round index and the per-thread start/finish nanos are logged.
4. **Oracle on committed rows and on responses**, never on one alone. The responses give the refusal codes and the success count; the observer gives the committed truth. A disagreement (a 201 with no row, a row with no 201) is a failure of its own.
5. **No sleeps.** Waiting is on latches, `pg_stat_activity` polling and `Future.get(timeout)`.

## 3. Invariants asserted after every round (the "committed-state checks")

| Id | Invariant | Official source | Query idea (by role, columns bound at implementation) |
|---|---|---|---|
| CS1 | For every vehicle, no two active bookings have intersecting `[start, end + buffer)` ranges (buffer of that booking), half-open | BR1, BR22, SLO4 | self-join on vehicle with `tstzrange(start, end + buffer) &&`, status in the active set; must return 0 rows |
| CS2 | For every department and every instant, the number of active bookings covering the instant (unbuffered, half-open) does not exceed the quota in force; see 4.4 when the quota changes | BR2, SLO4 | sweep over the start instants of that department's bookings (the maximum of the count is reached at some start): count rows with `start <= t < end` |
| CS3 | Number of `201` responses = number of new committed bookings; a booking per `201`, no booking without one | SLO4 ("assert committed ranges"), AC5 | observer count before/after |
| CS4 | **No spurious refusal**: every refused request would also be refused against the final committed state, evaluated by the independent reference model (4.1). Sound because nothing is cancelled during a round, so feasibility only decreases over time | BR1, BR2 (refuse only when a rule is violated) | reference model replays each refused request on the final state |
| CS5 | Each refusal body carries one of the official codes (`QUOTA_EXCEEDED`, `OVERLAP`, `MAX_DURATION`, `VEHICLE_UNAVAILABLE`) or the request-level codes; no 5xx; no SQL state, constraint or table name in any body | Product Spec §5.2, ADR 0016 | response scan |
| CS6 | No vehicle row, history row or event row was written by any refused request (compare full snapshots before the round and the committed rows of the winners only) | AC3 "nothing changes" | snapshot diff |
| CS7 | No database deadlock (`40P01`) or lock-timeout error in the PostgreSQL log during the round | ADR 0003 (one transaction, no distributed locks) | log scan |

CS1 and CS2 are also the **post-run integrity check of the load test** (SLO4 on the data left by SLO1).

## 4. Cases

### 4.1 The independent reference model (the oracle, not the implementation)

A pure function in the test code (no production class is used): given the set of committed bookings (vehicle, department, start, end, buffer), the department quotas, the vehicle facts and a request, it answers `feasible?` and, if not, the set of rule faults that apply. It is a direct transcription of BR1/BR2/BR3/BR4/BR22/BR26 on a half-open timeline:

* vehicle `v` is time-free for `[s, e)` iff for every existing active booking `b` on `v`: `e + buf_new <= b.start` or `b.end + b.buf <= s` (both extended by their own buffer; with equal buffers this is the symmetric gap-at-least-buffer rule);
* quota holds iff `max over t in [s, e) of count(active bookings of the department covering t) + 1 <= quota`, with the maximum taken over `s` and over the start instants of existing bookings inside `(s, e)` (exact for half-open intervals);
* it never chooses a vehicle; it only says which choices are legal.

It is validated first against the worked examples of the Product Spec (10:00/10:10/10:09; quota 2 with 09:00-10:00, 10:00-11:00 and a request 09:30-10:30) before any use.

### 4.2 Concurrency cases

| # | Race | Setup | N | Expected (counts, codes) | Invariants | Flakiness control |
|---|---|---|---|---|---|---|
| C1 | **Last vehicle** (SCN_AC5_01) | 1 eligible vehicle, quota 200, 200 distinct employees, same window | 200 | exactly 1 x 201; 199 refusals with a vehicle code (`OVERLAP` or `VEHICLE_UNAVAILABLE`, RQ-01) and **never** `QUOTA_EXCEEDED` (quota not reached); 0 x 5xx | CS1-CS7 | barrier; 50 rounds; each round on a fresh database state (truncate or new schema) |
| C2 | **Last quota slot** (SCN_AC5_02) | quota 5, 4 held, 200 free vehicles | 200 | exactly 1 x 201; 199 x `QUOTA_EXCEEDED` **exactly** (a free vehicle exists for every request, so no other reason is possible); usage at the window = 5 | CS1-CS7 | as C1 |
| C3 | Both limits at once (WW-112 as written) | 1 vehicle and 1 slot left | 200 | exactly 1 x 201; others `QUOTA_EXCEEDED` or a vehicle code; counts of each reported, not asserted | CS1-CS7 | as C1 |
| C4 | Two departments, one vehicle | 2 x 100 employees, quotas 100 | 200 | exactly 1 x 201; 199 vehicle refusals; no deadlock | CS1-CS7 | as C1 |
| C5 | Heterogeneous windows, 3 vehicles, quota 3 | 5 window shapes, round-robin | 200 | at least 3 x 201 (arrival-order independent: while fewer than 3 bookings exist, one vehicle is empty and the peak is at most 2); exact count NOT asserted | CS1-CS4 | CS4 is the key check |
| C6 | Two organizations at once | 1 vehicle each | 2 x 200 | exactly 1 x 201 per organization; no response mentions the other | CS1-CS7 per organization | |
| C7 | Deadlock probe | 2 vehicles with opposite candidate rankings (battery / slack) per round, swapped every other round | 200 | exactly 2 x 201 per round; no 40P01 | CS1-CS7 | 20 rounds |
| C8 | Idempotent retry (proposal RQ-08) | 1 key, 200 retries | 200 | 1 x 201, 199 x 200 with the same id | CS3 | |
| C9 | Lock timeout (proposal X5) | a probe session holds the row the booking needs; service lock timeout 1 s | 1 | 503 `BOOKING_BUSY` + `Retry-After`; snapshot identical; the repeat after release succeeds | CS6 | deterministic, no race |
| C10 | **Booking vs blocking ticket** (SCN_XC_04) | 1 or 2 vehicles | pair | both orders + 100 free races: either refused, or (after one recovery run) moved or visibly flagged; never silently on a vehicle in MAINTENANCE | CS1-CS3 + "no CONFIRMED future booking on a MAINTENANCE vehicle after recovery" | recovery run = the sweep/listener of the reassignment contract, invoked explicitly |
| C11 | **Booking vs vehicle deactivation/retirement** (SCN_XC_05) | 2 vehicles | pair | as C10 | as C10 | |
| C12 | **Booking vs quota change** (SCN_XC_06, SCN_XC_07) | quotas, held counts as in the table | pair; 150 + 5 changes | outcome equals one serial result of the reference model (linearizability, section 4.4) | CS1, CS3, 4.4 | |
| C13 | **Booking vs relocation start** (SCN_XC_08) | 1 vehicle | pair | exactly one of {booking 201 and relocation refused} or {booking refused and relocation started}; never both; never a CONFIRMED booking on a vehicle in transit | CS1 + "no booking on a vehicle without hub at decision time" | pending WW-33 Q2 |
| C14 | **Booking vs account deactivation** (SCN_XC_09) | 1 account | pair | no confirmed future booking remains for a deactivated account | | pending PO D-10/XD-15b |
| C15 | Mixed load round | 100 bookers + 20 listers + quota changes + ticket opening at random | 120 | no 5xx, CS1-CS7 | | seed logged |

### 4.3 Linearizability check for small races (pairs and triples)

For races of at most 4 operations (C10-C14) the test does not argue about locks. It checks that the observed result (each response + final committed state) is **equal to the result of at least one serial order** of the same operations on the reference model (4! = 24 orders at most). A result that no serial order produces is a concurrency defect (lost update, write skew, double acceptance). The model's decision for each operation, in each order, is computed independently of the implementation.

### 4.4 Quota-change oracle (when the quota is lowered during a race)

BR2 says a lowered quota keeps existing bookings, so CS2 cannot be "count <= final quota". Instead, for every booking `b` accepted during the race, let `S_b` = bookings committed before `b` (by commit timestamp), `W_b` = the interval from the request send time to `commit_ts(b)`. The booking is valid iff `peak(S_b + b) <= max { v : v is a quota value in force at some instant of W_b }`. Quota values and their validity come from the commit timestamps of the quota changes. A request **sent after** the response to a lowering was received must be decided with the new value: `peak(S_b + b) <= new value`; that causal rule ("request sent after the lowering response returned") is the only happens-before used, because `commit_ts` (database clock) and the client send time are two clocks (they agree on one host, which is the test setup). This is sound for any lock design and needs no knowledge of the implementation.

## 5. Tenant isolation design (AC8, BR17)

| # | Case | Setup | Expected |
|---|---|---|---|
| I1 | Foreign hub, create | A employee, hub of B | 404 `HUB_NOT_FOUND`; body mentions neither B's names nor ids; nothing stored in either organization |
| I2 | Foreign hub = unknown hub | same request twice (foreign, random uuid) | same status, headers, body except `instance`; response time is not an oracle (ratio within 5 over 20 repeats) |
| I3 | Foreign destination hub | | 404 as I1 |
| I4 | Foreign vehicle at my hub | B's vehicle placed at A's hub, only candidate | `VEHICLE_UNAVAILABLE`; body never contains its identifier |
| I5 | Read by id: other user (same org), other org, unknown | 3 requests | all 404 `BOOKING_NOT_FOUND` with identical bodies except `instance` |
| I6 | List | A and B bookings, colleagues' bookings | only my own; the total excludes others; large `limit` and `offset` beyond data never reveal others |
| I7 | Role and session | anonymous, manager, fleet manager, technician | 401 or 403 as the proposed contract; never data (`@pending_po` for the exact statuses) |
| I8 | Row-level security at the database | app role, two organizations, a query without a `WHERE` | only own rows; no scope -> 0 rows; an insert with another organization's id refused; an update of another organization's row affects 0 rows; scope does not survive on a pooled connection |
| I9 | Interleaved sessions | 50 + 50 employees, 20 operations each | every list contains only the caller's rows; no foreign id in any response |
| I10 | Cross-tenant independence under load | B at full load and at quota | A's decisions identical to the run with B idle (metamorphic MR-5) |
| I11 | Alternatives | refusal for A while B has free vehicles | `alternatives` contains only A's hubs |
| I12 | Failure paths | 5xx and 503 bodies | contain no tenant data of anyone |

Not covered here (design risk, flagged): a vehicle **deallocated** from an organization while it holds `CONFIRMED` bookings (WW-91/WW-13 own it; spec.md lists it as out of scope); technicians and fleet managers have cross-organization scope by design (ADR 0016), so RLS does not isolate them: only the role check does.

## 6. Idempotency, retry, restart

The official documents define no idempotency for booking (SLO7 covers payments). The design therefore separates what is **required** from what is **proposed**:

* Required (no key): a retried identical request is a new request; with one vehicle the repeat is refused and the committed count stays 1 (SCN_AC1_21, SCN_XC_03).
* Proposed (RQ-08): the `Idempotency-Key` scenarios SCN_AC1_18..20 and SCN_AC5_08 (`@pending_po`). Their oracle does not depend on the header name: "N identical retries leave exactly one committed booking".
* Restart: kill the application after commit and before the response, restart, re-read my bookings: the booking is there once; a retry is decided on its merits (SCN_XC_03). Kill during the transaction (terminate the backend) leaves the snapshot unchanged (SCN_XC_02).
* Lost response and a client that times out: the test client retries after a timeout with a **new** connection; the count of committed bookings is the oracle.

## 7. Failure injection

Needs seams in the test configuration (designed here, to be agreed with the developer): a hook after the quota decision, a hook between the application check and the insert (to force the exclusion-constraint path), a way to fail the alternatives search, a way to terminate the backend, a fixed clock. Without them these scenarios stay `@pending_afonso`. Each injection asserts: status class, no internals in the body, snapshot equality, and that a clean retry succeeds.

## 8. Flakiness policy

A round that fails is retained with seed, thread log and database state; **a failing concurrency test is never re-run until green**. A test that cannot show contention (no thread ever waited) fails with "vacuous". Repetition counts above (50/100) are the minimum for acceptance evidence; the dependability claim is "0 violations in R rounds", never "passes".
