# Independent AI review — WW-29

Two reviews: the first one below, from the session that wrote the code, and a later audit in a separate session. The audit found that the first had missed two defects and that its tests were weak, so read the audit first.

## Audit of 2026-12-16 (Claude Code, Opus 5.5)

The audit read the code and broke nine rules on purpose before it read the records of the implementation session. The user then asked the same session to correct what it found, so the corrections have **not** been reviewed by anyone else yet.

| # | Finding | Correction | Shown by |
|---|---|---|---|
| F1, blocker | Empty searches held one connection and asked for a second: 12 at once stopped for 30 s | alternatives are computed after the first transaction ends | `SearchConnectionPoolIT`, `SearchConnectionUseTest` (RED and GREEN commits) |
| F2, high | No next free start when quota and vehicle free up at different times | both limits in one ascending walk; in the shared service, also for the 409 of booking | `NextFreeStartTest`, `NextFreeStartAfterRefusalIT` |
| F3, high | Nine broken rules passed the suite | all detected now, with ten more | [negative controls](test-design/negative-controls/README.md), [mutation testing](test-design/mutation-testing.md) |
| F4, high | PICT rows: 3 of 267 eligible, faults masked each other, the oracle shared code with the fixture | two new models, independent oracle, every row as real search and real booking | [results](test-design/results/README.md) |
| F5, high | T025, T030 and T040 had disappeared from the tasks | original ids restored, work done | [tasks.md](tasks.md) |
| F6, high | An expected value was changed to match the output, and quota with bookings was never tested | quota tested one booking at a time and by the oracle | `AvailabilityApiIT`, `AvailabilityAgreementIT` |
| F7, medium | Inventory compared only with itself | recording of `20e7711` | `InventoryGoldenMasterIT` |
| F8, medium | A scenario said that a start equal to the current instant acts as `now` (against RQ-22) | scenario and design corrected; later the same day the PO decided that this start *is* immediate, so both were changed again | feature files |
| F9, medium | k6 counted 404 and 422 as success and checked no structure | every answer compared with the expected one | [performance](test-design/performance/README.md) |
| F10, medium | Evidence in `/tmp`, composition not reproducible | pinned `compose.sh`, evidence in this folder | [composition](composition/README.md) |
| F11, medium | Pull request text out of date, nothing pushed | branch pushed and the text of PR #122 rewritten on 2026-12-16, on the PO's instruction | PR #122 |
| F12, medium | No sign of test-first in the history | separate RED and GREEN commits for every defect corrected here; older history was not rewritten | `git log` |
| F13, low | The 150 ms limit used the wall clock | corrected first with a monotonic clock; later the same day the PO removed the limit (RQ-21) | `AlternativesCompletionTest` |
| F14, low | Hubs at the same distance ordered by name | by id, as RQ-12 says | `NearestHubsTest` |
| F15, low | A test name promised more than a mock proved | replaced by tests of the behaviour | `SearchDecisionTest` |

Found while correcting:

| Defect | State |
|---|---|
| Search and booking never worked from the web application: the browser session has no `Jwt` | corrected in both; booking side in the shared patch |
| A technical failure reached the client as 403, because `/error` is denied | corrected for the search (500 `INTERNAL_ERROR`); the other controllers still have it. **Owner of security** |
| Bookings made at a hub the vehicle has left were ignored in the next free start | corrected |
| Reads of `booking` grew with the history | corrected, V23 |
| A wrong duration hid a past or too late start (FR-002) | corrected |
| The list and its alternatives are read in two transactions, so a change between them can show in one only | accepted for advice data; documented under C-5 |
| The reassignment sweep (WW-30) ran in the middle of two tests that measure telemetry reads and connections | background jobs are off in the search tests |
| Three WW-30 expectations still followed BR20 revision 1, and its new acceptance steps failed on the composed tree | corrected here and in the shared patch. **WW-30** |
| Telemetry is read vehicle by vehicle | not changed. **Owner of telemetry** |

## First review, 2026-12-15

Reviewer: independent Codex subagent, 2026-12-15. This is advisory and does not replace human approval. Dispositions below are by the implementation author; verify them against the final code and test evidence.

| Finding | Severity | Evidence | Disposition | Verification |
|---|---|---|---|---|
| Internal vehicle UUID exposed | P1 | `SearchAvailability.Vehicle` | Accepted; removed `id` from public result | Isolated-composition `AvailabilitySearchIT` passes; DTO serialization assertion included (17 integration tests total) |
| Form field errors discarded; no booking handover | P1 | `api.ts`, `Availability.tsx`, `Bookings.tsx` | Accepted; preserved validated `fields`, rendered them by inputs, wired prefill into booking form | `make frontend-build`: 22/22 Vitest tests, TypeScript and Vite build pass; full isolated E2E 123/123 passes, including booking handoff |
| Incomplete AC and tenant integration coverage | P1 | `AvailabilitySearchIT` | Accepted; added full field/time boundaries, access-role negatives, hidden vehicle/hub, same 404 for foreign/unknown hubs, and RLS no-scope negative control | Latest isolated targeted suite passes 17/17 `AvailabilitySearchIT`; 19 unit methods pass |
| Duplicate telemetry read | P2 | `SearchAvailability.search` | Accepted; carried `observedAt` in WW-30's shared `BatteryFacts` and mapped from one batch | Shared-domain tests and isolated availability integration suite pass; source confirms a single batch read |
| Alternative buttons did not search | P2 | `Availability.tsx` | Accepted; button now launches a new search with the selected start/hub | Frontend suite passes; full isolated E2E 123/123 passes, including the empty-state retry |
| Stale department type eligibility text | P2 | spec, contract, test design | Accepted; corrected requirements and affected scenarios to reflect no department eligibility in MVP | Strict `make docs-build` passes; `rg` audit is included in final closeout |
| Results could be handed to booking after form values changed | P1 | `Availability.tsx` | Accepted; bind actions to exact searched hub/type/start/duration snapshot and require re-search after edits | Unit regression test passes; full isolated E2E 123/123 passes with edit → hidden handoff → re-search → handoff |

### Status of the first review

All accepted code dispositions above have targeted passing local evidence. The latest full integration suite and Playwright/axe execution are isolated-composition checks, not checks against the exact branch (which still lacks several dependency APIs). Review remains advisory; human code review and QA sign-off are pending.
