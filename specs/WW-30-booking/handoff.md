# WW-30 review-correction handoff

Updated 2026-12-16 for the independent review of PR #123 at `99f8538ad819ae641cc1ce7018669fcf6191a0c1`. The complete finding-by-finding record is [review-disposition.md](review-disposition.md).

## Product decisions

- **BR20 revision 2:** the PO revoked the 2026-12-16 decision that let one eligible long-gap vehicle switch the global ordering. Eligible candidates are split at a fixed 60-minute interval: unlimited or at least 60 minutes first (battery, then interval); shorter intervals second (interval, then battery). The same selector is used by assignment and reassignment. The gap remains previous relevant `end_at` to requested start; `blocked_until` only affects availability.
- **Future starts:** the PO approved a fixed five-minute minimum. `now` and an explicit instant equal to the one request reference are immediate and require battery validation. A future start under five minutes is 422 on `start`; exactly five minutes is valid. The maximum remains 30 days, and future battery policy is unchanged.

Decision provenance and prior-version replacement are recorded in [BR20-priority-2026-12-16.md](decisions/BR20-priority-2026-12-16.md). No independent QA approval of the revised oracles is claimed.

## Current validation evidence

- Final `make verify` passed in `/tmp/ww30-composition-recovered` with Maven cache `/tmp/ww30-m2-isolated`: backend 1,043 tests with zero failures/errors/skips; frontend 250 tests and production build; simulator 6 tests; setup-env, Prometheus and strict docs checks passed.
- Filtered Cucumber scenarios tagged `@TEST_WW-108` through `@TEST_WW-115` passed. `ReviewProbe2IT` passed 8/8; `BookingPictApiIT` passed 6/6, including all 96 quota-matrix rows. BR19 transfer interleavings passed 2/2.
- `BookingConcurrencyIT` ran 200 contenders across ten departments for 50 rounds with observed lock contention and passed. An isolated negative control with vehicle row locks and exclusion constraint removed failed as expected (five acceptances vs one); the protections were restored and verified.
- Full revised-domain PIT passed: 99/99 killed, zero survivors, no-coverage, timeouts or equivalents; mutated-class line coverage 163/174 (94%), strength 100%. Focused request policy PIT passed 27/27.
- Real-stack `npx playwright test tests/bookings.spec.ts` passed 4/4, covering existing UI checks plus real OIDC-backed employee booking and five-minute refusal. Full 120-test E2E was not run on this correction.
- The normal checkout is missing some dependency APIs present in the recovered integration composition. Verification used the recovered composition and isolated Maven cache; dependency-only composition adjustments are not part of this branch.
- The all-nine seeded-defect campaign, uniform same-SHA C-vs-C+A comparison, full 120-test E2E run, and concurrent deactivation/creation stress race remain incomplete. No independent QA approval of changed oracles is claimed.

## Integration and external synchronization

Local changes cover the booking API, ranking and request policy, alternatives, reassignment event handling and pagination, Cucumber tags WW-108–WW-115, PICT quota rows, and UI controls. The exact implemented and pending evidence for F1–F16 is in [review-disposition.md](review-disposition.md).

The dependent stories WW-29, WW-31, and WW-87 need their owners to synchronize the alternatives contract, shared selector, and start-time contract. The Product Specification source document and generated snapshot need owner synchronization. ADR 0010 still describes the prior BR20 priority; an architecture owner should decide whether a superseding ADR is needed. Jira WW-30 AC1/AC6 and Xray WW-108–WW-115 need expected-result/import synchronization and remote execution. No colleague branches, Jira, Xray, PR, remote, or deployment were changed.

## TDD and authorship

For BR20 and the five-minute lead rule, changed assertions were run against the prior behavior before implementation and failed; the focused green run is listed above. No retroactive TDD evidence is claimed for older tests or the other fixes. Codex authored the changes and local test work; independent review and PO/QA acceptance remain external gates.
