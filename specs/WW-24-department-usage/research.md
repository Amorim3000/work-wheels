> Status: Draft — review consolidated 2026-12-07; not approved. Pending: XD-07, XD-19, XD-22, PO-24-1 to PO-24-4; developer contracts with WW-30, WW-23, WW-22, WW-88.

# WW-24 — Research

Cross-story decisions this story depends on: XD-07 (quota, effective vs configured), XD-22 (quota interval vs actual trip times; PO-24-1), XD-08 (BR19), XD-09 (booking snapshot of the department), XD-14 (HTTP codes), XD-16 (tenant isolation), XD-17 (lock order: reporting takes none), XD-19 (Recovered trips), XD-20 (order and migrations).

## R1. Quota versus utilization

- **Finding:** quota is "a simultaneous reservation limit, not historical utilisation" (Spec §3.2.3). The approved utilization formula is time in use ÷ time active over vehicles (ADR 0013, Table 4.3), owned by WW-90.
- **Decision:** WW-24 never uses the word "utilization". Labels: `Current quota usage`, `Historical usage`, `Vehicle-hours`, `Completed trips`. Reviewer decision.
- **Rejected:** a historical "quota usage ratio" (needs quota history WW-23 does not keep); WW-90's formula scoped to a department (a share of fleet time, not of the quota; needs WW-91 history).

## R2. What counts as simultaneous

- **Official:** half-open intervals, buffer excluded, adjacent intervals not simultaneous (BR2, BR22, ADR 0010, Spec §3.2.2). No-show and cancellation release quota (Table 3.8, D-10). Quota row lock (ADR 0003).
- **Not defined in the sources:** early return, lateness, Overdue. Reviewer decision, Pending PO approval (PO-24-1; register XD-22, which binds WW-30's predicate): early completion frees at the actual end; lateness and Overdue do not extend the counted interval; accepted extensions use the new interval.
- **Decision:** the predicate lives once, in WW-30. WW-24 calls it through `booking.api` (Developer contract with WW-30). Rejected: re-implementing it in reporting (two predicates drift; a manager would see "2 of 3" while booking refuses with `QUOTA_EXCEEDED`).
- The panel is a snapshot at one instant. WW-30 checks the peak over the whole requested interval (XD-07). "Below quota" now does not mean a future booking will be accepted.

## R3. Effective quota

- BR2 caps quota at the organization's allocated vehicles. XD-07: effective = min(configured, `F`); configured is kept when `F` drops. The panel compares with effective and shows configured when different (spec E4). There is no unconfigured state. Source: WW-23's `UseRulesApi.quotaOf(departmentId)` → `DepartmentQuota{configuredQuota, allocatedVehicles, effectiveQuota}` (WW-23 contract, commit f8bf3c0); WW-24 does not recompute the effective value.

## R4. BR19 attribution

`Membership` has one `departmentId`, the current one. BR19 and §3.1 require the booking to keep its original department; WW-30 stores `department_id` at acceptance (XD-08, XD-09). WW-24 reads that field for both phases. The Appendix B / WW-37 wording that talks about "quota transfer" contradicts the BR19 catalogue; the catalogue prevails and the wording fix goes to the PO (XD-08), not decided here.

## R5. Historical measure

- Vehicle-hours from actual start/end, clipped to the period: `max(0, min(actualEnd, periodEnd) − max(actualStart, periodStart))`, summed in seconds. Completed trips counted once, in the period of their actual end. Reviewer decision, Pending PO approval (PO-24-2).
- Only Completed trips. Recovered trips are excluded (XD-19): Spec says a trip is "recovered when operator closes after recovery" and ADR 0012 captures the deposit on closure; the closure instant is not the end of use, and no approved definition of the used time exists. Effect: long unreturned uses are not in vehicle-hours (spec E6: Radiology 4.5 h instead of 10.5 h).
- The overtime cap does not cap historical duration (original review, unchanged).
- Rejected: quota history, monthly snapshots, period closing. A trip that ends later updates the periods it overlaps.

## R6. Periods and time

Europe/Lisbon calendar dates, half-open, converted to UTC instants with the zone rules (DST days of 23 and 25 hours, spec E8). Presets resolved by the UI into `from`/`to`; one backend logic. Maximum one year per request (keeps the trip query bounded for SLO5). Reviewer decision + Engineering recommendation, Pending PO approval of zone and default (PO-24-3).

## R7. Tenant isolation

`TenantContextFilter` and ADR 0016 give the scope; no organization parameter. `department` has no RLS yet (V7 covers only vehicle tables); WW-22 adds it (XD-16). The two-tenant test runs through HTTP as `workwheels_app`, otherwise RLS is bypassed and the test proves nothing.

## R8. Read consistency

One read-only REPEATABLE READ transaction, no row locks, so reporting never waits on booking's `FOR UPDATE` on the department row (ADR 0003, XD-17). Engineering recommendation.

## R9. Accessibility

QA Manual: WCAG 2.2 AA, axe. States use text and an icon (1.4.1). axe cannot detect colour-only meaning, so Playwright also asserts the text label. `@axe-core/playwright` may be shared with other stories.

## Consumed contracts

| Contract | Owner | What WW-24 relies on (not its shape) | Provenance |
| --- | --- | --- | --- |
| Departments of the caller's organization | WW-22 (`organization.api`) | id and name, tenant-scoped, RLS on `department` | Developer contract with WW-22 |
| Department quota, configured and effective | WW-23 (`organization.api`) | both values, or configured plus `F` | Developer contract with WW-23 |
| Quota usage per department at an instant | WW-30 (`booking.api`, Afonso Amorim) | the same predicate as BR2 enforcement | Developer contract with WW-30 |
| Booking stores its department at acceptance | WW-30, with WW-22 | BR19 attribution | Official requirement (BR19) |
| Completed trips overlapping a period | WW-88 (`booking.api`) | actual start and end, booking department, final status | Developer contract with WW-88 |
| Tenant scope | existing (`TenantContext`) | organization of the client manager | Official requirement (ADR 0016) |
