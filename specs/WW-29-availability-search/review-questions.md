> Status: Historical decision register. PO decisions for RQ-01/02/03/04/05/12/19/20/22/23 and no per-department type eligibility were approved in PR #122 on 2026-12-14. Headings identify closed questions; remaining questions are still open. On 2026-12-16 the PO also accepted AD-29-01/02/04/05, the scoped read-only fleet port in principle, and the two-transaction design without a special alternatives timeout (recorded 2026-12-17). Product-owned source documents still need synchronization.

# Review questions: WW-29

Questions below are retained for traceability. The PO-closed entries are marked; open items are not approval blockers for this local implementation unless explicitly stated.

## RQ-01 Route and wording of SLO2 — closed by PO in PR #122 (2026-12-14)
- **Owner:** Product Owner (SLO text); Afonso and Francisco (route); QA (k6, `slo-and-load.md`).
- **Question:** may SLO2 be re-attached to a new route `GET /api/v1/availability`, leaving `GET /api/v1/vehicles` as inventory?
- **Options:** (A) new route; (B) filters on `/vehicles`; (C) hub-scoped path; (D) POST. See [research.md R1](research.md).
- **Example:** today `GET /api/v1/vehicles?hub=H&type=T&start=S&duration=60` as a client manager returns 200 with every vehicle and ignores the parameters; as an employee it returns 403.
- **Recommendation:** A. Update Table 4.2, `product-baseline.md`, `doc/content/qa/slo-and-load.md` and the k6 script together; the 300 ms target does not change.
- **Consequence:** if B is chosen the inventory semantics change, which Jira forbids without a decision. **Blocking** for the controller and the load test.

## RQ-02 "Battery unknown" in I4 (AC3 versus P-3) — closed by PO in PR #122 (2026-12-14)
- **Owner:** Product Owner (Afonso holds that role, so an independent confirmation is needed). Related: D-02, P-3, Appendix B.
- **Question:** does the search show a stale or unknown battery as "battery unknown" in I4, or does that wait for WW-27 (out of I4, D-14)?
- **Options:** (A) flag only; (B) flag plus last value and age; (C) no flag.
- **Example:** a reading 51 seconds old with limit 50.
- **Recommendation:** A, because AC3 is a Jira criterion and BR5 says stale vehicles are flagged in search. The Jira "open decisions" line for WW-29 still says D-02 and was not updated after PR #80.
- **Consequence:** C removes AC3 from WW-29 and the field from the response.

## RQ-03 Unknown or stale battery on an immediate start — closed by PO in PR #122 (2026-12-14)
- **Owner:** Product Owner. Related: BR4, D-02.
- **Question:** for `start = now`, is a vehicle with unknown or stale battery left out?
- **Recommendation:** yes. An immediate booking would be refused at start anyway (D-02), and search must not list what booking refuses.
- **Consequence:** AC3's flag then appears only for later starts.

## RQ-04 Quota in the search — closed by PO in PR #122 (2026-12-14)
- **Owner:** Product Owner (or Afonso as PO). Related: BR2, Specification §3.2.2, S2.
- **Question:** does the search take the department quota into account?
- **Recommendation:** yes, department-level, reason `QUOTA_EXCEEDED`, no other-hub alternatives.
- **Example:** quota 1, a booking [14:00, 15:00); search [14:30, 15:30): nothing listed, reason quota; search [15:00, 16:00): listed.
- **Consequence:** without it the list can offer vehicles the booking refuses.

## RQ-05 Vehicles out on a trip are not candidates — closed by PO in PR #122 (2026-12-14)
- **Owner:** Product Owner. Related: D-05, BR4, BR20.
- **Question:** is it acceptable that a vehicle now in a trip (no current hub) is not offered for tomorrow?
- **Example:** the only e-bike at the hub is out until 17:00; a search for tomorrow 09:00 returns nothing though it would be back.
- **Recommendation:** yes for I4; returns are not predicted (BR20 lets the booking swap at start).
- **Consequence:** otherwise a return forecast or a home-hub concept is needed.

## RQ-06 AC5 "end before start" — closed by PO 2026-12-16
- **Owner:** Afonso (Jira wording).
- **Question:** the request has start and duration, so "end before start" can only mean a duration of zero or less. Confirm, or add an optional `end` input.
- **Recommendation:** confirm; edit the AC text.
- **Implementation-session decision (AD-29-02, PO accepted 2026-12-16):** keep `start` plus `durationMinutes`; interpret this invalid case as duration ≤ 0. No second `end` parameter was added.

## RQ-07 XD-14 amendment for `MAX_DURATION`
- **Owner:** XD-14 editors (PR #102), with QA. Related: BR3.
- **Decided (engineering, official name):** a too-long duration is 422 with `code = MAX_DURATION` and `fields[{field: "durationMinutes"}]` when every syntax check passed, otherwise `VALIDATION_FAILED` listing all fields; the same on search and booking.
- **Open:** XD-14 says 422 carries only `VALIDATION_FAILED`; it needs "…and `MAX_DURATION`, named by BR3". The test-design scenario still asserts only status, field and shape; its oracle can be tightened at re-approval.
- **Answer:** accepted by the PO on 2026-12-15 ([PR #102](https://github.com/Amorim3000/work-wheels/pull/102#issuecomment-7744043540)).
- **Implementation-session decision (AD-29-03):** the endpoint uses `MAX_DURATION` when all syntax is valid but duration exceeds the organization limit; all other validation errors use `VALIDATION_FAILED`.

## RQ-08 Build order and the Jira link
- **Owner:** team (Jira owner) with Afonso. Cross-story contract to confirm.
- **Ruling applied:** this spec holds the only text of the `Availability` contract; the code is written once in WW-30's first pull request (it needs it, ArchUnit forces both ports into that pull request, and AC7 needs the alternatives); WW-29's pull request adds the HTTP route, its security entry, the page, SLO2 and the k6 change. Order: WW-30, then WW-29, WW-31, WW-87, then WW-88.
- **Open:** Jira WW-29 links WW-29 as blocking WW-30. Invert it or change it to "relates to". Fixers and agents do not edit Jira.

## RQ-09 Fleet read of hub candidates (A1 of WW-30's `required-api-additions.md`)
- **Owner:** Francisco (fleet). Related: no existing read has hub, type and the in-transit marker.
- **Question:** approve `fleet.api.HubVehicles.candidates(hubId, type)` with the fields in [contracts/availability-query.md](contracts/availability-query.md) §4.
- **Recommendation:** approve; read-only, caller scope.
- **PO decision (2026-12-16):** accepted in principle; Francisco's technical approval remains pending.

## RQ-10 Role gate
- **Owner:** Francisco (iam). **Question:** add `GET /api/v1/availability(/options)` for `EMPLOYEE` in `SecurityConfiguration`. **Recommendation:** yes.
- **Implementation-session decision (AD-29-04, PO accepted 2026-12-16; IAM technical approval remains pending):** allow only an active `EMPLOYEE` with a booking department; unauthenticated callers get 401 and all other callers get 403.

## RQ-11 Options read — closed by PO 2026-12-16
- **Owner:** Afonso. **Question:** add `GET /api/v1/availability/options` so the page can offer only allowed types? **Recommendation:** yes; otherwise the type list is hard-coded in the frontend.
- **Implementation-session decision (AD-29-01, PO accepted 2026-12-16):** reuse the three catalogue values shown by the existing booking page and validate them against the server catalogue; no options endpoint in this MVP implementation; the fixed catalogue is sufficient.

## RQ-12 Alternatives limits and order — closed by PO in PR #122 (2026-12-14)
- **Owner:** Product Owner. UC1 says "next free start or another hub".
- **Proposal:** at most 20 probe instants, at most 3 other hubs, at most 10 hubs examined, nearest first then hub id, same interval at other hubs, both suggestions shown when both exist. Constants live in one place and are tuned by measurement.

## RQ-13 k6 script and SLO text changes
- **Owner:** QA, Francisco (WW-84). **Changes:** route; `hub`→`hubId`, `duration`→`durationMinutes`; type `e-bike`→`ELECTRIC_BIKE`; read `.vehicles` from an object; keep the guards. **Consequence:** until then the script cannot give a valid SLO2 result.

## RQ-14 Split of WW-44
- **Owner:** QA. One Test per criterion plus UI and performance; fix scenario 2; add AC3 and AC4 ([traceability.md](traceability.md)).

## RQ-15 Further index
- **Owner:** Afonso after `EXPLAIN` on the dataset. `booking_vehicle_previous` is already in WW-30's index list. **PO accepted AD-29-05 on 2026-12-16:** the additional V23 index and query change are justified by the local 10,000-booking comparison (911 → 158 pages) and regression suites. See [performance evidence](test-design/performance/README.md). Coordinate the shared change and migration number with WW-30; official SLO2 and independent QA remain pending.

## RQ-16 Start slightly in the past
- **Owner:** Afonso. **Proposal:** any instant earlier than now is refused; the page sends `now`. **Alternative:** a tolerance of a few seconds.

## RQ-17 From a result to a booking
- **Owner:** Afonso (WW-30 page). **Proposal:** the page hands hub, type, start and duration, never a vehicle; keeps the journey within three screens (SLO8). One owner per change of `app/load/k6-booking-flow.js`: WW-29 the `search` step and tag, WW-30 the booking steps.

## RQ-18 Cross-story contracts to confirm
Assumptions, not claims about other branches (branch + path): (a) the `booking` columns and indexes of `WW-30-booking`, `specs/WW-30-booking/data-model.md`; (b) one shared quota predicate with WW-30 and WW-24; (c) `excludeBookingId` for WW-31; (d) `assign` returning `AssignResult` with per-vehicle reasons, `EligibilityMode`, and WW-87 swaps going through WW-30's `reassignBooking`; (e) the agreement test and the tie-break in `VehicleSelector`. Owners: WW-30 developer and Francisco.

## RQ-19 Booking reading `telemetry.api` and `maintenance.api` — closed by PO in PR #122 (2026-12-14)
- **Owner:** Product Owner / Specification owner; Afonso. Specification Table 4.4 lets booking depend only on fleet, organization and billing. The query reads telemetry per candidate (and WW-30 implements `VehicleBookingsQuery` of maintenance, WW-88 reads maintenance). No ArchUnit rule forbids it.
- **Recommendation:** add the arrows to Table 4.4; the alternative is a fleet-side telemetry read.

## RQ-20 Interim eligibility rule — closed by PO in PR #122 (2026-12-14)
- **Decision:** the MVP has no department-level vehicle-type eligibility. Every known catalogue type is eligible for every department; the search does not fail closed while WW-23 is absent. Organization, hub, lifecycle, interval, battery and quota rules still apply.
- **Evidence:** PO decision recorded on PR #122 and the cross-department acceptance case in `AvailabilitySearchIT` and the corrected AC1 test design.

## RQ-21 Alternatives: time limit (closed by PO 2026-12-16), failure rule, rate limit
- **Decision (Afonso, PO, 2026-12-16):** the alternatives have no time limit of their own. The internal limit of 150 ms, which WW-30 introduced and both routes shared, is removed. They follow the same timeouts as every other request. The limits of 20 start times, 10 hubs examined and 3 hubs suggested stay, and so does the separate read-only transaction that starts after the first one has returned its connection. The PO accepts this advisory design: booking revalidates its own inputs and concurrent changes can affect alternatives.
- **What the normal timeouts are:** the application sets none for a request. What applies are the defaults of the platform: 30 s waiting for a database connection (HikariCP) and 60 s for an answer through the proxy (nginx).
- **Consequence:** a missing `nextFreeStart` now means that none was found within the limits, or that the calculation failed; never that time ran out. The metric `workwheels.availability.alternatives` no longer has the outcome `budget_spent`. The effect on response times is in [performance](test-design/performance/no-time-limit-2026-12-16/README.md).
- **Failure rule, as implemented on both routes:** a failure of the alternatives does not fail the answer; it returns them empty and counts `outcome=error`.
- **Still open (Nuno, Afonso):** a per-subject limit on this route, using the component built for WW-85/WW-87. No per-user limit exists for authenticated routes, and an empty search is the most expensive one.

## RQ-22 Definitions the oracles need — closed by PO in PR #122 (2026-12-14)
- **Decision:** only literal `now` applies immediate-start battery checks; freshness uses the shared configured policy value (50 seconds in current setup).
- **Changed by the PO on 2026-12-16** ([record](../WW-30-booking/decisions/BR20-priority-2026-12-16.md)): an explicit instant equal to the server clock is immediate too, and any other start must be at least 5 minutes ahead.
- **Owner:** Product Owner, Afonso, Nuno. (a) "Now" for the battery rule (BR4): only the token `now`, or an instant equal or close to the server clock. (b) The stale limit: BR5 says five publish intervals, this spec says 50 seconds, which assumes a 10-second interval; the freshness policy takes its limit from configuration.
- **Recommendation:** (a) the token only; (b) take the value from the policy's configuration and state it once.

## RQ-23 Buffer after a rule change — closed by PO in PR #122 (2026-12-14)
- **Decision:** freeze the buffer and other rule parameters used for the booking's own admission at acceptance; AC2 asserts the stored 10-minute buffer.
- **Owner:** Product Owner (XD-09). BR22 says only "per organization rule"; freezing the buffer at acceptance is XD-09.
- **Example:** booking [10:00, 11:00) with buffer 10, rule then changed to 15: is a search at 11:10 listed (frozen) or refused (current rule)?
- **Ruling:** freeze at acceptance only the values that define the booking's own admission, as WW-30's booking table defines. The test design asserts the stored-buffer outcome.
