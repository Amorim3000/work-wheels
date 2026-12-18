# Evidence: WW-32 — Report a vehicle fault (first slice)

All runs are local, on the branch head before the first push (2026-12-13). CI evidence is added from the PR.

| Check | Result |
|---|---|
| `FaultReportServiceTest` | 18/18 |
| `TicketServiceTest` (unchanged) | 44/44 |
| Whole backend unit suite (`mvn test`) | 464 tests, 0 failures |
| `OpenApiIT` | 6/6 |
| `FaultReportApiIT` | 10/10 |
| `TicketApiIT`, `TelemetryFaultTicketIT` (regression) | 35/35, 7/7 |
| `AcceptanceIT` (Cucumber) | 69/69 (60 before + 9 new) |
| Frontend lint, `tsc`, vitest, build | pass; vitest 74/74 |
| e2e, isolated stack (`make up ENV=e2e`), whole suite | 82/82, including the 4 of `fault-report.spec.ts` and the authorization matrix with the new route; stack removed afterwards |

## Negative controls (code restored after each)

- Organization check removed from `FaultReportService`: `FaultReportServiceTest` fails 3 of 18 (the AC6 tests). `FaultReportApiIT` still passes, because the locked read in `TicketService.open` runs under the caller's row-level security: the check is the first of two layers, and each layer has a test that sees it.
- Blocking forced to false: `AcceptanceIT` fails 5 of 69 (the four blocking rows of AC2 and AC3).

## Not done

- Xray import (no API key, G-01). The Tests exist (WW-47, WW-173 to WW-177) but have no execution.
- The e2e AC1 and AC5 checks use a stubbed answer, because allocation (WW-13) has no API yet and the e2e stack cannot give the employee's organization a vehicle; AC1, AC5 and AC6 against the real backend are covered by `FaultReportApiIT` and the feature.

## Manual check by the owner (T010), 2026-12-13

Run by Nuno Costa in the browser on the isolated stack (`make up ENV=e2e`, synthetic data, head `7e29f06`), as `marta.oliveira` (employee, Hospital da Ria) and checked as `ines.duarte` (fleet manager). `bike-008` was put in `IN_USE` by SQL, because trips do not exist yet. Reported by the owner: every step behaved as expected.

| Step | Result reported by the owner |
|---|---|
| AC1, AC2: `bike-001`, Brakes, with a note | confirmation with the ticket reference and the vehicle; P1 blocking ticket in the operator list |
| AC2: `bike-002`, cosmetic | P3 ticket, not blocking |
| AC5: `bike-001`, Brakes again | same ticket; the operator list still has one Brakes ticket for `bike-001` |
| AC3: `bike-008` (in use), Brakes | P1 blocking ticket |
| AC6: `bike-004` (other organization), `bike-003` (unallocated), `bike-999` | refused; no ticket for them in the operator list |
| Phone width | the form fits; the owner found the top bar poor on a phone, which is the narrow-phone bar fixed in PR #108 (WW-166), not on this branch's base |

The operator list (screenshot shared by the owner) showed exactly three open tickets: `bike-001` P1 blocking Brakes, `bike-008` P1 blocking Brakes, `bike-002` P3 cosmetic.

## Second slice (T009, 2026-12-18): booking move (AC2) and the owner's notice (AC4)

Local runs on the branch `WW-32-fault-booking-move`, based on `main` at `39f738ef` (after WW-30 #123 and WW-91).

| Check | Result |
|---|---|
| `FaultReportBookingMoveIT` (new; periodic sweep pushed out to 24 h) | 4/4 |
| `AcceptanceIT` (Cucumber, with the new `@AC2` move and `@AC4` scenarios) | 420/420 |
| `VehicleLifecycleApiIT` (withdrawal published once, after commit) | 15/15 |
| Fleet, maintenance, booking and telemetry ITs plus the backend unit suite | 1689 tests, 0 failures |

### Correction after CI (same day): the move runs on its own thread

CI run 50356734007 failed `DashboardConcurrencyIT.ac5…`: many simultaneous blocking tickets each ran the reassignment sweep in their own request thread, after commit but while still holding their connection; the sweep needs another one, and the pool (10) starved ("Connection is not available… active=10, waiting=15"). `VehicleWithdrawnListener` now hands a `BLOCKED` withdrawal to one background thread; requests that arrive while a run is queued share it. Deactivation and retirement (WW-91) keep their synchronous call, unchanged.

| Check (after the correction) | Result |
|---|---|
| `DashboardConcurrencyIT` (the CI failure) | 3/3 |
| `FaultReportBookingMoveIT` (now waits up to 10 s for the move) | 4/4 |
| Fleet, maintenance, booking, telemetry and reporting ITs, `AcceptanceIT`, backend unit suite | 1746 tests, 0 failures |
| Negative control repeated: publication removed | `FaultReportBookingMoveIT` fails 2 of 4 (the move and the repeated-report test), each after the 10 s wait |

### Negative control (code restored afterwards)

- The `VehicleWithdrawn(BLOCKED)` publication commented out of `VehicleService.markUnderMaintenanceUnlessInUse`: `FaultReportBookingMoveIT` fails 1 of 4, `ac2ABlockingFaultMovesTheFutureBookingToAnEquivalentVehicleBeforeTheAnswer` (the booking stays on the faulty vehicle until the next sweep). The other three (in that first version) pass either way: AC4's warning, the cosmetic case and the repeated report do not depend on the new publication.

### Not done

- Xray: the new `@TEST_WW-175` scenario gets its first execution at the next import from `main`.
- No manual browser check of this slice yet: it needs a booking, a colleague's report and the owner's bookings page.
