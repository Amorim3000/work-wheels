> Status: Draft / Pending independent approval; approver: none. Xray keys were read in Jira on 2026-12-13; every Test is **To Do, not-executed**. Status vocabulary: scenarios are **designed** only (test-design/), nothing implemented, executed, approved or imported. No key below is invented; new ones are `TBD-new`.

# Traceability: WW-30

Mapping check against the real Tests: WW-108..WW-115 map one-to-one, by number, to AC1..AC8 of the current Jira description (test design finding F-04). WW-45 ("AT-US10", label legacy-umbrella) is linked "for history" and is not one of the eight Tests to import; it is an **umbrella to split**. The scenario ids below are those of [test-design/oracle-matrix.md](test-design/oracle-matrix.md) (133 scenarios, 45 marked `pending_*`); that file is the detailed source, this one must agree with it.

| Requirement / rule | AC | Scenarios (designed) | Xray Test | Level | Notes |
|---|---|---|---|---|---|
| FR-U2, UC2, BR3, BR8, BR19, BR20 | AC1 | SCN_AC1_01..17 | WW-108 | Cucumber API | ranking tie-break (09), role and account rows (13, 14), 1-minute duration (17) are `pending_po` |
| FR-012 | AC1 (extra) | SCN_AC1_18..21 | `TBD-new-split-of-WW-45-1` (idempotency) | integration | Proposed (RQ-08) |
| BR3 | AC2 | SCN_AC2_01..06, 08..10 | WW-109 | unit, Cucumber, PIT | status of `MAX_DURATION` (08) pending RQ-02 |
| BR2, §3.2.3 | AC3 | SCN_AC3_01..17 | WW-110 | unit, jqwik, Cucumber | peak reading pending RQ-26; **umbrella to split**: lowering and peak simultaneity (05, 06, 08); Xray fixture needs a third vehicle (RQ-28) |
| BR1, BR22 | AC4 | SCN_AC4_01..09, 12, 13 | WW-111 | unit, Cucumber, DB | **oracle correction pending (QA): WW-111 expects `VEHICLE_UNAVAILABLE`, BR1 says `OVERLAP`** (RQ-01, RQ-28); frozen buffer (06) is [XD-09] |
| BR1, BR2, SLO4 | AC5 | SCN_AC5_01..10 | WW-112 | Testcontainers | **oracle correction pending (QA)**: loser codes add `OVERLAP`; **umbrella to split** into the two SLO4 shapes (01, 02) and the combined one (03) |
| BR4, BR5, BR17 | AC6 | SCN_AC6_01..11, 17, 18 | WW-113 | PICT-generated + Cucumber | stale battery for "now" (11) pending RQ-16; stays the pairwise Test only if the horizon part is split off |
| BR26 | AC6 | SCN_AC6_12..15 | `TBD-new-split-of-WW-113-1` (horizon) | unit, Cucumber | exact 30 days, refusal code (no official code), time zone of "30 days", past-start tolerance: RQ-16 |
| UC2, S2, BR22 | AC7 | SCN_AC7_01..13 | WW-114 | Cucumber | **oracle correction pending (QA)**: expects `VEHICLE_UNAVAILABLE` for all time-blocked; body shape from WW-29 (`contract_proposal`) |
| BR17, ADR 0016 | AC8 | SCN_AC8_01..13 | WW-115 | Cucumber, integration | DB-level rows `pending_afonso` (table names now in data-model.md) |
| WW-45 scenario 6 (offsets, DST) | AC2, AC4, AC6 (extra) | SCN_AC2_07, AC4_10, AC4_11, AC6_16, XC_11, XC_12 | `TBD-new-split-of-WW-45-3` (time zone) | unit, integration, jqwik | no atomic Test today |
| AC3 "nothing changes", restart | AC3 (extra) | SCN_XC_01..03 | `TBD-new-split-of-WW-45-2` (rollback) | integration | |
| X1..X5, FR-013, FR-015..FR-017 | - | SCN_XC_04..10 | `TBD-new-WW-30-1` (interference) | integration | races with deactivation, maintenance, quota change, relocation, ports, reassignment; owned jointly with WW-86, WW-33, WW-91 Tests; SCN_AC1_14 and SCN_XC_09 name `ACCOUNT_DEACTIVATED` for a plain deactivated token: oracle needs re-approval (R12 ruling: 403 `ACCESS_DENIED`) |
| SLO1 | - | SCN_NF_05, 06 | `TBD-new-WW-30-2` (SLO1) | k6 | no Test in Jira; WW-84 dataset |
| SLO8 | - | SCN_NF_01..04 | `TBD-new-WW-30-3` (SLO8) | Playwright + axe | gate critical/serious (RQ-24) |
| BR1, BR2 (SLO4) | - | INV-1..INV-5, CS1..CS7 | covered by WW-112 | integration, k6 | |
| WW-45 scenario 2 | - | none | conflicts with D-02 (check at start, WW-87) | - | do not import; the "now" case is the Proposed row SCN_AC6_11 |

Placeholders `TBD-new-...` exist only in the test design: QA creates the Xray Tests, every tag is renamed to the real key before a feature is copied under `app/`, and no scenario enters the executable suite with a placeholder (`xray-preflight.py` accepts only `@TEST_<KEY>` and needs real keys before merge to main). Tags: `@REQ_WW-30`, `@TEST_<key | TBD-new-split-of-WW-<umbrella>-<n> | TBD-new-WW-30-<n>>`, `@AC<n>`/`@XC`/`@SLO<n>`, `@SCN_<id>`, `@pending_po`, `@pending_afonso`, `@contract_proposal` (test-design/README.md). Features move under `app/backend/src/test/resources/features/booking/` at implementation; `@pending_*` stay `@wip` until decided.

Consumer-owned proofs that WW-30 supports (not duplicated here): WW-23 AC5 (lowered quota keeps bookings) and "new values only for new bookings" are proved by WW-110/WW-109; WW-91 AC3 end to end and WW-33 AC4 "booking never assigns a vehicle in transit" use the contracts here; WW-24's usage predicate has one shared test with the enforcement; the deactivated-token oracles of WW-86/WW-31/WW-87 expect 403 `ACCESS_DENIED`.

Coverage indicators (QA Manual §2.3): story and AC coverage target 100 % before implementation: AC1..AC8 are covered by designed Tests; the extra rows are not yet Tests. Verified story coverage: see the executable evidence below; the designed-only gaps are named per criterion.

## Implementation evidence (2026-12-14)

Executed on a composed tree that contains the dependency PRs; local result, not staging and not an Xray import. Formal PO/QA approval of this specification and the oracle corrections is still pending.

| AC | Executable evidence | Covered | Designed-only, still not executed |
|---|---|---|---|
| AC1 create, assign, list, idempotency | `CreateBookingIT.createsBookingListsItAndEnforcesTurnaroundOverlapAndMaxDuration`, `BookingConcurrencyIT.sameIdempotencyKeySixteenConcurrentAttemptsCreatesOneBookingAndEveryCallReplays`, `VehicleSelectorTest` | 201/GET list, system assignment, replay and key reuse, deterministic ranking | none blocking |
| AC2 maximum duration | `CreateBookingIT.acceptsTheExactLimitsAndRejectsDurationZeroAndOneSecondPastTheHorizon` | 120 accepted, 121 refused, 0 refused, exact 30-day horizon and +1 s | AC2.3 max lowered after an earlier booking (rules snapshot) |
| AC3 quota, adjacency, peak | `BookingConcurrencyIT.slo4LastDepartmentQuotaSlot200ConcurrentAttemptsProducesAtMostOneBookingAndZeroOverruns`; `QuotaPolicyTest` | one free quota slot: exactly one 201, zero overruns; half-open/peak arithmetic at unit level | AC3.1 single request body and AC3.5 buffer-vs-quota end-to-end (designed only) |
| AC4 turnaround | `CreateBookingIT...` (10:09 `OVERLAP`, 10:10 accepted, `nextFreeStart`), `BookingIntervalTest` | same-vehicle buffer and next free start | AC4.3 buffer changed after a booking; AC4.4 direct-SQL exclusion case |
| AC5 concurrency, SLO4 | `BookingConcurrencyIT` (200 last vehicle, 200 last quota slot, transfer race, 16 idempotent replays) | exactly one winner, no 5xx, committed rows show zero overlaps/overruns | PICT-generated combinations |
| AC6 eligibility, battery, horizon | `AvailabilityTest` (LIVE 19/20/stale/state/type), `CreateBookingIT` (horizon), `BookingNowStartIT` (fixed clock, `now`, past) | immediate-use battery and freshness rules, 30-day horizon, `now` | AC6.6 offset/DST with another JVM/database time zone |
| AC7 refusal alternatives | `CreateBookingIT...` (next free start), contract/unit alternatives tests; search side in `AvailabilitySearchIT` | next free start on vehicle refusal, quota alternative shape, bounded probes | "nothing within horizon" E2E on the booking body (search side covered) |
| AC8 tenant isolation | `CreateBookingIT.foreignHubReturns404AndCrossOrgReallocatedVehicleUsesSavepointFallback`, `withdrawnVehicleWarning...`, `BookingConcurrencyIT` transfer race | foreign hub 404, own-only list/GET, cross-org reallocation, read-time warning | AC8.3 explicit "forgotten WHERE" row-level-security probe owned by the tenant-isolation suite |

The read-time `VEHICLE_WITHDRAWN` warning, the `23505`/`23P01` savepoint recovery, `GET /api/v1/bookings/{id}` and `ReassignmentSweep.runOnce()` are exercised in the same classes. They are not Jira ACs and are not imported as Tests.
