> Status: QA test-design approval reported directly by the PO. Independent test design, 2026-12-13. Everything below is designed; QA approval was reported by the PO. Implementation and execution are tracked separately; nothing is imported to Xray.

# WW-30: oracle matrix

Every row states where the **expected result comes from**. The column "Oracle source" never contains "the implementation", "current behaviour" or a value observed from running code. An oracle must hold for any correct implementation; where the sources conflict or are silent the row is `pending_po` / `pending_afonso` and the executable steps hold the official reading (alternatives are written in the feature file as `# ALT:`).

## 1. Oracle source codes

| Code | Source (official or recorded) | Status |
|---|---|---|
| OS-PS-BRn / OS-PS-T31 / OS-PS-UC2 / OS-PS-Sn / OS-PS-SLO | Product Specification (live capture of the Google Doc): Table 3.1 (parameters), Table 3.2 (BR1, BR3, BR4, BR8, BR20, BR22, BR26 and the worked example), Table 3.3 (BR2, BR19), UC2, scenarios S2/S4, Table 4.2 (SLO1, SLO4, SLO8), §5.2 | official |
| OS-PS-BR17 | Product Baseline / Product Spec BR17 (tenant data only inside the caller's organization; safety net) | official |
| OS-PO-BR20-2026-12-16 | Explicit PO decision recorded in `decisions/BR20-priority-2026-12-16.md` | PO approved; independent QA oracle review pending |
| OS-ADR3 / OS-ADR10 / OS-ADR16 | ADR 0003 (booking consistency), ADR 0010 (request and assignment), ADR 0016 (Problem Details, 404 without disclosure, RLS) in the repository | Accepted |
| OS-XRAY WW-1xx | Xray Test text WW-108..WW-115 (read in Jira 2026-12-13) and Jira WW-30 AC1-AC8 | official, where it conflicts with the Product Spec the conflict is a finding |
| OS-QA / OS-QA-T8 | QA Manual §2.3 (D16), §3.3, §3.4, §5.2, §5.3-5.5, §6.4 | official |
| OS-FIX | Arithmetic on the scenario's own fixture (instants and counts computed by hand from OS-PS rules; the reviewer must recompute them) | derived |
| OS-REF | The reference model `Ref` and the serial-order model described in `properties-and-stateful.md` §1 and `concurrency-and-isolation.md` §4.1; itself a transcription of OS-PS and approved by QA before use | derived, needs approval |
| OS-CONTRACT | `contracts/rest-bookings.md` (Proposed, not an official requirement): used only for statuses and field names; every row that relies on it is `contract_proposal` | proposal |
| D-xx / XD-xx / RQ-xx | recorded in PR #80 (D), proposed in PR #102 (XD), questions in `spec.md` §10 (RQ): never an oracle on their own | pending |

## 2. Requirement coverage (FR / BR / SLO to acceptance criterion)

| Requirement | Statement (short) | AC | Scenario families | Xray |
|---|---|---|---|---|
| FR-U2 / UC2 | book by hub, type, start, duration; system assigns; refusal codes; alternative | AC1, AC7 | SCN_AC1_*, SCN_AC7_* | WW-108, WW-114 |
| BR1 | one active booking per vehicle at any instant, half-open, extended by the buffer | AC4, AC5 | SCN_AC4_*, SCN_AC5_01, 03, 04, 05, 07, 09, SCN_XC_* , P01, P05 | WW-111, WW-112 |
| BR2 | simultaneous bookings of a department never exceed quota; N / N+1; lowering keeps; adjacent not simultaneous | AC3, AC5 | SCN_AC3_*, SCN_AC5_02, P02, P06, P11 | WW-110, WW-112 |
| BR3 | duration <= maximum; equal accepted, +1 min refused | AC2 | SCN_AC2_*, P07 | WW-109 |
| BR4 | available, own organization, eligible type, battery >= minimum only for "now" | AC6 | SCN_AC6_01..11, 18, PICT | WW-113 |
| BR5 | older than limit = unknown | AC6 | SCN_AC6_11 (pending F-05) | WW-113 |
| BR8 | immediate use is a booking starting now with a bounded end | AC1, AC2 | SCN_AC1_05, SCN_AC2_05, SCN_AC3_16 | WW-108, WW-109 |
| BR17 | tenant data only inside the organization | AC8 | SCN_AC8_*, I1-I12 | WW-115 |
| BR19 | department fixed at acceptance | AC1, AC3 | SCN_AC1_12, SCN_AC3_14 | WW-108, WW-110 |
| BR20 | filter eligibility first; gap >=60 min (including unlimited) group always precedes <60 min; group-specific sort orders and final ties retained | AC1 | SCN_AC1_07..09, SCN_AC1_22..25, P12, P13 | WW-108; PO revision 2, independent oracle review pending |
| PO minimum future lead | immediate only for `now` or explicit start equal to request Clock instant; strictly future starts require >=5 minutes | AC6 | SCN_AC6_19..22, MR17 | WW-113; external oracle sync pending |
| BR22 | turnaround buffer, per organization, default 10 min; excluded from quota | AC4, AC3 | SCN_AC4_*, SCN_AC3_03, 07 | WW-111, WW-110 |
| BR26 | start at most 30 days ahead | AC6 | SCN_AC6_12..15, P08 | TBD-new-split-of-WW-113-1 |
| WW-45 sc.6 (time zone offsets) | the real instant is kept | AC4, AC6 | SCN_AC4_10, 11, SCN_AC6_16, SCN_XC_11, 12, P09 | TBD-new-split-of-WW-45-3 |
| AC3 "nothing changes" | a refusal leaves no trace | AC3 | SCN_XC_01..03, MR10 | TBD-new-split-of-WW-45-2 |
| SLO1 | p95 < 500 ms, errors < 1 %, 50 VUs, 5 min | - | SCN_NF_05 | TBD-new-WW-30-2 |
| SLO4 | 0 overlaps, 0 overruns, 200 attempts | AC5 | SCN_AC5_*, SCN_NF_06 | WW-112 (+ split) |
| SLO8 | at most 3 screens | - | SCN_NF_01..04 | TBD-new-WW-30-3 |

## 3. Scenario rows

Columns: scenario id (tag `@SCN_...` in the feature files, also in the `features/` file named by the AC) | AC | what is expected (the scenario title; concrete data are in the feature) | rule(s) | Xray Test (existing key, or `TBD-new-...`) | test level | oracle source | markers (`pending_po`, `pending_afonso`, `contract_proposal`, `db_level`, `concurrency`, `critical`, `needs_fixture`, `pict`).

| Scenario | AC | Expected | Rule(s) | Xray Test | Level | Oracle source | Markers |
|---|---|---|---|---|---|---|---|
| SCN_AC1_01 | AC1 | Marta books an e-bike for tomorrow 14:00 for 120 minutes and the system picks the vehicle | FR-U2, UC2, BR8, BR19, BR20 | WW-108 | API (Cucumber) | OS-PS-UC2; OS-PS-BR20; OS-XRAY | critical |
| SCN_AC1_02 | AC1 | The vehicle type of the booking is the type that was requested and the vehicle is at the requested hub | BR4 (hub, type filters), BR20 | WW-108 | API | OS-PS-BR4; OS-FIX | - |
| SCN_AC1_03 | AC1 | The booking can be read back by its location and is the same booking as in the list | FR-U2, UC2, BR8, BR19, BR20 | WW-108 | API (Cucumber) | OS-PS-UC2; OS-PS-BR20; OS-XRAY | - |
| SCN_AC1_04 | AC1 | My bookings are listed with the newest start first and never cross a page limit silently | FR-U2, UC2, BR8, BR19, BR20 | WW-108 | API (Cucumber) | OS-PS-UC2; OS-PS-BR20; OS-XRAY | contract_proposal |
| SCN_AC1_05 | AC1 | An immediate booking starts now and ends now plus the duration (BR8) | FR-U2, UC2, BR8, BR19, BR20 | WW-108 | API (Cucumber) | OS-PS-UC2; OS-PS-BR20; OS-XRAY | - |
| SCN_AC1_06 | AC1 | Making a booking starts no trip, holds no deposit and does not change the vehicle (ADR 0016, Product Spec lifecycle) | FR-U2, UC2, BR8, BR19, BR20 | WW-108 | API (Cucumber) | OS-PS-UC2; OS-PS-BR20; OS-XRAY | - |
| SCN_AC1_07 | AC1 | Gap <60 minute candidates sort by largest raw end-to-start gap, then fresh battery, within group 2 | BR20 group 2 | WW-108 | API / `CreateBookingIT` | OS-PO-BR20-revision-2; OS-FIX | independent_qa_review_pending |
| SCN_AC1_08 | AC1 | Every >=60 minute or unlimited-gap candidate precedes group 2; group 1 sorts by battery then gap | BR20 group 1 | WW-108 | API / `CreateBookingIT` | OS-PO-BR20-revision-2; OS-FIX | independent_qa_review_pending |
| SCN_AC1_09 | AC1 | Equal priority keys retain deterministic identifier then id order independent of creation order | BR20 (final tie-break) | WW-108 | API (two fixtures) / `VehicleSelectorTest` | OS-PO-BR20-2026-12-16; OS-FIX | independent_qa_review_pending |
| SCN_AC1_22 | AC1 | At 59 min gap belongs to group 2; at 60 and 61 min it belongs to group 1; compare across the group boundary | BR20 threshold | WW-108 | API / `VehicleSelectorTest` | OS-PO-BR20-revision-2; OS-FIX | independent_qa_review_pending |
| SCN_AC1_23 | AC1 | Eligibility is applied before grouping; ineligible >=60 minute candidates have no effect | BR20 eligible-set selection | WW-108 | API / `AvailabilityTest`, `CreateBookingIT` | OS-PO-BR20-revision-2; BR4; OS-FIX | independent_qa_review_pending |
| SCN_AC1_24 | AC1 | Three or more candidates follow the two-group ordering independent of input order | BR20 transitive group ordering | WW-108 | unit/property / `VehicleSelectorTest`, `BookingJqwikPropertiesTest` | OS-PO-BR20-revision-2; independent reference oracle | independent_qa_review_pending |
| SCN_AC1_25 | AC1 | The same two-group rule applies to future-booking reassignment | BR20 shared assignment/reassignment selector | WW-108 | integration / `BookingRelocationReassignmentIT` | OS-PO-BR20-revision-2; OS-FIX | independent_qa_review_pending |
| SCN_AC1_10 | AC1 | A vehicle already booked at another time is still a candidate and the booking never touches the other bookings | FR-U2, UC2, BR8, BR19, BR20 | WW-108 | API (Cucumber) | OS-PS-UC2; OS-PS-BR20; OS-XRAY | - |
| SCN_AC1_11 | AC1 | A destination hub of the same organization is only stored | FR-U2, UC2, BR8, BR19, BR20 | WW-108 | API (Cucumber) | OS-PS-UC2; OS-PS-BR20; OS-XRAY | - |
| SCN_AC1_12 | AC1 | The booking is charged to the department of the employee at acceptance and keeps it when the employee moves | BR19 | WW-108 | API | OS-PS-BR19 | critical |
| SCN_AC1_13 | AC1 | Only an employee with a department may create a booking | UC2 actor; ADR 0016 (401/403) | WW-108 | API | OS-CONTRACT (proposal) + OS-PS-UC2 | contract_proposal, pending_po |
| SCN_AC1_14 | AC1 | A deactivated account cannot book, even when deactivation commits just before the request is decided | D-10, XD-17 (pending) | WW-108 | API | OS-CONTRACT (proposal) | contract_proposal, pending_po |
| SCN_AC1_15 | AC1 | A malformed or incomplete request is a validation refusal that names every invalid field and stores nothing | ADR 0016 (422 + fields) | WW-108 | API | OS-ADR16; OS-CONTRACT | contract_proposal |
| SCN_AC1_16 | AC1 | A body that is not JSON is refused as malformed and stores nothing | ADR 0016 (400) | WW-108 | API | OS-CONTRACT | contract_proposal |
| SCN_AC1_17 | AC1 | One minute is a valid duration | BR3 (no minimum stated) | WW-108 | API | OS-PS-T31 (silent); XD-21 open | contract_proposal, pending_po |
| SCN_AC1_18 | AC1 | The same request with the same Idempotency-Key creates exactly one booking | RQ-08 (proposal) | TBD-new-split-of-WW-45-1 | API | OS-CONTRACT (proposal); invariant: one committed booking | contract_proposal, pending_po |
| SCN_AC1_19 | AC1 | The same Idempotency-Key with a different request is refused and does not change the first booking | RQ-08 (proposal) | TBD-new-split-of-WW-45-1 | API | OS-CONTRACT (proposal) | contract_proposal, pending_po |
| SCN_AC1_20 | AC1 | A refusal is never replayed: the same key is decided again once the cause is gone | RQ-08 (proposal) | TBD-new-split-of-WW-45-1 | API | OS-CONTRACT (proposal) | contract_proposal, pending_po |
| SCN_AC1_21 | AC1 | Without an Idempotency-Key a repeated request is simply a new request and is judged on its own merits | BR1 (single vehicle) | TBD-new-split-of-WW-45-1 | API | OS-PS-BR1; official silence on idempotency | - |
| SCN_AC2_01 | AC2 | The maximum duration is accepted, one minute longer is refused and nothing is stored | BR3, BR8 (Table 3.1) | WW-109 | unit (domain) + API | OS-PS-BR3; OS-PS-T31 | critical |
| SCN_AC2_02 | AC2 | A booking of exactly 120 minutes ends exactly 120 minutes after its start | BR3, BR8 (Table 3.1) | WW-109 | unit (domain) + API | OS-PS-BR3; OS-PS-T31 | critical |
| SCN_AC2_03 | AC2 | The maximum is a per-organization rule, not a constant | BR3 (per organization) | WW-109 | unit + API | OS-PS-T31 (per-organization rule) | critical |
| SCN_AC2_04 | AC2 | Another organization's maximum never applies to me | BR3, BR8 (Table 3.1) | WW-109 | unit (domain) + API | OS-PS-BR3; OS-PS-T31 | - |
| SCN_AC2_05 | AC2 | An immediate booking obeys the same maximum (BR8) | BR3, BR8 (Table 3.1) | WW-109 | unit (domain) + API | OS-PS-BR3; OS-PS-T31 | - |
| SCN_AC2_06 | AC2 | Lowering the maximum keeps the earlier booking and blocks only longer new ones | BR3, BR8 (Table 3.1) | WW-109 | unit (domain) + API | OS-PS-BR3; OS-PS-T31 | needs_fixture |
| SCN_AC2_07 | AC2 | The duration is elapsed minutes, also across a daylight-saving change | BR3 (elapsed minutes) | TBD-new-split-of-WW-45-3 | unit + API | OS-PS-BR3; instants arithmetic | critical |
| SCN_AC2_08 | AC2 | A refusal for the maximum is HTTP 422 with code MAX_DURATION | ADR 0016; PO RQ-02 (#123 comment #7744042452) | WW-109 | API | approved oracle; assert exact 422 and code | |
| SCN_AC2_09 | AC2 | With several faults at once the refusal is one of the codes that apply and nothing is stored | BR3 + BR2 precedence | WW-109 | API | no official order: set membership | pending_po |
| SCN_AC2_10 | AC2 | A refusal for the maximum proposes no alternative start or hub | AC7 vs BR3 | WW-109 | API | Jira AC7 (ambiguous scope) | pending_po |
| SCN_AC3_01 | AC3 | A department at quota is refused with QUOTA_EXCEEDED and nothing changes | BR2, BR19, BR22 (quota excludes buffer) | WW-110 | unit (domain) + API | OS-PS-BR2; OS-FIX (hand-computed peak) | critical |
| SCN_AC3_02 | AC3 | Back-to-back bookings do not count as overlapping for the quota | BR2, BR19, BR22 (quota excludes buffer) | WW-110 | unit (domain) + API | OS-PS-BR2; OS-FIX (hand-computed peak) | critical |
| SCN_AC3_03 | AC3 | With only the two earlier vehicles the 11:00 request is a vehicle refusal, never a quota refusal | BR2 + BR1/BR22 interplay | WW-110 | API | OS-PS-BR2; OS-PS-BR22; OS-FIX | critical |
| SCN_AC3_04 | AC3 | N bookings are accepted and booking N+1 is refused, for several quotas | BR2, BR19, BR22 (quota excludes buffer) | WW-110 | unit (domain) + API | OS-PS-BR2; OS-FIX (hand-computed peak) | critical |
| SCN_AC3_05 | AC3 | Quota counts simultaneous bookings, not overlapping ones: peak 2 with quota 2 is accepted | BR2 (peak simultaneity) | WW-110 | unit (domain) + API | OS-PS-BR2 "simultaneous"; OS-FIX | critical |
| SCN_AC3_06 | AC3 | The peak over the requested interval decides, at the exact edges of the existing bookings | BR2, BR19, BR22 (quota excludes buffer) | WW-110 | unit (domain) + API | OS-PS-BR2; OS-FIX (hand-computed peak) | critical |
| SCN_AC3_07 | AC3 | The turnaround buffer does not consume quota | BR2, BR19, BR22 (quota excludes buffer) | WW-110 | unit (domain) + API | OS-PS-BR2; OS-FIX (hand-computed peak) | critical |
| SCN_AC3_08 | AC3 | Lowering the quota keeps existing bookings and blocks new ones | BR2 (lowering) | WW-110 | API + WW-23 | OS-PS-BR2 (Table 3.3, 3.2.3) | critical |
| SCN_AC3_09 | AC3 | Raising the quota admits a request that was refused | BR2, BR19, BR22 (quota excludes buffer) | WW-110 | unit (domain) + API | OS-PS-BR2; OS-FIX (hand-computed peak) | - |
| SCN_AC3_10 | AC3 | A department at quota does not block another department of the same organization | BR2, BR19, BR22 (quota excludes buffer) | WW-110 | unit (domain) + API | OS-PS-BR2; OS-FIX (hand-computed peak) | - |
| SCN_AC3_11 | AC3 | The quota is not scoped to a hub or a vehicle type | BR2, BR19, BR22 (quota excludes buffer) | WW-110 | unit (domain) + API | OS-PS-BR2; OS-FIX (hand-computed peak) | - |
| SCN_AC3_12 | AC3 | Only confirmed and started bookings count; cancelled and released ones do not | BR2 + lifecycle (release, cancel) | WW-110 | API (fixture status) | OS-PS-BR2; Product Spec lifecycle (No-show releases quota) | needs_fixture |
| SCN_AC3_13 | AC3 | A trip that ended early frees its quota only if the PO decides so (XD-22) | XD-22 (pending) | WW-110 | API (fixture) | pending PO | needs_fixture, pending_po |
| SCN_AC3_14 | AC3 | The department is the one at acceptance: a move between departments keeps old bookings on the old department (BR19) | BR19 | WW-110 | API | OS-PS-BR19 | critical |
| SCN_AC3_15 | AC3 | A department with quota 0 can never book | BR2, BR19, BR22 (quota excludes buffer) | WW-110 | unit (domain) + API | OS-PS-BR2; OS-FIX (hand-computed peak) | - |
| SCN_AC3_16 | AC3 | A quota refusal for an immediate booking behaves like any other quota refusal | BR2, BR19, BR22 (quota excludes buffer) | WW-110 | unit (domain) + API | OS-PS-BR2; OS-FIX (hand-computed peak) | pending_po |
| SCN_AC3_17 | AC3 | A quota refusal is a 409 problem document | BR2, BR19, BR22 (quota excludes buffer) | WW-110 | unit (domain) + API | OS-PS-BR2; OS-FIX (hand-computed peak) | contract_proposal |
| SCN_AC4_01 | AC4 | The next booking of the same vehicle is allowed from end + 10 minutes and refused one minute earlier | BR1, BR22 | WW-111 | unit + API | OS-PS-BR1 example 10:00/10:10/10:09; code OVERLAP: OS-PS-BR1 (Jira says VEHICLE_UNAVAILABLE: F-01) | critical, pending_po |
| SCN_AC4_02 | AC4 | The buffer also protects the booking that comes later: a new booking BEFORE an existing one needs end + buffer <= next start | BR1, BR22 | WW-111 | unit (domain) + API + DB | OS-PS-BR1; OS-PS-BR22; OS-ADR3; OS-FIX (hand-computed instants) | critical, pending_po |
| SCN_AC4_03 | AC4 | A request between two bookings of one vehicle needs the buffer on both sides | BR1, BR22 | WW-111 | unit (domain) + API + DB | OS-PS-BR1; OS-PS-BR22; OS-ADR3; OS-FIX (hand-computed instants) | critical, pending_po |
| SCN_AC4_04 | AC4 | Any overlap of the requested interval with an existing one is refused, whatever the shape | BR1, BR22 | WW-111 | unit (domain) + API + DB | OS-PS-BR1; OS-PS-BR22; OS-ADR3; OS-FIX (hand-computed instants) | critical, pending_po |
| SCN_AC4_05 | AC4 | The buffer is the organization's rule, not a constant | BR1, BR22 | WW-111 | unit (domain) + API + DB | OS-PS-BR1; OS-PS-BR22; OS-ADR3; OS-FIX (hand-computed instants) | critical, pending_po |
| SCN_AC4_06 | AC4 | When the organization changes the buffer after a booking was accepted, one of two readings applies | BR22 frozen buffer (XD-09) | WW-111 | unit + API | pending PO (official silent) | pending_po |
| SCN_AC4_07 | AC4 | The buffer belongs to a vehicle, not to a hub or a person: another vehicle is free right away | BR1, BR22 | WW-111 | unit (domain) + API + DB | OS-PS-BR1; OS-PS-BR22; OS-ADR3; OS-FIX (hand-computed instants) | critical |
| SCN_AC4_08 | AC4 | The buffer applies between bookings of the same person and of different departments | BR1, BR22 | WW-111 | unit (domain) + API + DB | OS-PS-BR1; OS-PS-BR22; OS-ADR3; OS-FIX (hand-computed instants) | critical, pending_po |
| SCN_AC4_09 | AC4 | A booking that no longer holds the vehicle frees it and its buffer | BR1, BR22 | WW-111 | unit (domain) + API + DB | OS-PS-BR1; OS-PS-BR22; OS-ADR3; OS-FIX (hand-computed instants) | needs_fixture |
| SCN_AC4_10 | AC4 | The buffer is added to instants, so a daylight-saving change does not move the boundary | BR22 + instants | TBD-new-split-of-WW-45-3 | unit + API | OS-FIX (instants); official silent on time zone | critical, pending_po |
| SCN_AC4_11 | AC4 | The same instant written with different offsets is the same instant for the overlap decision | BR1 + WW-45 sc.6 | TBD-new-split-of-WW-45-3 | unit + API | OS-FIX (instants) | critical, pending_po |
| SCN_AC4_12 | AC4 | The database refuses two active bookings of one vehicle whose buffered ranges intersect, whatever the application does | BR1 / ADR 0003 (exclusion constraint) | WW-111 | DB (Testcontainers) | OS-ADR3; OS-PS-BR1 | db_level, critical, pending_afonso |
| SCN_AC4_13 | AC4 | A conflict detected only by the database is reported as a normal refusal, not as a server error | ADR 0003 (last guard) | WW-111 | integration with seam | OS-ADR3; ADR 0016 (no internals) | db_level, critical, pending_afonso |
| SCN_AC5_01 | AC5 | 200 attempts on the last vehicle: exactly one booking, every other attempt refused for the vehicle | SLO4, BR1 | WW-112 | integration (race harness) | OS-PS-SLO4; OS-PS-BR1; loser code RQ-01 | critical |
| SCN_AC5_02 | AC5 | 200 attempts on the last quota slot with many free vehicles: exactly one booking, every other attempt refused for the quota | SLO4, BR2 | WW-112 | integration (race harness) | OS-PS-SLO4; OS-PS-BR2; loser code exact | critical |
| SCN_AC5_03 | AC5 | 200 attempts when one vehicle and one quota slot are both left (WW-112 as written) | BR1, BR2, SLO4 | WW-112 | integration (Testcontainers, race harness) | OS-PS-SLO4; OS-PS-BR1/BR2; OS-REF (CS1-CS4) | critical |
| SCN_AC5_04 | AC5 | Two departments compete for the last vehicle and each has quota left | BR1, BR2, SLO4 | WW-112 | integration (Testcontainers, race harness) | OS-PS-SLO4; OS-PS-BR1/BR2; OS-REF (CS1-CS4) | critical |
| SCN_AC5_05 | AC5 | Overlapping and adjacent windows contending for three vehicles never produce an overlap or a quota overrun | BR1, BR2 (invariants only) | WW-112 | integration (race harness) | OS-REF CS1-CS4 | critical |
| SCN_AC5_06 | AC5 | Two organizations race for their own last vehicle at the same time and never affect each other | BR1, BR2, SLO4 | WW-112 | integration (Testcontainers, race harness) | OS-PS-SLO4; OS-PS-BR1/BR2; OS-REF (CS1-CS4) | critical |
| SCN_AC5_07 | AC5 | A round that repeats keeps the invariant: 50 rounds of SCN_AC5_01 and 50 of SCN_AC5_02 on fresh fixtures | SLO4 (repetition) | WW-112 | integration | OS-PS-SLO4 | critical |
| SCN_AC5_08 | AC5 | 200 retries of the same request with the same Idempotency-Key create one booking | RQ-08 (proposal) | WW-112 | integration | OS-CONTRACT (proposal) | contract_proposal, pending_po |
| SCN_AC5_09 | AC5 | Deadlock probe: opposite candidate orders on two vehicles with different batteries and slacks | BR1, BR2, SLO4 | WW-112 | integration (Testcontainers, race harness) | OS-PS-SLO4; OS-PS-BR1/BR2; OS-REF (CS1-CS4) | critical |
| SCN_AC5_10 | AC5 | A lock wait that exceeds the timeout is a clean technical refusal that stores nothing | X5 (proposal) | WW-112 | integration (probe lock) | OS-CONTRACT (proposal); invariant: nothing stored | contract_proposal, pending_po |
| SCN_AC6_01 | AC6 | The only vehicle at the hub is unusable for one reason: the request is refused and nothing is stored | BR4, BR17 | WW-113 | API + PICT | OS-PS-BR4; OS-XRAY WW-113 | critical |
| SCN_AC6_02 | AC6 | Control: the same vehicle with the fault removed is assigned | BR4, BR17, BR26, BR5 | WW-113 | API + unit; PICT cases parameterised | OS-PS-BR4; OS-PS-BR26; OS-XRAY WW-113 | critical |
| SCN_AC6_03 | AC6 | An unusable vehicle is skipped, never assigned, when a usable one exists, even when the unusable one ranks higher | BR4, BR20 (never assigned) | WW-113 | API | OS-PS-BR4; Jira AC6 "never assigned" | critical |
| SCN_AC6_04 | AC6 | A cosmetic (non-blocking) ticket does not make the vehicle unavailable; a blocking one does | BR4, BR17, BR26, BR5 | WW-113 | API + unit; PICT cases parameterised | OS-PS-BR4; OS-PS-BR26; OS-XRAY WW-113 | - |
| SCN_AC6_05 | AC6 | A vehicle with no current hub is not a candidate (in use or in transit) | BR4, BR17, BR26, BR5 | WW-113 | API + unit; PICT cases parameterised | OS-PS-BR4; OS-PS-BR26; OS-XRAY WW-113 | pending_po |
| SCN_AC6_06 | AC6 | A vehicle at another hub of the organization is not a candidate | BR4, BR17, BR26, BR5 | WW-113 | API + unit; PICT cases parameterised | OS-PS-BR4; OS-PS-BR26; OS-XRAY WW-113 | - |
| SCN_AC6_07 | AC6 | For an immediate booking the battery must be at least the minimum: 19 refused, 20 accepted | BR4 (19/20) | WW-113 | unit + API | OS-PS-BR4 + Table 3.1 | critical |
| SCN_AC6_08 | AC6 | The minimum battery is the organization's rule, not a constant 20 | BR4, BR17, BR26, BR5 | WW-113 | API + unit; PICT cases parameterised | OS-PS-BR4; OS-PS-BR26; OS-XRAY WW-113 | critical |
| SCN_AC6_09 | AC6 | A low battery never refuses a FUTURE booking (BR4, ADR 0010: no forecast) | BR4 (no future check), ADR 0010 | WW-113 | unit + API | OS-PS-BR4; OS-ADR10 | critical |
| SCN_AC6_10 | AC6 | A vehicle below the minimum is skipped for "now" when another one is above it | BR4, BR17, BR26, BR5 | WW-113 | API + unit; PICT cases parameterised | OS-PS-BR4; OS-PS-BR26; OS-XRAY WW-113 | critical |
| SCN_AC6_11 | AC6 | For "now", a missing or stale battery reading is treated as insufficient (conflict F-05) | BR4/BR5, D-02 (conflict F-05) | WW-113 | API (fixture telemetry) | pending PO (Appendix B open point) | pending_po |
| SCN_AC6_12 | AC6 | The start may be at most 30 days ahead: exactly 30 days is accepted, one second more is refused | BR26 | TBD-new-split-of-WW-113-1 | unit + API | OS-PS-BR26 "at most 30 days ahead"; OS-FIX | critical |
| SCN_AC6_13 | AC6 | The horizon code is the one of the approved contract | BR26 (code) | TBD-new-split-of-WW-113-1 | API | OS-XRAY WW-113 (adjust to contract): pending | pending_po |
| SCN_AC6_14 | AC6 | The 30 days are 720 elapsed hours across a daylight-saving change; the band between the two readings is not asserted | BR26 + DST | TBD-new-split-of-WW-113-1 | API | official silent on zone: only unambiguous bounds asserted | pending_po |
| SCN_AC6_15 | AC6 | A start in the past is refused; a start equal to the clock is a valid immediate start | BR4, BR17, BR26, BR5 | TBD-new-split-of-WW-113-1 | API + unit; PICT cases parameterised | OS-PS-BR4; OS-PS-BR26; OS-XRAY WW-113 | pending_po |
| SCN_AC6_16 | AC6 | An offset keeps the real instant; a request without an offset is refused | WW-45 sc.6, ADR 0003 | TBD-new-split-of-WW-45-3 | unit + API | OS-FIX (instants) | critical |
| SCN_AC6_17 | AC6 | With several faults at once the refusal is one of the codes that apply (precedence is not official) | BR4, BR17, BR26, BR5 | WW-113 | API + unit; PICT cases parameterised | OS-PS-BR4; OS-PS-BR26; OS-XRAY WW-113 | pending_po |
| SCN_AC6_18 | AC6 | The generated PICT cases are run as parameterised API tests against the expected-outcome rule | BR4, BR17, BR26 matrix | WW-113 | parameterised API from PICT | pict/expected-outcome-rule.md (derived from OS-PS-*) | pict |
| SCN_AC7_01 | AC7 | All e-bikes of the hub are booked until 15:00, one is free elsewhere: the refusal proposes 15:10 here and the other hub at 14:00 | UC2 alt. flow, S2, BR22 | WW-114 | API (+ WW-29 search) | OS-PS-UC2; OS-XRAY WW-114; OS-FIX | contract_proposal, pending_po |
| SCN_AC7_02 | AC7 | The proposed next start includes the organization's buffer | UC2 alt. flow, S2, BR22 | WW-114 | API (+ WW-29 search) | OS-PS-UC2; OS-XRAY WW-114; OS-FIX | contract_proposal |
| SCN_AC7_03 | AC7 | The proposed start is the earliest across the vehicles of the hub | UC2 alt. flow, S2, BR22 | WW-114 | API (+ WW-29 search) | OS-PS-UC2; OS-XRAY WW-114; OS-FIX | contract_proposal |
| SCN_AC7_04 | AC7 | Booking the proposed start is accepted and the minute before it is still refused (feasibility and minimality) | UC2 alt. flow, S2, BR22 | WW-114 | API (+ WW-29 search) | OS-PS-UC2; OS-XRAY WW-114; OS-FIX | contract_proposal |
| SCN_AC7_05 | AC7 | A quota refusal proposes the earliest start where BOTH quota and a vehicle are free, and no other hub | UC2/S2 (quota alternative) | WW-114 | API | OS-FIX; meaning oracle A1/A2 (feasible, minimal) | contract_proposal, pending_afonso |
| SCN_AC7_06 | AC7 | Nothing is found within the horizon: the refusal is unchanged and the alternatives are empty | UC2 alt. flow, S2, BR22 | WW-114 | API (+ WW-29 search) | OS-PS-UC2; OS-XRAY WW-114; OS-FIX | contract_proposal |
| SCN_AC7_07 | AC7 | An alternative reserves nothing: someone else can take the proposed slot and the proposal does not appear as a booking | UC2 alt. flow, S2, BR22 | WW-114 | API (+ WW-29 search) | OS-PS-UC2; OS-XRAY WW-114; OS-FIX | contract_proposal |
| SCN_AC7_08 | AC7 | Other hubs are proposed only when they can really serve the request: same organization, eligible type, free, usable | UC2 alt. flow, S2, BR22 | WW-114 | API (+ WW-29 search) | OS-PS-UC2; OS-XRAY WW-114; OS-FIX | contract_proposal |
| SCN_AC7_09 | AC7 | A hub of another organization is never proposed, even when it has free vehicles | UC2 alt. flow, S2, BR22 | WW-114 | API (+ WW-29 search) | OS-PS-UC2; OS-XRAY WW-114; OS-FIX | contract_proposal |
| SCN_AC7_10 | AC7 | Refusals that cannot be cured by a different time or hub carry no alternative | UC2 alt. flow, S2, BR22 | WW-114 | API (+ WW-29 search) | OS-PS-UC2; OS-XRAY WW-114; OS-FIX | contract_proposal, pending_po |
| SCN_AC7_11 | AC7 | The booking and the availability search answer consistently for the same hub, type, start and duration | Jira shared availability query | WW-114 | API (+ WW-29) | metamorphic MR11 | contract_proposal, pending_afonso |
| SCN_AC7_12 | AC7 | A failure of the alternatives search never changes the refusal | UC2 alt. flow, S2, BR22 | WW-114 | API (+ WW-29 search) | OS-PS-UC2; OS-XRAY WW-114; OS-FIX | contract_proposal, pending_po |
| SCN_AC7_13 | AC7 | The reason is readable and does not leak internals | UC2 alt. flow, S2, BR22 | WW-114 | API (+ WW-29 search) | OS-PS-UC2; OS-XRAY WW-114; OS-FIX | - |
| SCN_AC8_01 | AC8 | Booking at a hub of another organization is a 404 with no data of that organization | BR17, ADR 0016 | WW-115 | API + DB (RLS) + concurrency | OS-PS-BR17; OS-ADR16; OS-XRAY WW-115 | critical |
| SCN_AC8_02 | AC8 | A hub of another organization is indistinguishable from a hub that does not exist | BR17, ADR 0016 (no disclosure) | WW-115 | API | OS-ADR16 (404, never leaks) | critical |
| SCN_AC8_03 | AC8 | The other organization's vehicle is never assigned, even when it is the only vehicle and sits at my hub | BR17, ADR 0016 | WW-115 | API + DB (RLS) + concurrency | OS-PS-BR17; OS-ADR16; OS-XRAY WW-115 | critical |
| SCN_AC8_04 | AC8 | A destination hub of another organization is refused the same way | BR17, ADR 0016 | WW-115 | API + DB (RLS) + concurrency | OS-PS-BR17; OS-ADR16; OS-XRAY WW-115 | critical |
| SCN_AC8_05 | AC8 | My bookings list never contains another user's or another organization's booking | BR17, ADR 0016 | WW-115 | API + DB (RLS) + concurrency | OS-PS-BR17; OS-ADR16; OS-XRAY WW-115 | critical |
| SCN_AC8_06 | AC8 | Reading a booking that is not mine is a 404 identical to an unknown id | BR17, ADR 0016 | WW-115 | API + DB (RLS) + concurrency | OS-PS-BR17; OS-ADR16; OS-XRAY WW-115 | critical |
| SCN_AC8_07 | AC8 | The booker of another organization gets the same isolation in the other direction | BR17, ADR 0016 | WW-115 | API + DB (RLS) + concurrency | OS-PS-BR17; OS-ADR16; OS-XRAY WW-115 | critical |
| SCN_AC8_08 | AC8 | One organization's load and quota do not change another organization's outcome (tenant independence) | BR17, ADR 0016 | WW-115 | API + DB (RLS) + concurrency | OS-PS-BR17; OS-ADR16; OS-XRAY WW-115 | critical |
| SCN_AC8_09 | AC8 | Roles and sessions that must not reach the booking resources, with no data in the answer | BR17, ADR 0016 | WW-115 | API + DB (RLS) + concurrency | OS-PS-BR17; OS-ADR16; OS-XRAY WW-115 | contract_proposal, pending_po |
| SCN_AC8_10 | AC8 | The list cannot be widened by parameters | BR17, ADR 0016 | WW-115 | API + DB (RLS) + concurrency | OS-PS-BR17; OS-ADR16; OS-XRAY WW-115 | contract_proposal, pending_po |
| SCN_AC8_11 | AC8 | A forgotten filter returns nothing: row-level security on the booking table, tested as the application role | BR17, ADR 0016 (RLS) | WW-115 | DB (non-superuser role) | OS-ADR16; OS-PS-BR17 | db_level, critical |
| SCN_AC8_12 | AC8 | Interleaved sessions of two organizations never see each other's rows | BR17 | WW-115 | integration (race harness) | OS-PS-BR17 | concurrency, critical |
| SCN_AC8_13 | AC8 | Another user of my own organization and department cannot read or learn about my booking either | BR17, ADR 0016 | WW-115 | API + DB (RLS) + concurrency | OS-PS-BR17; OS-ADR16; OS-XRAY WW-115 | critical |
| SCN_XC_01 | - | Every refusal leaves the committed data exactly as it was | AC3 "nothing changes" | TBD-new-split-of-WW-45-2 | API + DB snapshot | Jira AC3 | critical |
| SCN_XC_02 | - | A failure after the department was counted and before the booking is stored leaves nothing behind | BR1, BR2, S4, ADR 0003 | TBD-new-split-of-WW-45-2 | integration (Testcontainers, race harness) / API | OS-PS-S4; OS-ADR3; OS-REF (serial-order model) | critical, pending_afonso |
| SCN_XC_03 | - | The application is killed after the commit and before the response: the booking exists and the retry does not hide it | BR1, BR2, S4, ADR 0003 | TBD-new-split-of-WW-45-2 | integration (Testcontainers, race harness) / API | OS-PS-S4; OS-ADR3; OS-REF (serial-order model) | critical, pending_afonso |
| SCN_XC_04 | - | A blocking ticket and a booking on the same only vehicle race: either the booking is refused or it is moved, never left silently on a broken vehicle | S4 + BR20 | TBD-new-WW-30-1 | integration (race harness) | OS-PS-S4 | concurrency, critical, pending_po |
| SCN_XC_05 | - | Deactivation of the vehicle and a booking on it race (WW-91): same invariant as the maintenance race | BR1, BR2, S4, ADR 0003 | TBD-new-WW-30-1 | integration (Testcontainers, race harness) / API | OS-PS-S4; OS-ADR3; OS-REF (serial-order model) | concurrency, critical, pending_po |
| SCN_XC_06 | - | A quota change and a booking race: the outcome equals one of the serial orders (linearizability on three operations) | BR2 lowering | TBD-new-WW-30-1 | integration (linearizability) | OS-REF serial model | concurrency, critical |
| SCN_XC_07 | - | Many bookings race with a lowering of the quota: no booking is accepted that no serial order could accept | BR1, BR2, S4, ADR 0003 | TBD-new-WW-30-1 | integration (Testcontainers, race harness) / API | OS-PS-S4; OS-ADR3; OS-REF (serial-order model) | concurrency, critical |
| SCN_XC_08 | - | Relocation atomically reassigns every live confirmed booking and starts, or rolls back all swaps and refuses | ADR 0003; PO Q2/XD-11 (#117 comments #7698130399/#7744041600) | TBD-new-WW-30-1 | PostgreSQL integration/interleaving | approved all-or-nothing oracle; individual and atomic paths share booking reassignment logic | concurrency, critical |
| SCN_XC_09 | - | Account deactivation and a booking by that person race: no confirmed future booking of a deactivated account remains | BR1, BR2, S4, ADR 0003 | TBD-new-WW-30-1 | integration (Testcontainers, race harness) / API | OS-PS-S4; OS-ADR3; OS-REF (serial-order model) | concurrency, critical, pending_po |
| SCN_XC_10 | - | A booking never changes a vehicle's operational state or its history | BR1, BR2, S4, ADR 0003 | TBD-new-WW-30-1 | integration (Testcontainers, race harness) / API | OS-PS-S4; OS-ADR3; OS-REF (serial-order model) | critical |
| SCN_XC_11 | - | The same instant written in any offset gives the same stored instant and the same answer | WW-45 sc.6 | TBD-new-split-of-WW-45-3 | API | OS-FIX | critical |
| SCN_XC_12 | - | An instant stored with microsecond precision is compared exactly at the boundaries | BR1, BR2, S4, ADR 0003 | TBD-new-split-of-WW-45-3 | integration (Testcontainers, race harness) / API | OS-PS-S4; OS-ADR3; OS-REF (serial-order model) | critical |
| SCN_NF_01 | SLO | An employee reaches a confirmed booking in at most 3 screens | SLO8 | TBD-new-WW-30-3 | E2E (Playwright) | OS-PS-SLO8 | critical |
| SCN_NF_02 | SLO | Cold start including sign-in is reported but not part of the SLO unless the PO says so | SLO1, SLO4, SLO8 | TBD-new-WW-30-3 | E2E (Playwright+axe) / perf (k6) | OS-PS-SLO; OS-QA-T8 | pending_po |
| SCN_NF_03 | SLO | The screens of the booking journey have no unresolved critical or serious accessibility finding | SLO8, T8, ADR 0017 | TBD-new-WW-30-3 | E2E + axe | OS-QA-T8 (no critical/serious) | critical |
| SCN_NF_04 | SLO | The whole journey and a refusal can be completed with the keyboard alone and are announced to assistive technology | SLO1, SLO4, SLO8 | TBD-new-WW-30-3 | E2E (Playwright+axe) / perf (k6) | OS-PS-SLO; OS-QA-T8 | - |
| SCN_NF_05 | SLO | SLO1 workload against a staging-like environment | SLO1 | TBD-new-WW-30-2 | perf (k6) | OS-PS-SLO1 + measurement note | - |
| SCN_NF_06 | SLO | After the load run the committed data is still correct (SLO4 on real data) | SLO4 | TBD-new-WW-30-2 | integration / SQL | OS-PS-SLO4 | critical |

## 4. Property, metamorphic, PICT and mutation rows

| Item | Statement | Rule | Level | Oracle source |
|---|---|---|---|---|
| P01-P14 | see `properties-and-stateful.md` §2 | BR1, BR2, BR3, BR4, BR20, BR22, BR26 | property (jqwik) | OS-REF (transcribed from OS-PS) plus explicit `@Example` rows of the Product Spec |
| MR1-MR16 | see `properties-and-stateful.md` §3 | BR1, BR2, BR17, BR22 | API (REST Assured) with controlled clock | relations between two executions; no absolute oracle needed (QA Manual §5.5) |
| Stateful | see `properties-and-stateful.md` §4 | BR1, BR2, BR20 | domain + API | OS-REF model step by step |
| PICT refusal matrix | `pict/wm30-refusal-matrix.pict`, 404 pairs, 3-way submodels | BR4, BR17, BR26, BR3, BR2 | parameterised API | `pict/expected-outcome-rule.md` (allowed outcome sets) |
| PICT quota/time/status | 120 rows in full | BR2 | parameterised API | half-open intersection of the existing booking with the request + status counts rule |
| PICT role/resource/operation | 84 rows in full | BR17, ADR 0016 | parameterised API | ADR 0016 (404 no disclosure); roles per the proposed contract (`pending_po`) |
| PIT | `mutation-and-comparison.md` §2 | BR1-BR4, BR20, BR22, BR26 | unit (domain) | mutants are killed by tests whose oracles are rows above; survivors judged by §3 of that file |
| Committed-state checks CS1-CS7 | `concurrency-and-isolation.md` §3 | BR1, BR2, SLO4 | integration | OS-REF over committed rows |

## 5. Oracles that need human approval before implementation (D16)

QA approves the oracle and the negative cases; the PO decides the `pending_po` items. In the order of risk:

1. **A1 refusal code of a time-blocked vehicle**: `OVERLAP` (Product Spec BR1, ADR 0003, Jira Design) versus `VEHICLE_UNAVAILABLE` (Xray WW-111, WW-114). Rows: SCN_AC4_01..11, SCN_AC3_03, SCN_AC5_01, SCN_AC7_01, 04, 08, 11, 12. The feature files hold `OVERLAP`.
2. **A2 `Ref` reference model and the "no spurious refusal" oracle CS4** (monotone argument) and the serial-order linearizability check.
3. **A3 peak-simultaneity reading of BR2** (SCN_AC3_05, 06): Product Spec says "simultaneous"; Jira AC3 data does not distinguish count from peak.
4. **A4 frozen buffer per booking** (SCN_AC4_06): official silent; XD-09 proposes freezing.
5. **A5 stale or unknown battery for "now"** (SCN_AC6_11): three conflicting texts (F-05).
6. **A6 horizon**: exact 30 days accepted (SCN_AC6_12), the refusal code (SCN_AC6_13), the time zone of "30 days" (SCN_AC6_14), the past start tolerance (SCN_AC6_15).
7. **A7 status of MAX_DURATION** (SCN_AC2_08) and precedence of several faults (SCN_AC2_09, SCN_AC6_17, PICT rule).
8. **A8 quota after early return** (SCN_AC3_13, XD-22), **A9 deactivation/relocation/reassignment interference** (SCN_XC_04..09), **A10 idempotency key** (SCN_AC1_18..20, SCN_AC5_08), **A11 roles other than EMPLOYEE** (SCN_AC1_13, SCN_AC8_09, 10).
9. **A12 SLO8 counting rule** (e2e-and-performance.md §1.1) and the axe gate (critical/serious versus 0 violations).
10. **A13 SLO1 error definition** (expected refusals are not errors; a wrong status for the intended outcome is).
