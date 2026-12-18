> Status: Draft / Pending independent approval. Approver: none. Matches [test-design/oracle-matrix.md](test-design/oracle-matrix.md) (85 scenarios, 14 proposed atomic Tests). Test status: **designed** only; nothing implemented, executed, approved or imported to Xray. Xray keys are those existing in Jira on 2026-12-13 (read-only); no key is invented. `TBD-new (split of WW-46)` marks a Test that does not exist yet; the feature tags it `@TEST_TBD-new-split-of-WW-46-<n>`. These placeholders are for test design only: QA creates the real Tests and every tag is renamed to its key before the file is copied under `app/`; `xray-preflight.py` needs real keys before merge to main.

# Traceability: WW-31

| n | Proposed Test (Xray key) | AC | Requirements / rules | Scenarios (feature tag, level) |
|---:|---|---|---|---|
| 1 | Free cancel before start releases vehicle and quota: TBD-new (split of WW-46), from WW-46 sc1 | AC1 | FR-001, FR-002, BR9, BR22, BR2 | `@TEST_TBD-new-split-of-WW-46-1`; integration + API |
| 2 | Valid change is saved: TBD-new (split of WW-46), from sc2 | AC2 | FR-006..FR-011, D-09, BR19 | `@TEST_TBD-new-split-of-WW-46-2`; integration + API |
| 3 | Vehicle conflict incl. buffer, swap: TBD-new, from sc3 | AC2 | FR-007, FR-009, BR1, BR20, BR22 | `@TEST_TBD-new-split-of-WW-46-3`; integration + property. Oracle correction pending (QA): time-blocked refusal is `OVERLAP` (BR1), the matrix says `VEHICLE_UNAVAILABLE` |
| 4 | Quota exceeded leaves original: TBD-new | AC2 | FR-007, BR2, Q6 | `@TEST_TBD-new-split-of-WW-46-4`; integration + property |
| 5 | Maximum duration exceeded leaves original: TBD-new | AC2 | FR-007, BR3 | `@TEST_TBD-new-split-of-WW-46-5`; unit + API |
| 6 | Horizon and invalid input rejected: TBD-new | AC2 | FR-006, BR26 first sentence | `@TEST_TBD-new-split-of-WW-46-6`; unit + API |
| 7 | Extension of a trip in progress: out of I4/MVP, no AC | none | BR26 second sentence (Q2) | `@TEST_TBD-new-split-of-WW-46-7`; historical, not executable (`@out_of_scope @wip`); no Xray Test |
| 8 | In-progress booking refused, "end the trip": TBD-new, from sc4 | AC3 | FR-004, BR9 | `@TEST_TBD-new-split-of-WW-46-8`; integration + API |
| 9 | Other user's or organization's booking denied: TBD-new, from sc5 | AC4 | FR-012, FR-013 | `@TEST_TBD-new-split-of-WW-46-9`; API security |
| 10 | Cancel replay and 50-way race release once: TBD-new, from sc6 | AC5 | FR-002, FR-003, I-4, I-7 | `@TEST_TBD-new-split-of-WW-46-10`; integration + concurrency C1 |
| 11 | Concurrency pairs: TBD-new | AC1, AC2 | cancel/create, change/create, change/quota, change/cancel, swap | `@TEST_TBD-new-split-of-WW-46-11`; concurrency |
| 12 | Cancel vs start and no-show; deadline after a change: TBD-new | AC1, AC3 | BR21, FR-011 | `@TEST_TBD-new-split-of-WW-46-12`; concurrency (start after WW-87) |
| 13 | Pending deposit reconciliation on cancel: TBD-new | AC1 | FR-015, P-4 | `@TEST_TBD-new-split-of-WW-46-13`; integration with Stripe stub (after WW-87) |
| 14 | Deactivation / role removal cancel (port): TBD-new | AC1, AC3 | FR-014, D-10, XD-15b, XD-15c | `@TEST_TBD-new-split-of-WW-46-14`; contract + integration. WW-93 (WW-86's Test) covers the admin side |

Requirements without a Jira AC: FR-005 (Q1 approved, in Tests 1 and 14), FR-016 and FR-018 (in Test 1: vehicle in maintenance, hub count), FR-013 (Test 9). Official-text corrections for the QA owner: WW-30's Xray WW-111/WW-112/WW-114 (`OVERLAP`, Q18) and WW-46's wording (Q14).

## WW-46 (umbrella) split

WW-46 has 6 scenarios for 5 Jira ACs (not labelled split-per-AC): sc1 to AC1, sc2 and sc3 to AC2, sc4 to AC3, sc5 to AC4, sc6 to AC5. It names no quota or maximum-duration refusal, no "end the trip instead", no same-organization case and no concurrency. The historical independent design proposed 14 Tests; Q2 excludes slot 7, leaving 13 in-scope Tests (table above); QA decides the split (Francisco as QA owner). Each Test: one AC, outline where values differ, tag `@REQ_WW-31 @TEST_<new key>`. No Xray Test is created or edited by this spec.

## Repository story vs Jira

`doc/content/requirements/user-stories/us11.md` has 7 criteria: 1 to AC1; 2 and 3 and 7 to AC2; 4 to AC3; 5 to AC4; 6 to AC5. Jira is the baseline; the repository text is not edited by this story.
