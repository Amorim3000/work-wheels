# Tasks: WW-28 — React to telemetry faults

**Input:** [spec](spec.md), [plan](plan.md). A task is ticked only with real evidence.

## Phase 0 — Agreement
- [x] T001 Decisions E2 and W28-D2 recorded (owner, 2026-12-11).
- [ ] T002 [HUMAN] Split umbrella Xray Test WW-43 into one Test per criterion (AT-US08-AC1 to AC7, drafted in the owner's import files). Cucumber scenarios are added once the keys exist; no key is guessed.
- [ ] T003 [HUMAN, PO] Confirm W28-D1 (priority by category) and decide W28-D3 (AC6 thresholds).
- [ ] T004 Reviewer approves spec and plan.

## Phase 1 — First slice (AC2 without the booking move, AC3, AC4, AC5, AC7)
- [x] T005 Outbox migration, ports and adapter; `TelemetryService` records faults.
- [x] T006 `TelemetryFaultTickets` and its background runner.
- [x] T007 Unit and integration tests, negative control.
- [ ] T008 Cucumber scenarios with `@TEST_` keys (after T002).

## Phase 2 — Blocked
- [ ] T009 AC1: organization minimum battery (needs WW-23) and not offered in search (needs WW-30).
- [ ] T010 AC2/AC3 booking move to an equivalent vehicle, exactly once (needs WW-30).
- [ ] T011 AC6 alerts (needs W28-D3; movement without a trip needs WW-31).
