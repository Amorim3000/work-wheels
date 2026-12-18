# WW-24 — Handoff (2026-12-12)

Status: the part that does not depend on booking is implemented, in review (PR #115, draft). **Not approved.**

## Process deviation

Implementation started while the specification still lacked the independent approval of §2.3 of the Quality Manual. The implementer authorized it on 2026-12-12. No approval is claimed; PR #115 stays draft and the Quality Manual was not changed.

## Base

The branch merges `WW-91-integration-base` (#121), which joins the two development stacks (WW-22, WW-23, WW-26, WW-117 among them). It is an **integration** dependency only: WW-24 does not depend on WW-91 and nothing depends on WW-24. #121 is not meant to be merged into `main`; WW-24 reaches `main` after its producers do.

## What works

- `GET /api/v1/department-usage`: Client Manager only, organization from the membership, one read-only REPEATABLE READ transaction per section, no locks, no cache, no tables.
- Every department with configured and effective quota (from WW-23, never recomputed), state and percentage; periods in Europe/Lisbon; clipping and counting of trips.
- The "Department usage" panel of the client area, with presets and a custom range.

## What does not exist yet

- **No booking source.** In the running application both sections are `available: false`. Counts, vehicle-hours and trips are exercised only with test doubles (`DepartmentUsageQueryTest`, `DepartmentUsageApiIT`) and unit fixtures.
- So AC1, AC2, AC3 and AC4 are **not demonstrated**, and the view was never compared with booking's enforcement (T012). AC5 is shown for departments and quotas, not for booking figures.
- The adapter for [the proposed booking reads](contracts/booking-reads.PROPOSED.md).
- SLO5 (WW-164): the k6 scenario exists, nothing was measured.

## Provisional, waiting for a decision

PO-24-1/XD-22 (what counts), PO-24-2 (measure and convention), PO-24-3 (zone, presets, default), PO-24-4 (labels), XD-19 (Recovered excluded). The preset bounds chosen in the UI: "Last 7/30 days" and "This month" include today.

## Deviations from the plan

- The organization does **not** come from `TenantContext.current()` as the plan said: that is a database scope and is cross-organization for operator roles. `iam` resolves it from the Client Manager membership (`ReportingAccess.MANAGED_ORGANIZATION`), also for a caller with an operator role.
- Booking is consumed through ports in `reporting/domain` instead of `booking.api` types, because any class under `booking` triggers the architecture rule that requires `PersonBookingsPort` to be implemented.
- The trip read takes `actualEnd >= from` (the plan's `>` would lose a trip ending exactly at the start).

## Evidence

Run locally on `3d51988`, 2026-12-12:

- `make verify`: 763 unit, 822 integration and Cucumber, 206 frontend tests, no failures.
- `make e2e`: 112 of 112.
- Reviews: two read-only AI subagents (no defect found in this story) and one Codex run, whose only finding is the missing booking source.

## AI assistance

Implementation, tests and documents written with an AI assistant (Claude Code) under the author's direction, with independent AI reviews. Human review of the specification and of the code is still pending.
