> Status: **Draft / Pending independent approval.** Approver: none. Decisions below are still proposals unless [review-questions.md](review-questions.md) records an approval; the implementation of 2026-12-18 follows R1 to R20.

# Research: WW-31 alternatives and decisions

Sources: Jira WW-31, WW-30, WW-107 (D-xx), PR #80 and PR #102 texts, Product Specification BR rules, ADR 0003, 0010, 0013, 0016, `UseRulesApi` javadoc (branch `WW-33-relocate-vehicles`), `PersonBookingsPort` (branch `WW-86-account-admin`, lines 13-21), Product Specification BR rules.

| # | Question | Decision (Proposed) | Rejected, and why |
|---|---|---|---|
| R1 | Cancel as `DELETE` or `POST …/cancel` | `POST /bookings/{id}/cancel`, row kept with status `CANCELLED` | `DELETE`: the booking is history (quota reports, WW-24, audit); replay semantics of `DELETE` (204/404) hide AC5 |
| R2 | Change as cancel + create | in-place `UPDATE`, same id | New id loses the link to the user's view, double work, quota moment of both rows overlaps, XD-11 rejects the same alternative for reassignment |
| R3 | `PATCH` vs `PUT` | `PATCH` of `start` / `durationMinutes` | `PUT` would force hub and type, which cannot change |
| R4 | Quota counter vs derived usage | derived (WW-30) | A counter can be decremented twice; derived usage cannot. This is why AC5 needs no extra idempotency table |
| R5 | Idempotent cancel answer | 200 with the same body | 204/409 on replay: breaks retries after a lost response |
| R6 | Department lock in cancel | none | It only lowers usage; locking would serialise cancels with all department bookings for nothing, and would fail if the department row is gone |
| R7 | Account SHARE in cancel | no (PO Q15(a), 15 Dec) | Cancel makes no new commitment; keep role gate, serialize with deactivation by booking lock, then trip → vehicle → ledger; replay without duplicate release |
| R8 | Vehicle lock in cancel when no window is open | yes, always | Needed by I1 (write after vehicle lock) and for `releaseReservation` because the clock job opens windows with a lag |
| R9 | Change when the window is open | refuse `BOOKING_WINDOW_OPEN` | Moving a booking whose vehicle may be RESERVED needs fleet writes and the start races of WW-87; user can cancel and book again (Q1 lets them cancel) |
| R10 | Change to `start = now` | refuse (422) | It is immediate use (battery rule, reserve); cancel and create instead |
| R11 | Re-snapshot rules on change | yes, all seven fields (Q5) | Keep old snapshot: the validation used current values, so the stored values would not match what was checked |
| R12 | Type eligibility on change | preserve booking type; live operational facts | PO #111 excludes per-department type eligibility from MVP; do not add a deny-list |
| R13 | Optimistic `version` | optional on `PATCH`; stale → 409 `BOOKING_VERSION_CONFLICT` | Required (hubs pattern, WW-105): replay of a successful change would then conflict; values are absolute so replay is safe without it |
| R14 | Which refusal for a started booking | `BOOKING_IN_PROGRESS` + `tripId` + "end the trip instead" | Plain 403: wrong class (state, not role) |
| R15 | Pending deposit on cancel | explicit `Deposits.requestRelease(tripId, BOOKING_CANCELLED)` in the same transaction (ledger insert), Stripe call later | Rely on the reconciler only (XD-17 register text): the reconciler visits `PENDING` entries, so a hold already `SUCCEEDED` would never be released; `requestRelease` covers `PENDING` and `SUCCEEDED` holds (Q10) |
| R16 | Cause on the port | none for now: `PERSON_UNAVAILABLE`; add `cause` only if Francisco agrees (Q9) | `ACCOUNT_DEACTIVATED`/`ROLE_REMOVED` without a port change: impossible, the port does not say which |
| R17 | Where an extension of a trip in progress lives | out of I4 and MVP (Q2, approved; divergence from BR26) | WW-31: reopens immutable-started rule, overdue threshold, deposit; WW-88/WW-87/WW-118: none has the AC |
| R18 | Quota test for a pure shrink | skip (Q6, approved) | Strict: user above a lowered quota cannot even shorten, only cancel |
| R19 | Audit trail of changes | none | No source asks for it; `version`, `status_changed_at` suffice. Add a history table only if the PO asks |
| R20 | 404 vs 403 for another employee's booking | 404 (Q7, approved) | 403 confirms the id exists; cost of 404 is a less specific message |

## D-09, D-10, P-4 analysis

- **D-09** gives all-or-nothing. It is already implied by AC2. Implementation: one transaction, a booking row rewritten only after every check; no external effect. Current admission rules (D-09); XD-09 accepted, detailed change re-snapshot mapping Q12.
- **D-10** says "future" bookings; the existing port and XD-15b say "future and open window, no trip". The difference is only the open window: with D-10 literal, the no-show job releases it at the deadline instead. WW-31 implements the port as written (open window included) and lists Q3.
- **P-4** needs a durable hold identity (PR #80 review Q1). That is billing's contract (WW-87). WW-31's duty is to be the second trigger (booking cancelled) and to fail the trip so activation refuses; the entry point `Deposits.requestRelease` is described in [contracts/cancel-and-change-dependencies.md](contracts/cancel-and-change-dependencies.md).
- **XD-15b/XD-15c** are approved. Open-window bookings are included. WW-22 owns scheduling role removal after an active trip; cancellation occurs when the scheduled change commits. Q19: cancellation and durable release intent commit before 200, independent of provider availability.
