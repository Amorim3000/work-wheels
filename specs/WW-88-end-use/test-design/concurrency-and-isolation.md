> Status: Draft / Pending independent approval. Designed only; nothing executed. Companion of `features/WW-88-end-use.feature`.

# WW-88 — Concurrency, isolation and failure designs

## A. General method

- Real PostgreSQL (Testcontainers), application role without BYPASSRLS, real HTTP or service entry point; no mocks of the database or of locking.
- Start barrier: all threads wait on a `CyclicBarrier`/latch, then fire; a second variant adds a random 0-5 ms jitter per thread with a fixed seed printed on failure. Repeat each race R times with a **fresh fixture** per round (see feature outlines: 50 or 20 rounds).
- Assertions only on committed data, read through a second connection after all calls returned: trip status, vehicle current hub and state, hub occupancy (count of vehicles whose current hub is the hub), release rows, extension timestamp. Never on timing of responses, except SC-005.
- Flakiness: no sleeps for synchronisation; fixed clock injected; wait on completion futures with a generous timeout (30 s) that fails loudly; one hub per race so races do not interfere; scenario data unique per round.
- Global invariants after every race (also run as a post-condition in every integration test):
  I1 occupancy(hub) <= effective capacity(hub) at all committed states sampled; I2 per trip at most one COMPLETED transition and at most one release row; I3 a trip COMPLETED <=> its vehicle has current hub = end hub and state in {AVAILABLE, MAINTENANCE}; I4 a trip IN_PROGRESS/OVERDUE <=> vehicle IN_USE with no current hub; I5 refused return => no release row; I6 extension timestamp set at most once and never changed.

## B. Concurrency cases

| # | Setup | N attempts and sync | Asserted invariants | Expected counts |
| --- | --- | --- | --- | --- |
| C1 (AC3) | South 3/4, T1 and T2 in progress | 2 returns, barrier | I1-I6 | 1 x 200, 1 x 409; South 4/4; releases 1 |
| C2 (AC3) | East cap 6 holding {5,3,0,6}; N trips {10,10,6,5} | N returns, barrier, 50/50/20/20 rounds | I1-I6 | completed = k = min(N, capacity - held) |
| C3 (AC3) | South rule capacity 4 holding 3 | 1 return + 1 `changeRuleCapacity(3)` | I1; outcome in the 2-row table | A: 200 and change refused; B: 409 and change accepted |
| C4 (AC3) | North 5/5 | 1 return + capacity 6 | I1 | either 409/5 or 200/6; never 6 vehicles with capacity 5 |
| C5 (AC3) | South 3/4, relocation ticket IN_PROGRESS to South | return + relocation completion | I1, relocated vehicle consistent with WW-33 rules | one accepted; South 4/4 |
| C6 (AC5) | South 3/4, T1 | 2 and 10 identical requests | I2, I3 | one completion; all answers 200 (or a retryable busy); South 4/4 |
| C7 (AC3) | South and East each with 1 free place | 1 return each, barrier | liveness | both 200 (no cross-hub blocking; watch for deadlock: run with a 10 s lock timeout and fail on it) |
| C8 | T1 and the overdue job | return + `markOverdue`, both orders, barrier | trip never lost; I2 | return first -> `markOverdue` not applicable; overdue first -> return still completes and releases deposit (Q88-3, PR #126) |
| C9 | 20 trips, 20 distinct hubs, same org | all return | no deadlock, all 200 | 20 completions |
| C10 | Two returns to the same hub plus a relocation start and a capacity change | random mix, 100 rounds, seeded | I1-I6 | model-based check (section G) |

Deadlock check: C5, C7, C9 and C10 combine different entry points (return, relocation, capacity change, booking reassignment after maintenance). A deadlock shows as a database error or a timeout; the test fails on either. This tests the lock order without naming it.

## C. "The capacity rule is not re-implemented" (BR11, Jira WW-88 design F12)

Three checks, each independent of how the implementation is built:

1. **Substitution (behaviour).** Replace the hub capacity service with a stub that returns "admit" or "full" regardless of stored rows (feature scenarios under `@contract`). Any correct implementation obeys the stub: accepted with rows saying full, refused with rows saying free. A second private capacity computation would disagree with the stub on one of them.
2. **ArchUnit (structure).** Rules on compiled classes, stated by rule not by class name:
   - classes outside the organization module do not read a hub's capacity, rule capacity or occupancy count (no access to those accessors/fields from `booking`, `billing`, `reporting`);
   - classes of `fleet` may call the capacity service only through its api, and the only fleet code that compares a count with a capacity is none (the comparison lives in organization);
   - every method that writes a vehicle's current hub calls the capacity service in the same method path (call-graph rule via a custom ArchCondition); the existing placement and relocation paths are allowed and are checked by the same rule;
   - domain packages do not depend on Spring/JPA; modules reach each other only through `api` packages (AGENTS.md).
3. **Mutation (PIT, section G).** Mutating the comparison inside the capacity service must break a WW-88 test; mutating anything else in WW-88's own packages that touches counts must find no covering test that depends on it, because no such code should exist.

## D. Isolation (XD-16, ADR 0016)

| # | Setup | Action | Expected |
| --- | --- | --- | --- |
| I-1 | Org-A and Org-B hubs and trips | alice returns to B-Central | 404 HUB_NOT_FOUND, identical to unknown hub; no write in Org-B |
| I-2 | B-Central full | same | same answer (no leak of fullness); no extension recorded |
| I-3 | trips of bob (same org), carol (other org) | alice ends them | 404 TRIP_NOT_FOUND each |
| I-4 | role manager | end | 403 |
| I-5 | Org-A and Org-B returning concurrently | barrier | both 200; counts unchanged across orgs |
| I-6 | non-BYPASSRLS role, scope Org-A | select/insert on trip, ledger, hub | only Org-A rows; foreign insert rejected by the database |
| I-7 | alternatives list | many hubs in Org-B with space | never listed |
| I-8 | release rows | return of T1 | no row on T4 (other org) |

## E. Failure injection, retry and restart

| # | Injection | Expected committed state |
| --- | --- | --- |
| F1 | Provider down at return | trip COMPLETED, release PENDING; after recovery RELEASED, 1 provider operation |
| F2 | Provider rejects k times then accepts | same; same idempotency key each time; k+1 attempts, 1 effect |
| F3 | Provider executes then times out | retry returns "already done"; net 1 release |
| F4 | Provider delay 30 s | return 200 within 2 s (bound to be approved) |
| F5 | Application stops after commit, before the provider call | restart sends the PENDING release once |
| F6 | Application stops inside the transaction (after park, before commit) | nothing persisted (I3, I4); retry 200 |
| F7 | Settlement hook throws | whole return rolled back; trip IN_PROGRESS; retry later works |
| F8 | Lost response: client repeats after 5 min | 200, `actual_end` unchanged |
| F9 | Extension write then crash (full hub) | either extension and 409 committed, or neither; never a partial trip |
| F10 | Booking reassignment trigger lost after a return into maintenance | sweep (WW-30) later reassigns; the return itself unaffected |

Run F5/F6/F9 with a forced process restart (kill the application container, not a mock) and a Testcontainers database that survives it.

## F. Property-based (jqwik) statements

- P1 Capacity safety: for any hub with effective capacity c, held h <= c, and any set of N >= 0 simultaneous valid returns, the number accepted equals min(N, c - h) and final occupancy <= c.
- P2 Idempotence: for any trip and any m >= 1 repeated identical end requests, the final state equals the state after the first accepted one and releases = 1.
- P3 Alternatives: for any organization state, `alternatives` is a subset of own-organization hubs with free places > 0, excludes the refused hub, has size <= 3, is sorted by non-decreasing distance, and is identical for identical state.
- P4 Warning function: for any planned end, booked duration d, grace g, extension flag and time t: END_APPROACHING iff d > 15 and planned-5 <= t < planned; RETURN_BY iff t >= planned; OVERTIME_RUNNING iff t > planned + g (+15 if extension).
- P5 Vehicle outcome: state after return = MAINTENANCE iff (blocking ticket or blocking fault or already MAINTENANCE), else AVAILABLE; independent of cosmetic issues.
- P6 Monotone extension: the extension timestamp, once set, never changes and the return-by never decreases.

Metamorphic relations: M1 adding an unrelated hub in another organization changes no answer for Org-A; M2 raising capacity of the refused hub by 1 turns a refusal into success without changing any other hub; M3 swapping the order of two concurrent returns changes which one wins but not the multiset of outcomes; M4 shifting clock and planned end by the same amount changes no outcome; M5 a retry with a lost response equals the first response.

## G. Stateful (model-based) sketch

Model: map hub -> capacity and held set; map trip -> {IN_PROGRESS, OVERDUE, COMPLETED, RECOVERED} + extension flag; set of release ids. Commands (jqwik `ActionSequence`): StartTrip, EndTrip(trip, hub), EndTripTwice, ChangeCapacity(hub, delta), RelocateStart/Complete, OpenBlockingTicket, ResolveTicket, ProviderFail/Recover, Restart. Post-condition after each command: real state equals model; invariants I1-I6. Concurrency variant runs 2 or 3 commands in parallel and accepts any linearisation of the model.

## H. Mutation-testing targets (PIT), by rule

Priority mutants to be killed: removing the "hub belongs to the caller's organization" check; negating or relaxing the capacity comparison (`<` to `<=`); skipping the capacity decision on the repeat path; setting the extension timestamp unconditionally (second grant); not checking trip status before completing (double completion); inserting the release outside the transaction or twice; dropping the blocking/cosmetic distinction; making a cosmetic fault block; clearing a MAINTENANCE state on return; omitting the lock (race scenarios must fail); changing `>` to `>=` in the "longer than 15 minutes" and overtime boundaries; changing the warning offset 5; swapping the order of alternatives; dropping the limit of 3; including the refused hub or a full hub in alternatives; returning 200 on a provider exception. Survivors in these classes of mutants are a test gap.
