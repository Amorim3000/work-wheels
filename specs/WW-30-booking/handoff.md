# WW-30 review-correction handoff

Updated 2026-12-16 for the independent review of PR #123 at `99f8538ad819ae641cc1ce7018669fcf6191a0c1`. The complete finding-by-finding record is [review-disposition.md](review-disposition.md).

## Product decisions

- **BR20 revision 2:** the PO revoked the 2026-12-16 decision that let one eligible long-gap vehicle switch the global ordering. Eligible candidates are split at a fixed 60-minute interval: unlimited or at least 60 minutes first (battery, then interval); shorter intervals second (interval, then battery). The same selector is used by assignment and reassignment. The gap remains previous relevant `end_at` to requested start; `blocked_until` only affects availability.
- **Future starts:** the PO approved a fixed five-minute minimum. `now` and an explicit instant equal to the one request reference are immediate and require battery validation. A future start under five minutes is 422 on `start`; exactly five minutes is valid. The maximum remains 30 days, and future battery policy is unchanged.

Decision provenance and prior-version replacement are recorded in [BR20-priority-2026-12-16.md](decisions/BR20-priority-2026-12-16.md). No independent QA approval of the revised oracles is claimed.

## Current validation evidence

- Focused isolated-composition run passed 33 tests: selector, availability, request policy, and 13 jqwik properties ×1,000. It ran against `/tmp/ww30-composition-recovered` using `/tmp/ww30-m2-isolated`.
- Focused isolated-composition run passed 33 tests; a subsequent full unit phase passed 864 tests. `ReviewProbe2IT` passed 8/8 and `BookingPictApiIT` passed 6/6 in the full run, including the 96-row quota matrix. Frontend lint, Ruff and Spotless passed.
- `make verify` was interrupted by the user's session-limit pause while `BookingConcurrencyIT` was starting, so it is not a successful global verification. The current run exposed two expected-vehicle assertion mismatches in `CreateBookingIT` after BR20 revision 2 and one failure in `BookingRelocationReassignmentIT`; see the failsafe reports in `/tmp/ww30-composition-recovered/app/backend/target/failsafe-reports/`. The `BookingConcurrencyIT` report in that directory is stale from 16:29 and must not be used as evidence for this revision.
- The normal checkout is missing some dependency APIs present in the recovered integration composition. Compile/verification claims must name the composition used and its dependency-only adjustments; no composition-only change is part of this branch.
- Real-stack E2E, PIT, successful 200×50 last-vehicle run, isolated vehicle-lock/exclusion-constraint negative control, and final clean `make verify` remain pending. Earlier verification for revision 1 is historical and does not apply.

## Integration and external synchronization

Local changes cover the booking API, ranking and request policy, alternatives, reassignment event handling and pagination, Cucumber tags WW-108–WW-115, PICT quota rows, and UI controls. The exact implemented and pending evidence for F1–F16 is in [review-disposition.md](review-disposition.md).

The dependent stories WW-29, WW-31, and WW-87 need their owners to synchronize the alternatives contract, shared selector, and start-time contract. The Product Specification source document and generated snapshot need owner synchronization. ADR 0010 still describes the prior BR20 priority; an architecture owner should decide whether a superseding ADR is needed. Jira WW-30 and Xray WW-108–WW-115 have not been edited or run. No colleague branches, Jira, Xray, PR, remote, or deployment were changed.

## TDD and authorship

For BR20 and the five-minute lead rule, changed assertions were run against the prior behavior before implementation and failed; the focused green run is listed above. No retroactive TDD evidence is claimed for older tests or the other fixes. Codex authored the changes and local test work; independent review and PO/QA acceptance remain external gates.
