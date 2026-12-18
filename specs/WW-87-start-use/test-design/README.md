> Status: **Draft / Pending independent approval.** Independent test design (D16), 2026-12-13. Designed, **not executed, not approved, not imported to Xray, not committed.** Nothing in this folder is a result.

# WW-87 — Start a trip: independent test design

WW-87 is critical (money, concurrency, restart recovery). The tests were designed from the requirements, by a role that did not write the specification, so that the expected results hold for **any** correct implementation. QA approves these oracles before implementation (QA Manual §2.3, D16).

| File | What |
|---|---|
| [features/WW-87-start-use.feature](features/WW-87-start-use.feature) | 132 scenarios (239 rows with outline examples) for AC1–AC8, races, restart, ledger, SLO7, isolation, test mode, E2E |
| [oracle-matrix.md](oracle-matrix.md) | requirement → AC → scenario → Xray Test → level → oracle source → expected result; WW-94 mapping |
| [concurrency-and-isolation.md](concurrency-and-isolation.md) | 20 concurrency cases, 11 global invariants, failure-injection matrix, restart points, SLO7 protocol with negative control, 12 isolation cases |
| [properties-and-models.md](properties-and-models.md) | 13 properties, 11 metamorphic relations, stateful model, boundary table, 24 mutation targets |
| [start-eligibility.pict](start-eligibility.pict) | PICT model with constraints and the expected-outcome rule (not generated) |

## Independence statement

**Read:** Jira WW-87 and the Xray Test WW-94 (verbatim, read 2026-12-13); the live Product Specification (BR4, BR5, BR8, BR12, BR14, BR15, BR19, BR20, BR21, BR22, SLO7, FR-U3, FR-P1, FR-O3, Table 3.8, scenario S1); the live QA Manual (D16, PICT, PIT, jqwik rules); PR #80 (D-xx, P-x) and PR #102 (XD-xx) and their approval state; the worktree `spec.md` (ACs, pending list) and the five documents in `contracts/` (public REST, ports, ledger and provider contract, test-layer table); the existing test layout (`app/backend/src/test/resources/features`, one feature file only: vehicle registration); Francisco's WW-33 `test-design/` for the expected shape.
**Not read:** `plan.md`, `research.md`, `data-model.md`, `test-strategy.md`, `tasks.md`, `quickstart.md`, `handoff.md`, `review-questions.md` of this story, other stories' plans, `traceability.md`, any implementation code.
**Caveat.** `spec.md` and the `contracts/` contain engineering proposals (attempt and lease design, lock order, crash points, a stub contract, an SLO7 protocol). Where they proposed a *mechanism*, this design asserts the *observable outcome* (counts at the provider, committed ledger rows, final states) and not the mechanism. Where a result rests only on a contract (status codes, error codes, `vehicleSwapped`), the scenario cites it as contract, not as requirement.

## The four layers (kept apart)

| Layer | What it is here | Scenarios | Executed in this iteration |
|---|---|---|---|
| 1 Production behaviour | Observable rules from the ACs, BRs and decisions, independent of the payment provider. The oracle is the same whatever stands behind the application. Tag `@behaviour` (95 scenarios) | A1–A8c, X, I, L.01, L.04 | no |
| 2 HTTP-stub tests | Failure injection and request log of a stub of the provider's HTTP API: timeouts with the operation executed, resets, 5xx, 409, 429, key expiry, counters. Tag `@stub` (26). Proves our handling of the provider, **not** the provider | A1.02–A1.04, A4.02, A4.04, A4.05, A8b.*, A8c.02–05, R.*, L.02–L.03, I.04 | no |
| 3 Stripe test mode | Opt-in, test keys supplied by a person, documented test tokens only, never in default CI, never run now. Tag `@testmode @provider_dependent` (7). Each ends with "provider-dependent: verify in test mode" | T.01–T.07 | **never designed to run now** |
| 4 Acceptance evidence | The stub run in CI **plus** one recorded test-mode run attached to the story, one Playwright start flow with axe, then QA and PO acceptance. A green stub run is not acceptance | E.01, E.02, evidence table below | no |

### Provider-dependent oracles (not to be treated as given)

These results depend on how the real provider behaves. The scenarios state the *requirement-level* outcome (no trip without an accepted hold, one hold per trip, nothing held after an ended booking) and mark everything below as **provider-dependent: verify in test mode**:

1. "Accepted hold" means an authorization that is not a charge and can be released; the amount and currency conversions.
2. A repeated request with the same operation key and parameters returns the first result (stub contract, A4.04, A8b.02, SLO7).
3. Same key with different parameters is an error and creates nothing.
4. Keys are forgotten after a period (A8c.05 uses a configurable "forget after N seconds" in the stub).
5. A second void of an already-voided hold is harmless.
6. Which test cards give decline, insufficient funds, authentication required, and that "requires authentication" cannot be completed unattended (A8a.02, T.02).
7. A lookup right after a create sees the object.
8. The shape of declines and of errors in the 4xx range (the stub classification in the contract is assumed).

### Acceptance evidence required (layer 4)

| Evidence | Produces | Who |
|---|---|---|
| Cucumber and integration results against the stub, with seeds and SLO7 harness-validity report | CI report | CI |
| One recorded Stripe test-mode run of T.01–T.07 with a person's test key; PaymentIntents cancelled; run id | attached to the story | person with a test key |
| Mutation review (section 6 of `properties-and-models.md`) | notes with surviving mutants explained | QA |
| Playwright start flow with axe | report and screenshots | QA |
| QA approval of oracles; PO acceptance of the pending items | Jira comments | QA, PO |

## Method

Specification-first, oracle-first. For each AC: normal path, boundaries from the Product Specification, refusals, adversarial and concurrent cases; then cross-cutting invariants evaluated after every test; then techniques where a rule is a function or a state machine: PICT (decision table), jqwik (13 properties), metamorphic relations (11), a stateful model, mutation targets by rule. Concurrency is provoked with barriers, held provider answers and test-held row locks, never with sleeps and never with seams in production code. Restart is a context shutdown against the same database and provider stand-in. SLO7 has an explicit protocol, a validity check and a negative control that does not depend on the implementation.

## Per-AC coverage

Scenarios per criterion (outlines counted once; the second number is rows including outline examples). `PO` = scenarios whose oracle is tagged pending PO or Afonso.

| AC | Scenarios | Rows | Main scenarios | `@pending_*` | Notes |
|---|---:|---:|---|---:|---|
| AC1 start from a confirmed booking | 13 | 20 | A1.01–A1.13 | 3 | order hold → active (A1.02–A1.04), window boundaries, roles |
| AC2 battery, availability, substitution | 14 | 39 | A2.01–A2.14 | 3 | 19/20, stale, 15 ineligible-equivalent defects, race for last spare |
| AC3 immediate use | 12 | 24 | A3.01–A3.12 | 1 | no coverage in WW-94 |
| AC4 double start, retry | 10 | 12 | A4.01–A4.09 (+A4.01b) + C-03, C-04 | 2 | N = 2, 20, 100 |
| AC5 not someone else's booking | 5 | 9 | A5.01–A5.05 | 1 | no coverage in WW-94 |
| AC6 no-show release, race | 12 | 22 | A6.01–A6.11 (+A6.08b) | 1 | 200-repetition race, DST |
| AC7 Reserved at window | 10 | 16 | A7.01–A7.10 | 1 | no coverage in WW-94 |
| AC8a refusal | 7 (+A2.14) | 10 | A8a.01–A8a.07 | 0 | |
| AC8b timeout | 8 | 21 | A8b.01–A8b.07, A8b.09 | 0 | 8 faults × create/confirm |
| AC8c reconciliation | 8 | 19 | A8c.01–A8c.08 | 0 | cancellation, no-show, deactivation |
| Cross-cutting: races X, restart R, ledger L (SLO7), isolation I | 24 | 31 | X.01–X.10, R.01–R.05, L.01–L.04, I.01–I.05 | 0 | |
| Test mode T, E2E E | 9 | 16 | T.01–T.07, E.01–E.02 | 0 | T never executed now |
| **Total** | **132** | **239** | | 16 tag lines | |

Every AC has at least one positive, one boundary or negative, and one adversarial or concurrent scenario.

## Proposed split of the umbrella WW-94 (before implementation; no key invented)

WW-94 has 6 approved items for 8 ACs and mixes behaviours. It must be split into one atomic Test per tag used in the feature:

| New Test (TBD-new) | From | Why |
|---|---|---|
| `-AC1` | WW-94 item 1 | one behaviour |
| `-AC2` | item 2 | one behaviour (battery/stale/substitution/none) |
| `-AC3` | none | immediate use is absent from WW-94 |
| `-AC4` | item 6 | idempotency |
| `-AC5` | none | absent |
| `-AC6` | none | no-show and race absent |
| `-AC7` | none | Reserved at window absent |
| `-AC8a` | item 3 | refusal |
| `-AC8b` | item 4 | timeout |
| `-AC8c` | item 5 | reconciliation |
| `-X` | none | races, restart, SLO7, isolation (can be further split by QA) |

## Status of the tests

| Artefact | designed | implemented | executed | approved | imported-to-Xray |
|---|---|---|---|---|---|
| Feature scenarios (132) | yes | no | no | no | no |
| Oracle matrix | yes | no | no | no | no |
| Concurrency, SLO7 protocol, isolation designs | yes | no | no | no | no |
| Properties, metamorphic relations, stateful model | yes | no | no | no | no |
| PICT model | yes (rows not generated) | no | no | no | no |
| Mutation targets | yes | no | no | no | no |
| Stripe test-mode scenarios (T.01–T.07) | yes | no | **no, opt-in, never now** | no | no |

Gherkin syntax & consolidation: parsed with `io.cucumber:gherkin:43.0.0` (1 file, 132 scenarios, 239 pickles, 0 parse errors). Audit note (2026-12-13): 13 scenarios (`A1.04` polling, `A2.06/07`, `A3.02..05`, `A4.02`, `A6.10/11`, `L.03/04` harness self-tests, and 7 bloat pickles in `A8b.01`/`A8c.01`) are flagged for consolidation (target 119 scenarios / 193 pickles) upon QA sign-off; split `-X` by layer before Xray import. Note also line 25 count: 97 `@behaviour` scenarios (`97+26+7+2 = 132`).

## FINDINGS

Marked **SPEC** when the finding should change `spec.md` or a contract; **PO** when a human decision is needed; **QA** when it concerns test material.

| # | Kind | Finding | Effect |
|---|---|---|---|
| F-01 | Contradiction (known; see the spec's contradictions list) | The live Product Specification (FR-P1, BR12, SLO7, parameters table) still says sandbox or simulated gateway, "gateway fake", "unit with fake gateway", while D-01, P-5 and ADR 0019/0020 (PR #80, **unmerged, changes requested**) say Stripe directly and a stub of the HTTP API. Also ADR 0012 and the old sequence diagram put "trip active before the hold" against D-16. | Designed per D-01/D-16/P-5 and tagged by layer. If PR #80 is rejected, layers 2–3 change (**PO**, Google Doc owner) |
| F-02 | Mechanism in an approved wording | P-4 / WW-94 item 5: "query Stripe with the same idempotency key". A key is not a lookup id and may expire. | Oracle is the **outcome** (0 funds held, ≤ 1 void, entry final) and does not assume a mechanism; A8c.05 tests key expiry (**SPEC**: reword P-4 and WW-94 item 5) |
| F-03 | Wording | "Refundable deposit" and "held" in Jira vs "deposit is kept" in WW-118 AC4 and "capture" in WW-95. A hold is not a refund. | Tests assert no capture in this story (INV-9). Hold-versus-capture definition belongs to the spec glossary (**SPEC**, WW-118) |
| F-04 | Open codes | Status for `PAYMENT_REFUSED` and `PAYMENT_PENDING` is only in the contract (409; 402 considered, Q-20). 404 versus 403 for another employee's booking (Q-15). | Scenarios assert the code; the status is asserted as the contract says; A5.02 allows 404 or 403 (**PO**) |
| F-05 | Untestable as written | "starting **at the booking hub**". The start API has no hub or location input; physical presence cannot be verified through any contract. | No scenario. The requirement is read as "the vehicle is at the booking hub" (D-05), tested in A2.08 (**PO** to confirm the reading) |
| F-06 | Parameter | BR5 limit is "five publish intervals"; the interval is not in the sources. | Fixture uses 300 s and states it. PO Q-23 confirms `age = limit` is fresh; A2.02 is the boundary oracle |
| F-07 | Undefined set | The ledger status set beyond `PENDING` is defined by no official source. | Steps say "recorded as accepted / refused / closed"; the implementation maps them. Tests check *final* versus *PENDING*, not names (**SPEC**) |
| F-08 | Ambiguity | AC8 allows "retry with the same idempotency key" only for a timeout. After a refusal D-03 says the booking is "kept", which implies a new attempt, but no source says a refusal permits another start or whether it reuses the key. | A4.07, A8a.04 assert the outcome (one active hold in total) without asserting key reuse (**PO**) |
| F-09 | Ambiguity | BR20: "most slack after the previous booking and highest battery": precedence between criteria not stated. | A2.05 tests only the equal-slack case; conflicting criteria not designed (**PO**) |
| F-10 | Ambiguity | BR4 "checked at the start of use": is the instant the request or the activation? A battery change or a blocking ticket between the two. | Decided by PO Q-23 item 2: battery and freshness are checked before the hold; hard safety conditions again at activation. A2.12 asserts the refusal for a blocking ticket; A2.13 asserts that the trip starts after a battery drop (QA review 2026-12-18) |
| F-11 | Ambiguity | AC6 forbids "both"; it does not say which wins when the start request began before the deadline and the provider is slow. | C-01, C-02, A6.09 assert exclusion and hold consistency only (**PO**) |
| F-12 | Terminology | "Trip" vs "start attempt": a refused or timed-out attempt is not a trip in the product sense but has a ledger entry. "One entry per (trip, kind)" is ambiguous if every attempt has its own trip id. | Oracles count **active trips** and **funds held per booking**, not attempt ids. SLO7 counts PaymentIntents per trip *and* funds held per booking (**SPEC**: define trip vs attempt in the glossary) |
| F-13 | Missing rule | Can an employee hold two active trips? Nothing says. | A1.13 asserts only that funds held equal active trips (**PO**) |
| F-14 | Missing code | Start of a booking whose trip already `COMPLETED` or `OVERDUE`: no status or code. | A4.06 asserts "4xx, nothing created" (**SPEC**) |
| F-15 | Missing rule | AC7 re-reserves after maintenance. Return of a late previous trip while the window is open is analogous but unstated. | A7.05 follows the PO Q-23 clock-tick rule; QA oracle approval remains pending |
| F-16 | Missing contract | Jira asks for a Playwright start flow with axe; no UI contract (screens, texts, states) exists. | E.01/E.02 are a skeleton; states derived from the API codes (**SPEC**, Afonso) |
| F-17 | Precedence | Order of refusals (role, ownership, window, vehicle, payment) is stated only as "first failure wins" in a contract, not in a requirement. | PICT constraints pin lower-priority factors so the oracle is total; a precedence-conflict case is not designed (**SPEC**/**PO** if wanted) |
| F-18 | Oracle conflict | WW-45 scenario 2 (stale battery at **booking**) conflicts with D-02 (stale check at **trip start**); WW-113 still says "pending decision D-02". Recorded on the Xray Tests WW-45 and WW-113. | Not a WW-87 test; here stale is a start-time rule (BR4/P-3) |
| F-19 | Parameter freeze | "Amount frozen on the first ledger row; a retry reuses it" is an engineering rule, not a requirement; BR12 says only "amount per organisation". The deposit is a constant until WW-23. | A1.10, A8b.03, P-10 assert it; if the PO prefers the current value at retry, they change (**PO**) |
| F-20 | Dependency | Eight scenarios need other stories (`@needs_WW-30`, `-31`, `-33`, `-28`, `-88`), and the other roles (A1.11). The only Cucumber step file today covers vehicle registration; every step here is new. | Step vocabulary below; no scenario is placed under `app/` |
| F-21 | SLO7 protocol | The "same harness with the key header removed" negative control cannot be relied on: a correct application may avoid duplicates through its own ledger, so 0 duplicates there is not a blind oracle. | Replaced by a control client and an oracle self-test (L.03, L.04); the header-stripping run is informative only (`concurrency-and-isolation.md` §6) (**SPEC**/QA) |
| F-22 | Security | Technician and administrator roles are not isolated by row-level security (cross-organisation scope); the role check is the only guard. | A1.11 and ISO-12 are regression tests for the role check |
| F-23 | Time | No-show deadline for bookings shorter than 15 minutes (XD-09) and the exact instant (`now = start + 15 min`) are open. | PO Q-01/Q-23 answers: stored deadline is `min(start + no-show, end)`, exclusive, with 45-second grace for an admitted in-flight operation |

## Oracles that need human approval

1. Exact deadline instant (released at `start + 15 min`) and short bookings (F-23, XD-09). QA + PO.
2. Staleness at exactly the limit (F-06). PO.
3. Window race winner (F-11) and battery/maintenance between hold and activation (F-10). PO.
4. 404 vs 403 and 409 vs 402 (F-04), one active trip per person (F-13), start after trip ended (F-14). PO.
5. Immediate use after a refusal: booking kept (Q-06 of the spec). PO/Afonso.
6. Substitution ranking with conflicting criteria (F-09). PO.
7. Amount freezing (F-19) and "late return re-reserves" (F-15). PO.
8. The SLO7 protocol and its negative control (F-21), and layer-3 scope (test-mode checks T.01–T.07). QA.
9. Everything that depends on PR #80 being merged (F-01). Team.

## Step vocabulary (new; to be implemented with the story)

The existing step file (vehicle registration) has no steps for bookings, trips, ledger or provider. New families, all provider-neutral unless prefixed *stub*: **clock** (`the clock is fixed at`, `the clock job runs at`), **fixtures** (`organization … has the rules`, `vehicle … is active, "STATE", at hub …, with battery … measured …`, `… has a "CONFIRMED" booking … for … from … to …`), **actors** (`<employee> starts booking`, `… starts an immediate use at hub … for N minutes with idempotency key`, `… sends N identical start requests … synchronised by a barrier`), **provider** (`the payment provider accepts|refuses …`, `the provider reports funds held for N deposit(s) of booking`, `the provider received N requests`), **stub-only** (`the stub holds the answer … until released`, `the stub executes the hold and then …`, `the stub log shows …`), **ledger** (`the ledger holds exactly N entry(ies) of kind … for booking`, `the ledger entry … is recorded as accepted|refused|closed`, `… has status "PENDING"`), **state** (`booking … has status`, `vehicle … has state … and no current hub`, `hub … holds N vehicles`), **lifecycle** (`the application is stopped when …`, `the billing reconciler runs until it has nothing to do`). The provider-neutral provider steps read the stub's counters in CI and the provider's API in the test-mode run, so the same scenario text serves both layers.

## Changes after the author's review fixes (2026-12-13)

Done by the specification fixer, after the designer finished (commit separately from the designer's text so QA can diff); the designer's oracles and expected outcomes were **not** edited.
- Local-only citations removed from this README and the feature header (the "Read" list names versioned sources only).
- Identifier renames: the local tag `@AF-13` became `@Q-06` (the spec's question on a refused immediate use); no contract identifier needed renaming (`requestVoid`/`voidIfHeld` never appeared here).
- **Oracle needs re-approval** (the contract in `contracts/` differs from the oracle; QA and PO decide, nobody edited the oracle):
  1. A3.08 and the oracle-matrix row "immediate use idempotency": expects 422 `IDEMPOTENCY_KEY_REUSED`; the contract says 409 (422 is only for `VALIDATION_FAILED` and BR3's `MAX_DURATION`; one namespace per organization and subject, shared with `POST /bookings`).
  2. A5.04 and the oracle-matrix row "deactivated owner": expects 403 `ACCOUNT_DEACTIVATED`; the contract says a deactivated token gets 403 `ACCESS_DENIED` from the role gate, and 409 `ACCOUNT_DEACTIVATED` only in the race between authentication and the account lock (the code is 409 today on admin routes).
  3. A3.04 asserts only 409; the contract names the code: `OVERLAP` when a candidate failed only on the time conflict (BR1 official text), otherwise `VEHICLE_UNAVAILABLE`. QA may add the code to the oracle (same BR1 correction as Xray WW-111/WW-112/WW-114 of WW-30).
  4. A4.06 (booking already used): the contract now proposes 409 `BOOKING_ALREADY_USED`; the oracle (4xx, nothing created) still holds.
  5. A6.09, C-01, C-02: unchanged; the in-flight grace they probe is Proposed, PO + QA (Q-04).
- SLO7: the spec's contract now uses a control client and an oracle self-test (as F-21 asks) and adds the oracle "cancel or deactivation between `create` sent and `create` answered"; QA to check that a held-`create` variant exists among A8c.06, A8c.08, C-10, C-11.
- Findings routed: F-01, F-02, F-03, F-07, F-12 → spec "Contradictions and gaps"; F-04 → Q-15, Q-20; F-05 → Q-13; F-08 → Q-21; F-11 → Q-04; F-14 → `contracts/trip-start-api.md`; F-21 → `contracts/stripe-usage-and-test-layers.md` §6; F-22 → spec "Actors"; F-23 → Q-01; F-06, F-09, F-10, F-13, F-15, F-16, F-17, F-19 → answered by the PO in Q-23; F-20 → `test-strategy.md`. `traceability.md` follows `oracle-matrix.md` (10 AC Tests plus `-X`).

## Corrections after review (oracle edits proved by the official text)

- **TD-14, A4.01.** Original line: `Then the first response is 201 and the second is 200`, plus `And the second request made no provider request`. Jira WW-87 AC4 requires only one trip and one deposit, so the oracle now asserts "both responses 2xx, same trip identifier, 1 trip, 1 hold". The 201/200 and no-provider-request outcome moved to the new `@contract_proposal` scenario A4.01b (source: `contracts/trip-start-api.md`). QA to re-approve.
- **TD-15, A6.08.** Not an oracle change: new scenario A6.08b forces both orders (start first, release first) so the race cannot pass because one side always wins; A6.08 keeps its text.
- **TD-17.** Harness validity O-4 now also counts "operation executed, answer lost, retry with the same key" occurrences per operation kind. **TD-26.** The C-16 latency bound is marked informational.
- **PO decisions now recorded:** Q-23 answers are in `decisions.md`; A7.03/A7.05 and A1.06 use the stored-deadline/re-reservation rules. Independent QA oracle approval is still pending.

## QA oracle review (2026-12-18)

QA (Nuno Carvalho Costa) reviewed every scenario of this file and of WW-88 against `contracts/`, `decisions.md` and the PO decisions. Drafted with AI assistance (Claude Code); each change cites the source that proves it. Oracle changes, each marked `# QA review 2026-12-18` in the feature file:

1. **A2.06:** row "is not allowed for department" removed. PO Q-13: no department vehicle-type restriction in the MVP.
2. **A3.06:** malformed key examples now break `[A-Za-z0-9_-]{1,64}`; "not-a-uuid" is a valid key under the contract.
3. **A3.08:** 409 `IDEMPOTENCY_KEY_REUSED` (item 1 of "Oracle needs re-approval" above, resolved for the contract).
4. **A5.04:** 403 `ACCESS_DENIED` (item 2 above, resolved for the spec).
5. **A8b.07 / A8b.07b:** a non-test key stops the application at start-up, as T.07 already expected; A8b.07 keeps missing and empty keys (503).
6. **A8b.02 / A8b.02b:** the two provider-5xx rows moved to A8b.02b, whose oracle is per booking (one accepted hold, every other attempt final with no funds), because the provider replays a 5xx for the same key.
7. **O-4** (`concurrency-and-isolation.md`): "retry with the same key" holds for `create`; `confirm` and `cancel` resolve by intent look-up.
8. **A1.06:** at the deadline the refused start leaves the booking `CONFIRMED`; the clock job releases it (A6.01).
9. **F-10** (above): updated to the PO Q-23 decision.
10. **WW-88 AC4 malformed `hubId`:** 422 `VALIDATION_FAILED` (`contracts/rest-trip-end.md`), not 404.

Tag cleanup with no oracle change: `@pending_po` removed from A2.12 (Q-23) and A4.07 (Q-21); X.05 and X.06 need WW-91 (vehicle deactivation and retirement), not WW-28.

Still open after this review: scenarios needing WW-31 (user cancellation: A7.06, A7.07, part of A8c) and WW-118 (overdue) cannot run yet; the Xray split of WW-94/WW-95 is pending. Approval of these oracles is a QA decision recorded on the PR, not in this file.

## Not done

Nothing executed, Gherkin parsed with `io.cucumber:gherkin:43.0.0` (239 pickles, no error), no PICT generation, PICT rows not generated, jqwik and PIT not configured, no Xray import, no commit. The Stripe test-mode scenarios were designed but are intentionally not runnable in this iteration. No credential or real card is referenced; A8b.07 and T.07 describe a live-prefix key without writing one in the file.
