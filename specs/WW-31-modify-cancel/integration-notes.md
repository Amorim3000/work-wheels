# WW-31 — upstream reuse and integration review (2026-12-18)

**Status:** source inspection only; proposed implementation approach, not an approved plan or test result. AI-assisted (ChatGPT). No product source, Java, migration, CI policy, Jira or Xray changes. See [review-questions.md](review-questions.md) for recorded PO decisions and outstanding confirmations.

## Verified baseline

| Ref | SHA inspected | Status |
|---|---|---|
| main | `398cc349f0f8befe977c16c9bfdcb5e6978e2113` | no booking module yet; WW-105, WW-23, WW-22 and WW-86 foundation merged |
| [WW-30-booking / #123](https://github.com/Amorim3000/work-wheels/pull/123) | `20191f759b02bbda6031c444819ae00ad5858349` | open; conflicts with main, author-side verification is not integrated CI |
| [WW-87-88-implementation / #162](https://github.com/Amorim3000/work-wheels/pull/162) | `40711785b09e535a952e5a61879dc92ed006f6cd` | draft implementation, not merged; full integration/E2E reruns and independent QA pending |
| WW-31-modify-cancel before this documentation change | `8f544f9bd884c227e20ad906148aedc83468463f` | 6 docs-only commits, 326 behind main |

The older spec-only PRs #125/#126 are not the code source. Do not copy entire modules from them or cherry-pick arbitrary implementation commits. No merge or rebase is performed by this review.

## Reuse matrix

Paths are relative to `app/backend/src/main/java/pt/ua/workwheels/` on the inspected branch.

| Need | Existing code | WW-31 delta |
|---|---|---|
| Booking domain | WW-30 `booking/domain/Booking.java`: immutable record, `cancel(now, reason)` and `swapVehicle` | Implement atomic `reschedule` (one version increment). Keep domain cancel transition; guard replay in service (existing `cancel` requires CONFIRMED). No separate aggregate. |
| Timing and request validation | WW-30 `BookingRequestPolicy`, `BookingDeadlines`, `BookingInterval` | Compose partial PATCH fields under locked booking; use shared duration/horizon/deadline logic. WW-30 now enforces +5 min minimum future lead, inclusive, and allows immediate create. WW-31 disallows immediate PATCH; clarify whether an unchanged start in the last five minutes can be edited (Q12). Do not silently add an unapproved restriction. |
| Availability and ranking | WW-30 `AvailabilityService.toVehicleFacts`, pure `Availability.assign`, `RefusalClassifier`, `VehicleSelector.rank` (BR20 rev 2) | Extend existing facts builder and its queries with optional excluded booking id; current vehicle retained if admissible, otherwise use existing rank. Exclude self from blocked intervals, previous-booking gap and quota queries. Current signatures have no exclusion parameter. No duplicate ranking/SQL. |
| Quota | WW-30 `BookingStore.overlappingQuotaIntervals`, `QuotaPolicy.admits`, `UseRulesApi.lockQuota`, `CreateBooking` | Shared overload with self exclusion, contained-interval exemption Q6; department from booking, not current membership. Keep account → org → department → booking → vehicles order for PATCH. |
| Persistence | WW-30 `JdbcBookingRepository`: `findByIdForOwner`, `lockByIdForUpdate`, `insertWithSavepoint`, `updateVehicleWithSavepoint` | Add owner-scoped locking query and conditional single-row reschedule with savepoint/fallback; use existing table and physical exclusion constraint, not a second booking table/migration. On every refusal preserve original row/version. |
| REST | WW-30 `BookingController` currently create/list/detail; shared response and exceptions | Add PATCH and POST cancel (same controller or adjacent controller reusing response/mapping). No frontend in I4. Check actual security matcher/CSRF rules, CORS if relevant. |
| Person cancellation | WW-30 `BookingCancellation.cancelAllOf`, `PersonBookingsAdapter`; #162 extends cancellation with trip attempt, fleet and billing | Add `cancelOne` alongside batch, extract one shared transition/effects path while preserving batch lock-by-type ascending. Keep USER vs PERSON_UNAVAILABLE reason distinct; #162 `cancelConfirmed(id, now)` hardcodes PERSON_UNAVAILABLE; extend existing method, do not duplicate SQL. |
| Trip state | #162 `TripStore.findByBooking`, `lockByIdForUpdate`, `TripReads.productTripStatusOfBooking` returns Optional<String> | Reuse existing trip read; obtain actual trip id for in-progress refusal from TripStore under correct lock. No new trip status/service. |
| Vehicle release | #162 `fleet/api/VehicleHubs.releaseReservation(UUID)` (not FleetApi as original draft assumed) | Reuse tolerant public fleet operation, lock old/affected vehicles before booking writes; check under lock whether another open booking needs reservation. |
| Deposits | #162 `billing/api/Deposits.requestRelease`, `ReleaseReason.BOOKING_CANCELLED`, `DepositsService.requestRelease` MANDATORY | Already queues once for PENDING or SUCCEEDED hold, no Stripe call (`ON CONFLICT (trip_id, kind) DO NOTHING`), so reuse existing API/reconciler. For owner cancel, fail STARTING attempt and enqueue BOOKING_CANCELLED before commit/200 (Q19). No second ledger/provider client. |

## Important integration risks, not proven defects

- #162 batch implementation currently loops: fails STARTING attempts, calls `cancelConfirmed` before `fleet.releaseReservation`, then queues releases (START_FAILED reason). It does not visibly lock **all affected vehicles before booking writes** or check another open booking before releasing. Audit and coordinate with WW-87/88 owner before extracting shared cancellation logic; preserve I1/I2 lock guarantees and add PostgreSQL regressions, not a blind copy. Do not weaken existing tests.
- #162 `TripReads.productTripStatusOfBooking` only returns status; use the existing trip store for id, not a duplicated projection. Check terminal status and requested error mapping (Q13).
- Q5 / XD-09: PO approved the accepted-condition snapshot; current-change admission and exact re-snapshot fields need agreement with WW-30. Departmental type eligibility is excluded in MVP ([#111 PO decision](https://github.com/Amorim3000/work-wheels/pull/111#issuecomment-7697012157)); remove stale deny-list assumptions, not live operational checks.
- Align WW-30 BR20 rev 2 and +5-minute lead decision with WW-31; only the timing policy for already existing unchanged starts needs clarification, not a new independent selector or validator.
- QA must independently approve changes to the historical test design. Reuse shared step definitions, fixtures, and existing contract tests; keep WW-31-specific self-exclusion, no-op/rollback, concurrent cancel/change/create/deactivation, deposit and owner/tenant coverage. Historical extension/deny-list scenarios are excluded, not evidence.

## Proposed sequence

1. Obtain independent spec/plan and QA oracle approval; confirm Q9–Q13 and the unchanged-start lead-time edge with owners. Record current upstream SHAs at implementation time.
2. Keep WW-31 docs branch based on main until integration base is agreed. Once WW-30 merges, bring current main into WW-31 with a normal merge (no force-push), run checks, inspect migration/port compatibility. Coordinate with #162 rather than making duplicated billing/fleet changes. If a temporary composition is needed, use isolated scratch worktree only, no merge to main; record exact SHAs and integration-only changes. Team reviewers decide the actual integration order.
3. Build owner cancel (AC1/AC5) using the existing cancellation service; integrate STARTING/active-trip and deposit path with #162. Add test for cancel vs deactivation (no account lock on cancel).
4. Build PATCH (AC2), extracting self-exclusion support in shared queries/facts, reusing current selector/admission rules and version/savepoint semantics.
5. Ownership/tenant/active-trip protection (AC3/AC4), concurrent operations and real PostgreSQL, then make verify and relevant E2E; Xray split/import by QA with genuine evidence. Human review and acceptance remain mandatory.

No feature implementation, test run, or branch composition was performed by this review.

## Verification of the integration risks (2026-12-18, AI-assisted: Claude Code)

Run on a throwaway detached checkout of `WW-87-88-implementation` at `40711785`, real PostgreSQL (Testcontainers). The two probe tests were not committed to any branch. Result: 2 run, 2 failed, so both risks are **confirmed defects** in `BookingCancellation.cancelAllOf` on #162. Owner of the fix: WW-87/88. Neither is fixed here.

| Probe | Set-up | Expected | Observed |
|---|---|---|---|
| Release of another person's reservation | A colleague's booking of vehicle V is in its open window (V `RESERVED`); the person being deactivated has a booking of V tomorrow; call `cancelBookingsWithoutTrip` | V stays `RESERVED` | V becomes `AVAILABLE` |
| Deadlock | The person has two bookings whose id order is the reverse of their vehicle id order; a second transaction locks the two vehicles in ascending id order (the statement create uses), taking the second while the batch waits for the first | both commit | PostgreSQL `deadlock detected` (the victim in this run was the second transaction) |

Consequence for WW-31: `cancelOne` must not reuse the batch loop as it is. The shared step needs all bookings locked ascending, then all vehicles ascending, then the writes, and a release only when no other `CONFIRMED` booking of the vehicle has `start_at <= now`.

## Further findings on the same date

- #162 does not contain the last WW-30 commits (`12ddb510` to `20191f75`). Among what differs: the 5-minute minimum lead in `BookingRequestPolicy` and the newer BR20 ranking in `VehicleSelector`. Building `ChangeBooking` on #162 alone would use the older rules.
- A trial merge of the two heads (`git merge-tree`) reports content conflicts in `VehicleWithdrawnListener`, `BookingController`, `ReassignmentSweep`, `CucumberSpringConfiguration`, `app/compose.yml` and `app/frontend/src/api.ts`.
- The last row of the approval table in `spec.md` ("Q1–Q22 | Approved: yes (A)") contradicts `review-questions.md`, where Q9 to Q13, Q15(b), Q16, Q21 and Q14/Q22 are still open. Treat those as open until their owners answer.

## Integration as built (2026-12-18, AI-assisted: Claude Code)

The sections above were written before the implementation; this one records what was done.

1. `WW-31-integration-base` = `WW-87-88-implementation` `40711785` + merge of `WW-30-booking` `20191f75` (merge `efc94ca0`). Temporary and never merged into `main`; no colleague branch was modified. Conflicts were resolved in `VehicleWithdrawnListener`, `BookingController`, `ReassignmentSweep`, `CucumberSpringConfiguration`, `app/compose.yml` and `app/frontend/src/api.ts`. `mvnw verify` on this composition passed before WW-31 code was added.
2. `WW-31-modify-cancel` merges that base (`1be1c364`) and adds its own commits. PR #124 is stacked on the base so its diff shows only WW-31.
3. Real integration order (to agree with the team): WW-30 (#123), then WW-87/88 (#162), then WW-31. After each merge, bring `main` into this branch, retarget the PR to `main` and re-run the checks. The integration base branch is then deleted.
4. Both defects above are fixed **here**, in commit `6afdd545`, with `BatchCancellationIT`. The owner of #162 may prefer to take the fix into that branch; in that case drop it from WW-31.
