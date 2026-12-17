> Status: QA test-design approval reported directly by the PO; the design remains unimported to Xray. Existing Xray Tests were read in Jira on 2026-12-13 and remain `To Do` at last read. Executed implementation evidence is tracked below and in `tasks.md`/`handoff.md`; approval provenance is in `ai-log.md`. No key below is invented; new ones are `TBD-new`.

# Traceability: WW-30

Mapping check against the real Tests: WW-108..WW-115 map one-to-one, by number, to AC1..AC8 of the current Jira description (test design finding F-04). WW-45 ("AT-US10", label legacy-umbrella) is linked "for history" and is not one of the eight Tests to import; it is an **umbrella to split**. The scenario ids below are those of [test-design/oracle-matrix.md](test-design/oracle-matrix.md) (137 scenarios, 51 marked pending); they are the detailed source. BR20 revision 2 and the fixed five-minute lead are PO-approved 2026-12-16; their changed oracles still need independent QA review. Prior QA approval is not carried forward.

| Requirement / rule | AC | Scenarios (designed) | Xray Test | Level | Notes |
|---|---|---|---|---|---|
| FR-U2, UC2, BR3, BR8, BR19, BR20 | AC1 | SCN_AC1_01..17, SCN_AC1_22..25 | WW-108 | Cucumber API + focused unit/integration | BR20 revision 2 pending independent QA oracle review; role/account rows (13, 14), 1-minute duration (17) remain `pending_po` |
| FR-012 | AC1 (extra) | SCN_AC1_18..21 | `TBD-new-split-of-WW-45-1` (idempotency) | integration | Proposed (RQ-08) |
| BR3 | AC2 | SCN_AC2_01..06, 08..10 | WW-109 | unit, Cucumber, PIT | RQ-02 PO-approved: HTTP 422 with `MAX_DURATION`; executable status assertion remains part of API coverage |
| BR2, §3.2.3 | AC3 | SCN_AC3_01..17 | WW-110 | unit, jqwik, Cucumber | peak reading pending RQ-26; **umbrella to split**: lowering and peak simultaneity (05, 06, 08); Xray fixture needs a third vehicle (RQ-28) |
| BR1, BR22 | AC4 | SCN_AC4_01..09, 12, 13 | WW-111 | unit, Cucumber, DB | PO-approved oracle `OVERLAP` (RQ-01; QA Xray correction RQ-28); frozen buffer (06) follows PO-approved XD-09 (RQ-03) |
| BR1, BR2, SLO4 | AC5 | SCN_AC5_01..10 | WW-112 | Testcontainers | **oracle correction pending (QA)**: loser codes add `OVERLAP`; **umbrella to split** into the two SLO4 shapes (01, 02) and the combined one (03) |
| BR4, BR5, BR17 | AC6 | SCN_AC6_01..11, 17, 18 | WW-113 | PICT-generated + Cucumber | Updated Xray scope: department-level type eligibility removed; inactive, maintenance, foreign organization hub and immediate 19% battery refusal are executable below |
| BR26 and PO minimum lead | AC6 | SCN_AC6_12..15, 19..21 | WW-113 | unit, Cucumber, integration | Executable cases now assert 4-minute refusal, exact 5-minute acceptance, exact 30-day acceptance and 31-day refusal; Jira/Xray remote execution remains external |
| BR20 revision 2 | AC1 | SCN_AC1_01..17, 22..25 | WW-238 | Cucumber + selector unit/property | Nuno's worked ordering A (no prior, 40%), B (90-minute gap, 80%), C (30-minute gap, 95%) is asserted through three sequential assignments: B, A, C |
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

Coverage indicators (QA Manual §2.3): AC1–AC8 have local executable evidence across `CreateBookingIT`, `BookingConcurrencyIT`, `BookingPictApiIT`, `BookingRelocationReassignmentIT`, `BookingMigrationIT`, and tagged Gherkin scenarios. On 2026-12-17 the 15 revised Cucumber scenarios tagged WW-109..WW-113 and WW-238 passed in the recovered integration composition; `BookingPictApiIT` passed its 96-row quota/time/status API matrix. The one global `make verify` ran on 2026-12-17: 864 unit tests passed, while backend integration ended with 6 failures and 57 Authentik-related errors; the existing booking concurrency suite also missed its lock-wait observation assertion. See [handoff.md](handoff.md) and [review-disposition.md](review-disposition.md) for exact evidence. No Xray import/execution, independent QA approval of changed oracles, or SLO1 result on WW-84 is claimed.


## Implementation and approval provenance

The approved test design remains the source of expected outcomes; `booking.feature` now contains 18 executable scenarios across WW-108..WW-115 and WW-238. On this correction the focused 15 scenarios for WW-109..WW-113 and WW-238 passed locally; full-suite evidence is recorded in [handoff.md](handoff.md). The user-provided PO statement approves the spec, plan, RQ-01, RQ-03, RQ-16, and reports Nuno's earlier test-design approval; RQ-02 (`422 MAX_DURATION`) is approved in PR #123/#102 comments. No Xray import/execution or independent QA approval of changed oracles is claimed. The Jira WW-30 description still contains department-level vehicle eligibility wording; the current product decision excludes it from MVP (PR #111 and PO confirmation).
