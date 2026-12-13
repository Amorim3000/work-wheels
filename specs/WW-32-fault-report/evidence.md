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

- Xray import (no API key, G-01) and the split of WW-47 (T002).
- Manual browser check (T010), to be recorded by the owner.
- The e2e AC1 and AC5 checks use a stubbed answer, because allocation (WW-13) has no API yet and the e2e stack cannot give the employee's organization a vehicle; AC1, AC5 and AC6 against the real backend are covered by `FaultReportApiIT` and the feature.
