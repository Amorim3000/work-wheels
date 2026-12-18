> Status: Reviewer validation guide for the implemented slice. Actual command results and limits are in `handoff.md`; this guide does not claim that a command has run.

# Quickstart: validating WW-30 end to end

1. Start the stack (`make up`) with the seeded organizations (Hospital da Ria, Câmara de Vale Verde) and `ELECTRIC_BIKE`/`CARGO_BIKE` vehicles active and placed at hubs.
2. As Marta (EMPLOYEE, Rehabilitation): `POST /api/v1/bookings {hubId, type:"ELECTRIC_BIKE", start:"<tomorrow 14:00 +01:00>", durationMinutes:120}`. Expect 201 `CONFIRMED`, one vehicle, `end = start + 120 min`; `GET /api/v1/bookings?mine=true` lists it.
3. Repeat with 121 minutes: 422 `MAX_DURATION`; list unchanged.
4. Fill the department's quota with simultaneous bookings, request one more over the same interval: 409 `QUOTA_EXCEEDED` with `alternatives.nextStart`; request the adjacent interval: 201.
5. Book the only cargo bike until 10:00 (buffer 10): from 10:10 expect 201, from 10:09 expect 409 `OVERLAP` (or the code RQ-01 settles).
6. Request "now" with a vehicle at 19 % and at 20 % battery: refused, then accepted. Request start +30 days and +30 days +1 s: accepted, then 422.
7. Send the same `Idempotency-Key` twice: one booking, replay 200.
8. As an employee of the other organization: book at Marta's hub: 404 `HUB_NOT_FOUND`; read her booking id: 404.
9. Run the 200-attempt integration test and the invariant queries of test-strategy.md §3 against the database; run PIT on `booking.domain`; run the k6 SLO1 scenario on the WW-84 dataset; run the Playwright journey with axe.
10. Deactivate the vehicle and deactivate an employee: bookings are reassigned or cancelled as in the contracts.

Expected evidence is attached to the PR (reports, SHA, seeds). A passing run is not acceptance: QA verifies against the approved criteria and the PO accepts (QA Manual §2.3).
