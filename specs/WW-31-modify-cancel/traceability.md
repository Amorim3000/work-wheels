> Status: PO approved spec and plan on 21 Dec 2026 (after the #192 merge); Nuno (QA) approved the oracles C1–C8 (T002). Xray keys from the WW-46 split (WW-281 to WW-293, created by the PO on 21 Dec) are mapped below (WW-294); nothing has been imported to Xray yet and no Test Run result is claimed. What was implemented and executed, per designed row, is in the section at the end.

# Traceability: WW-31

| n | Proposed Test (Xray key) | AC | Requirements / rules | Scenarios (feature tag, level) |
|---:|---|---|---|---|
| 1 | Free cancel before start releases vehicle and quota: WW-285, from WW-46 sc1 | AC1 | FR-001, FR-002, BR9, BR22, BR2 | Cucumber `@TEST_WW-285` (AC1); integration + API |
| 2 | Valid change is saved: WW-281, from sc2 | AC2 | FR-006..FR-011, D-09, BR19 | Cucumber `@TEST_WW-281` (AC2, valid change); integration + API |
| 3 | Vehicle conflict incl. buffer, swap: WW-284 (umbrella), split into WW-306 and WW-307 | AC2 | FR-007, FR-009, BR1, BR20, BR22 | Cucumber `@TEST_WW-306` (refused with `OVERLAP`) and `@TEST_WW-307` (exact end plus buffer accepted); the atomic swap stays integration + property (JUnit, not imported). Oracle corrected on 21 Dec: a time-only refusal is `OVERLAP` (BR1), not `VEHICLE_UNAVAILABLE` |
| 4 | Quota exceeded leaves original: WW-292 | AC2 | FR-007, BR2, Q6 | Cucumber `@TEST_WW-292` (AC2, quota refusal; PO approved Gherkin on 21 Dec); integration + property |
| 5 | Maximum duration exceeded leaves original: WW-283 | AC2 | FR-007, BR3 | Cucumber `@TEST_WW-283` (AC2, maximum duration); unit + API |
| 6 | Horizon and invalid input rejected: WW-288 (umbrella), split into WW-303, WW-304 and WW-305 | AC2 | FR-006, BR26 first sentence, Q12 | Cucumber `@TEST_WW-303` (start window 5 minutes to 30 days), `@TEST_WW-304` (malformed input) and `@TEST_WW-305` (Q12, unchanged start); unit + API |
| 7 | Extension of a trip in progress: out of I4/MVP, no AC | none | BR26 second sentence (Q2) | no key; historical, not executable (`@out_of_scope @wip`); no Xray Test |
| 8 | In-progress booking refused, "end the trip": WW-287, from sc4 | AC3 | FR-004, BR9 | Cucumber `@TEST_WW-287` (AC3); integration + API |
| 9 | Other user's or organization's booking denied: WW-291, from sc5 | AC4 | FR-012, FR-013 | Cucumber `@TEST_WW-291` (AC4); API security |
| 10 | Cancel replay and 50-way race release once: WW-286, from sc6 | AC5 | FR-002, FR-003, I-4, I-7 | Cucumber `@TEST_WW-286` (AC5); integration + concurrency C1 |
| 11 | Concurrency pairs: WW-293 | AC1, AC2 | cancel/create, change/create, change/quota, change/cancel, swap | no Cucumber scenario (JUnit only, never imported; Xray result NOT_RUN); concurrency |
| 12 | Cancel vs start and no-show; deadline after a change: WW-289 | AC1, AC3 | BR21, FR-011 | no Cucumber scenario (JUnit only, never imported; Xray result NOT_RUN); concurrency (start after WW-87) |
| 13 | Pending deposit reconciliation on cancel: WW-290 | AC1 | FR-015, P-4 | Cucumber `@TEST_WW-290` (AC1, `cancel-pending-deposit.feature`; PO approved Gherkin on 21 Dec); integration with Stripe stub |
| 14 | Deactivation / role removal cancel (port): WW-282 | AC1, AC3 | FR-014, D-10, XD-15b, XD-15c | no Cucumber scenario (JUnit only, never imported; Xray result NOT_RUN); contract + integration. WW-93 (WW-86's Test) covers the admin side |

Requirements without a Jira AC: FR-005 (Q1 approved, in Tests 1 and 14), FR-016 and FR-018 (in Test 1: vehicle in maintenance, hub count), FR-013 (Test 9). Official-text corrections for the QA owner: WW-30's Xray WW-111/WW-112/WW-114 (`OVERLAP`, Q18) and WW-46's wording (Q14).

## WW-46 (umbrella) split

WW-46 has 6 scenarios for 5 Jira ACs (not labelled split-per-AC): sc1 to AC1, sc2 and sc3 to AC2, sc4 to AC3, sc5 to AC4, sc6 to AC5. It names no quota or maximum-duration refusal, no "end the trip instead", no same-organization case and no concurrency. The historical independent design proposed 14 Tests; Q2 excludes slot 7, leaving 13 in-scope Tests (table above); QA decides the split (Francisco as QA owner). Each Test: one AC, outline where values differ, tag `@REQ_WW-31 @TEST_<new key>`. No Xray Test is created or edited by this spec.

## Repository story vs Jira

`doc/content/requirements/user-stories/us11.md` has 7 criteria: 1 to AC1; 2 and 3 and 7 to AC2; 4 to AC3; 5 to AC4; 6 to AC5. Jira is the baseline; the repository text is not edited by this story.

## Executed automation (2026-12-18, local, AI-assisted; not a QA validation)

| Designed row | Automated by |
|---|---|
| 1, 10 | `ChangeAndCancelBookingIT` (cancel, replay, open window), Cucumber `@AC1`, `@AC5`, `ChangeCancelConcurrencyIT` C1 |
| 2 to 6 | `ChangeAndCancelBookingIT` (change, swap, buffer, quota, maximum, horizon, input), `BookingChangeDomainTest`, Cucumber `@AC2` |
| 8 | `ChangeAndCancelBookingIT.aTripInProgressIsNeitherCancelledNorChanged`, Cucumber `@AC3` |
| 9 | `ChangeAndCancelBookingIT` (other person, other organization, roles, CSRF), Cucumber `@AC4` |
| 11, 12 | `ChangeCancelConcurrencyIT` C2 to C14 |
| 13 | `ChangeAndCancelBookingIT` deposit and provider-outage tests (Stripe stub) |
| 14 | `ChangeAndCancelBookingIT` port tests, `BatchCancellationIT`, `BookingCancellationTest` |

Not automated: the full PICT matrix, designed scenarios beyond these (the 85-scenario feature was not executed as written), F5 (process restart), I-2 and I-7 as separate cases.

## Xray mapping and Q12 (WW-294, 21 Dec 2026, AI-assisted, Nuno)

- Each of the 6 executable scenarios of `booking-change-cancel.feature` carries exactly one `@TEST_` key. The old `@AC2` scenario, which checked a valid change and the maximum duration, is split into two (WW-281 and WW-283). It was one scenario under two Tests, and the preflight accepts only one key per scenario.
- Before the later steps below, 7 Tests had no Cucumber scenario (rows 3, 4, 6, 11 to 14). After WW-292, WW-290 and the split of WW-284 and WW-288, only WW-282, WW-289 and WW-293 are JUnit-only. The next sentences describe the first state: those Tests are covered by JUnit tests only. JUnit is never imported into Xray (`doc/content/development/jira-xray.md`), so their Xray result stays NOT_RUN until someone writes a scenario or the PO decides how to record them.
- Q12 (PO, 21 Dec): with the start unchanged, shortening is checked by `theFiveMinuteLeadAppliesToAMovedStartOnly` and lengthening by the new `anUnchangedStartCanBeLengthenedInsideTheFiveMinuteLead`. Negative control: when the lead check also runs for an unchanged start, that test fails with 422 instead of 200.
- Local Cucumber run of the three booking features: 39 scenarios, 0 failures. `xray-preflight.py` on that report: exit 0, 12 Tests mapped. This is a local run with a dummy run identity: no Xray import was done and no Test Run result is claimed. The import runs only from a push run on `main` (D07).


## The seven JUnit-only Tests (state of the first push; now three remain: WW-282, WW-289, WW-293) (WW-294, 21 Dec 2026, AI-assisted, to be decided by the PO and QA)

JUnit is never imported (it would create new Tests), so only a Gherkin scenario under the Test's key can move a Test from NOT_RUN. A scenario that covers only part of a Test must not give it a PASS, so nothing was added without a decision. Per Test:

| Test | Can Gherkin carry it? | What is missing |
|---|---|---|
| WW-292 quota overflow on a change | Yes, one criterion | a step that moves the start of a booking, plus a second department booking. Best first candidate. |
| WW-288 horizon, invalid input, unchanged-start lengthening | Only after a split | three criteria under one key: a scenario for one of them would turn the whole Test PASSED. |
| WW-284 overlap and turnaround refusal or swap | Only after a split | the refusal is expressible; atomic swap is asserted by property and concurrency tests. |
| WW-282 deactivation or role removal cancels bookings | No | it is a port from the iam module; WW-93 covers the admin side. |
| WW-289, WW-293 races and concurrency pairs | No | a race cannot be asserted deterministically in Gherkin; `ChangeCancelConcurrencyIT` is the right level. |
| WW-290 pending deposit reconciliation | Later | needs the Stripe stub steps of WW-87. |

Decision for the PO (Q: "Gherkin or another record?"): Gherkin for WW-292 now and for WW-288 and WW-284 after Nuno splits them; the rest stay NOT_RUN with this reason, or get a human-entered manual execution with evidence. Not checked: whether Xray accepts a Cucumber import on a Test of another Test Type (the type is not readable through the Jira API); Nuno should open one Test in Xray before the first import. The generated traceability matrix (MkDocs page `qa/traceability-matrix.md`, built in CI) lists these Tests as NOT_RUN with a link here.

## Follow-up of the PO decision (WW-294, 21 Dec 2026, AI-assisted; proposals are not decisions)

**Done: WW-292.** The PO approved Gherkin for it. The scenario "A change into an interval the department quota has filled keeps the original booking" shortens the booking to 30 minutes, books an adjacent 30 minutes on another vehicle (quota 1, no overlap, so accepted), then lengthens the first booking into that slot: `409 QUOTA_EXCEEDED` and the booking still lasts 30 minutes. It repeats `extendingIntoAFullSlotIsRefused` at the HTTP level and uses only existing steps. It is a new oracle for QA to review; the Test stays unexecuted in Xray until a push run on `main` imports it. WW-292 is no longer NOT_RUN by design, so six Tests (not seven) stay JUnit-only.

**Applied (QA and PO approved the proposal on 21 Dec): split of WW-288 and WW-284.** Atomic Tests WW-303 to WW-307 were created in Jira with the type of the other atomic Tests and linked to WW-31; WW-288 and WW-284 stay as umbrellas (like WW-44) and are not executed. Mapping: WW-288 (a) to WW-303, (b) to WW-304, (c) to WW-305; WW-284 (a) to WW-306 and (b) to WW-307; (c), the atomic swap, stays JUnit and property level. The scenarios are in `booking-change-cancel.feature` (Cucumber, 93 scenarios of the booking features, 0 failures locally). The original proposal follows. Under one key a Gherkin scenario for one criterion would turn the whole Test PASSED, so a split has to come first.

| Test today | Proposed atomic Tests | Level that fits | Existing automation to point at |
|---|---|---|---|
| WW-288 | (a) a moved start must be a future instant at least 5 minutes ahead and within 30 days inclusive | Gherkin outline over the boundaries (4, 5 minutes; day 30, day 31) | `theHorizonIsThirtyDays`, `BookingChangeDomainTest.refusesAStartThat...` |
| | (b) malformed input names its field and changes nothing (`VALIDATION_FAILED`) | Gherkin outline over bodies | `invalidRequestsNameTheirFieldAndChangeNothing`, `otherFieldsInTheBodyAreNeverApplied` |
| | (c) Q12: with the start unchanged, shortening or lengthening inside the lead is allowed | Gherkin, two examples | `theFiveMinuteLeadAppliesToAMovedStartOnly`, `anUnchangedStartCanBeLengthenedInsideTheFiveMinuteLead` |
| WW-284 | (a) a change into another booking's blocking interval with no equivalent vehicle is refused and the original is unchanged (`OVERLAP`, or `VEHICLE_UNAVAILABLE` for non-time causes; quota wins when both apply) | Gherkin | `theBufferAfterAnotherBookingIsKept`, `theBufferBeforeTheNextBookingIsKept` |
| | (b) exactly end plus buffer is eligible | Gherkin outline at the boundary | same, parameterised |
| | (c) with an equivalent eligible vehicle the change swaps and warns `VEHICLE_CHANGED`, atomically | JUnit and property; Gherkin only for the visible warning | `anEquivalentVehicleTakesOverWhenTheCurrentOneIsTaken`, `ChangeCancelConcurrencyIT` |

Concurrency (WW-289, WW-293: cancel against start, change against create, 50-way cancel) and the property and PICT tests stay at their level: a race is not deterministic in Gherkin, and a property is not an example. WW-284 criterion (a) still carries the open oracle correction (`OVERLAP`, not `VEHICLE_UNAVAILABLE`, for a time-only conflict) that QA must settle before anyone writes the scenario.

**Done: WW-290.** The PO approved Gherkin for it and the WW-87 stubs are reused as they are: `cancel-pending-deposit.feature` starts a trip whose payment answer is lost (`PAYMENT_PENDING`), takes the provider down, cancels, and asserts: answer 200, no call to the provider during the cancel, booking `CANCELLED` and vehicle `AVAILABLE`, exactly one `DEPOSIT_RELEASE` and no `DEPOSIT_CAPTURE` in the ledger, the same after a second cancel, and, once the provider is back and the reconciler has run, no deposit held. Four small steps were added to `TripSteps` (provider unavailable and available again, cancel my booking, settle the pending releases) and three assertions. The scenario sits in its own feature because the tag `@REQ_WW-31` cannot share a file with the WW-87 scenarios. The oracle is the one of the Test (and of `ChangeAndCancelBookingIT.cancellingAStartingAttemptReleasesItsDepositExactlyOnce` and `anUnavailableProviderNeverPreventsTheCancel`), unchanged; the same idempotency key is still checked only by those two JUnit tests. After WW-292 and WW-290, five Tests stay JUnit-only: WW-282, WW-284, WW-288 (until Nuno splits the last two), WW-289 and WW-293.

**Test type in Xray.** Jira does not expose it: the issue shows only `Rank` and `Development` as custom fields, and a JQL on "Test Type" is refused. The Xray Cloud API does, and the repository secrets `XRAY_CLIENT_ID` and `XRAY_CLIENT_SECRET` exist. So `xray-import.yml` has a read-only mode (`mode=check-test-types`, dispatched by hand): it authenticates, runs one GraphQL query for the `@TEST_` keys of the checked-out ref, and prints each type count plus the keys not found or not of type Cucumber. It imports nothing and prints no token or response body. Run [50866968562](https://github.com/Amorim3000/work-wheels/actions/runs/50866968562) (21 Dec 2026, branch of #193, nothing imported): of the 143 `@TEST_` keys in the feature files, all 143 exist in Xray; **35 are of type Cucumber and 108 are Manual**. All 14 keys of WW-29 and WW-31 (WW-281, 283, 285 to 287, 290 to 292, WW-296 to WW-301) are **Manual**. What this means is not decided here: the import sends Cucumber JSON, and whether Xray records it on a Manual Test, or QA must first change the type, is for Nuno to confirm with a first import of one scenario or by reading Xray's own rules. No Test type was changed.


## Approval of the proposals (21 Dec 2026)

On 21 Dec the user reported that QA and the PO approved the proposals above (told to the AI in the session, not recorded elsewhere by the AI): the WW-288 and WW-284 split, the `OVERLAP` oracle, and the three outcomes for the rest: WW-282 (port of iam, covered by WW-93 on the admin side), WW-289 and WW-293 (races) stay NOT_RUN with the reason in the table above. Xray Test type (all WW-29/31 Tests Manual, WW-303 to WW-307 created with the same default type) is still to be confirmed by a first import of one scenario.
