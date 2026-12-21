# Handoff: WW-89 — My trips and charges dashboard

Author handoff following [qa/handoff-contract.md](../../qa/handoff-contract.md). Facts only. The independent human review and QA verification are **pending**; nothing here is an approval.

## Process deviation (recorded, not resolved)

The spec and plan are **not approved** (QA Manual §2.3; tasks T003 and T004 are open). On 2026-12-19 Nuno Costa, the story's assignee, authorized the agent to implement WW-89 before that approval, following the WW-117 precedent (`specs/WW-117-technical-metrics/handoff.md`). The PR stays a **draft** and must not be merged until the PO approves the spec and plan. If the PO changes them, the code follows the approved version. This authorization is not an independent approval and does not waive the QA Manual.

## 1. Input and scope

- **Jira key / branch / PR:** WW-89 / `WW-89-implementation` / draft PR (see the PR for the head SHA). Base: `main` at `2691e726`. The spec folder carries the #175 recheck, so the two PRs have identical changes in `specs/WW-89-user-dashboard/{spec,plan}.md`.
- **Input:** `spec.md` and `plan.md` (draft, not approved), Product Specification FR-U6 and §2.5 N3 (checked on 19 Dec), PO decisions Q-02 to Q-04 of 17 Dec.
- **Implemented (plan part 1 and T020):**
  - booking: `TripReads.activeTripViewOf` (reuses `TripReadService`, so the WW-88 return-by and warnings are not repeated) and `TripReads.completedHistoryOf` (`COMPLETED`, `RECOVERED` only, filtered in SQL before the limit, keyset `(actual_start DESC, id DESC)`); `booking.api.MyBookings.upcoming` (Q-05 proposal).
  - billing: `billing.api.TripCharges.summaryOf`, one query per page, `OVERTIME` and `DEPOSIT_CAPTURE` only.
  - reporting: `MobilityQuery`, the pure `ChargeLine` rule, the HMAC cursor `MobilityCursors` (key `work-wheels.reporting.cursor-key`, random per start when unset), `GET /api/v1/me/mobility` and `GET /api/v1/me/trips?cursor=` (`EMPLOYEE` only, 400 `INVALID_CURSOR`).
  - frontend: `MyMobility` replaces the "Available vehicles" placeholder in `/app/employee`; `mobilityFormat.ts`.
  - Xray Tests WW-267 to WW-272 (T005) and `features/reporting/my-mobility.feature` tagged with them.
  - tests: `MyMobilityIT`, `MobilityCursorsTest`, `ChargeLineTest`, `mobilityFormat.test.ts`, `app/e2e/tests/my-mobility.spec.ts`; route rows in `RouteRegistry`; `ReportingArchitectureTest` now also forbids booking and billing internals.
- **Left out:**
  - T021 (acceptance of real WW-118 charges), T031 (k6 SLO5).
  - ADR 0012 and `completed-trip-facts.md` amendments (T006, team).
- **Choices for the reviewer (also in the AI log, §20):**
  - "Upcoming" = `CONFIRMED` bookings whose start is in the future: PO decision Q-05 (19 Dec, #175). The first draft used "not ended"; changed the same day.
  - An `OVERTIME` row shows its amount in any state but `CLOSED`; a capture is "kept" only when `SUCCEEDED`, "in progress" when `PENDING` or `FAILED`, and hidden when `CLOSED`.
  - The active trip stays with `TripReadService` (WW-88); the existing "Trips" panel below still ends the trip.

## 2. Verification

| Command | Result |
|---|---|
| `./mvnw verify -Dit.test=MyMobilityIT` (Testcontainers PostgreSQL) | PASS 6/6 |
| `./mvnw verify -Dit.test='RouteCoverageIT,AccessMatrixIT,ExistenceHidingIT,MyMobilityIT'` | PASS 1659/1659 |
| unit: `ChargeLineTest`, `MobilityCursorsTest`, `TripQueryServiceTest`, the ArchUnit suites | PASS |
| `npm test` and `npm run build` (frontend) | PASS 321/321; build OK |
| `npx playwright test --list tests/my-mobility.spec.ts` | 3 tests listed (parses) |
| full `./mvnw verify` (other Maven runs sharing the machine) | unit 1418/1418; integration and Cucumber 3536/3537: one failure in `TripDeadlineRaceIT` (not WW-89 code), which then passed alone twice (8/8); AI log W89-F-06 |
| `./mvnw verify -Dit.test=AcceptanceIT -Dcucumber.filter.tags=@REQ_WW-89` (`features/reporting/my-mobility.feature`, real start and end of a trip) | PASS 5/5 |
| `npm run lint` (frontend) | PASS |
| `make e2e` | `make e2e BASE_PROJECT=ww89 PORT_OFFSET=70`: 179/179 PASS, including the 3 tests of `my-mobility.spec.ts` (360 px, desktop, empty state; axe); the stack was removed afterwards |

Negative controls (each applied, run with `MyMobilityIT`, then reverted; `git diff` confirmed the revert):

| Protection removed | Result |
|---|---|
| `completedHistoryOf` replaced by the existing `historyOf` (active and overdue trips in the history) | 3 of 6 tests fail: the main scenario, the overdue trip and the pagination walk |
| Owner filter removed from the completed-history query (`subject=? OR true`) | the privacy test fails |

## 3. Evidence, risks and decisions

- **Risks:**
  - Q-01 and Q-05 were decided by the PO on 19 Dec as proposed. `MyBookings` and `TripReads.activeTripViewOf` are new booking API that Afonso owns and should still review in code.
  - A booking whose start time has passed but has not been started is in neither "Active trip" nor "Upcoming" (consequence of Q-05); the existing Bookings panel still lists it.
  - The cursor key is random per start unless configured, so a restart or two backend instances make open cursors fail with 400 (the page then asks to reload). Set `work-wheels.reporting.cursor-key` in a multi-instance deployment.
  - The query-count check for the charge read was not written (one query by construction).
- **AI assistance:** Claude Code (Opus 5.5) wrote the code, tests and documents. Every test value comes from the spec's fixture rules, written before the run. The access matrix, which a person wrote earlier (WW-85), found one defect of the agent's (AI log W89-F-01).

## 4. Sign-off

- **Author handoff:** completed on 2026-12-19 (head SHA in the PR).
- **Independent review / QA verification:** pending (a human reviewer decides; never filled in by the author or an agent).
