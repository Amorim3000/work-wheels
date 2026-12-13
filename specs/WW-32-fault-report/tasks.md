# Tasks: WW-32 — Report a vehicle fault

**Input:** [spec](spec.md), [plan](plan.md). A task is ticked only with evidence in [evidence.md](evidence.md).

- [x] T001 Spec from the Jira text read on 2026-12-13 (six criteria), decisions W32-D1 to W32-D3.
- [ ] T002 Xray: split the umbrella Test WW-47 per criterion (owner, in Jira), then add the `@TEST_` tags to the feature.
- [x] T003 Shared priority rule `FaultPriority` (W28-D1), telemetry delegates to it.
- [x] T004 `FaultReportService` with the organization check, and its unit tests (AC1, AC2, AC3, AC5, AC6).
- [x] T005 Route, security rule and error mapping; `FaultReportApiIT`.
- [x] T006 Cucumber feature `fault-report.feature`.
- [x] T007 Employee form in "My mobility"; vitest and e2e tests.
- [ ] T008 Product Owner decisions W32-D1 to W32-D3 (and W28-D1).
- [ ] T009 Booking move (AC2) and the owner's notice (AC4), after WW-91 and WW-30.
- [x] T010 Manual check in the browser by the owner (2026-12-13, see evidence).
