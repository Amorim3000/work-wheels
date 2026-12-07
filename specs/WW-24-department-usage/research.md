> Status: Draft for review, not approved. Prepared 2026-12-07.

# WW-24 — Research

## R1. Quota versus utilization

- **Finding:** quota is "a simultaneous reservation limit, not historical utilisation" (Spec §3.2.3). Approved utilization is time in use ÷ time active over *vehicles* (ADR 0013, Table 4.3), and it is owned by WW-90.
- **Consequence:** current use (US1) is fully defined by BR2, except for the state edges in Q1. Historical use (US2) has no approved department formula (Q2).
- **Proposed:** a different label, "Use in period", with WW-90 owning "utilization" (Q8).

## R2. What counts as simultaneous

BR2, ADR 0010 and Spec §3.2.2 define it:
- intervals are half-open;
- the turnaround buffer is excluded;
- adjacent intervals are not simultaneous;
- for the department row lock, see ADR 0003.

The state set comes from `booking-trip-lifecycle.mmd:1-15`. Confirmed and InProgress hold a slot, while Cancelled, Released, Completed and Recovered do not. Q1 covers what happens after the planned end and on an early return.

**Decision (proposed, pending review):** do not reimplement the predicate. Consume it from `booking.api` (Q9).

## R3. BR19 attribution

`Membership` has one `departmentId` (`organization/api/Membership.java`), which is the *current* department. BR19 and Spec §3.1 require the booking to keep its original department. The booking (WW-30) must therefore store `department_id` when it is created. WW-24 reads that field, never the membership.

## R4. Tenant isolation

`TenantContextFilter.java:73-90` and ADR 0016 give the details. Because there is no RLS on `department` (V7 lines 8-9 and 17-18 cover only the vehicle tables), the department query depends on an explicit filter until WW-22 adds a policy. The two-tenant test must run through the HTTP API with the application role `workwheels_app`, not as the superuser. Otherwise RLS is bypassed and the test proves nothing (ADR 0016).

## R5. Read consistency

READ COMMITTED could combine a quota read and a count read from different moments. The proposal is one read-only REPEATABLE READ transaction, with no row locks, so reporting never contends with booking's `FOR UPDATE` on the department row (ADR 0003).

## R6. Accessibility

The QA Manual (I3) requires axe and WCAG 2.2 AA. The full-quota highlight must use text or an icon as well as colour (1.4.1). axe cannot detect colour-only meaning, so a Playwright assertion checks the text label. `app/e2e` has no axe dependency today, and adding `@axe-core/playwright` may be shared work with other stories.

## Consumed contracts

| Contract | Owner | What WW-24 relies on (not its shape) |
| --- | --- | --- |
| Departments of the caller's organization | WW-22 (`organization.api`) | id and name, scoped to the tenant |
| Department quota | WW-23 (`organization.api`) | the current quota value; behaviour for "no quota" (Q7) |
| Simultaneous count per department at an instant | WW-30 (`booking.api`) | the same predicate as BR2 enforcement (Q1, Q9) |
| Booking department attribution | WW-30, with WW-22 for the transfer | the department fixed at creation (BR19) |
| Completed trips in a period, by booking department | WW-88 (`booking.api`) | actual start and end, booking department, status |
| Tenant scope | existing (`organization.api.TenantContext`) | the organization of a client manager |
