> Status: **Draft / Pending independent approval.** Approver: none. The manual walk-through below has not been performed; the same behaviour is covered by the automated tests listed in [traceability.md](traceability.md).

# Quickstart: validate WW-31 end to end

Prerequisites: WW-30 merged (create, `GET /bookings`), seed with two organizations, one department with quota 1, one hub with two e-bikes, an EMPLOYEE session per user (Marta, Pedro in one organization; Ana in another). Commands: `make test`, `make integration`, `make verify`.

1. Marta books tomorrow 14:00 for 60 min → 201 `CONFIRMED`.
2. Pedro (same department, quota 1) books the same slot → `QUOTA_EXCEEDED`. Expect: quota is full.
3. Marta cancels (`POST /bookings/{id}/cancel`) → 200 `CANCELLED`. Pedro books the same slot → 201.
4. Marta cancels again → 200, same body; Pedro's booking unchanged (AC5).
5. Pedro `PATCH`es his booking to 15:00 for 90 min → 200. `PATCH` to 121 minutes → 422 `MAX_DURATION`; GET shows the booking as before.
6. Marta tries to cancel or `PATCH` Pedro's booking → 404 `BOOKING_NOT_FOUND`; Ana (other organization) gets the identical body (AC4).
7. After WW-87: Pedro starts the trip, then cancels → 409 `BOOKING_IN_PROGRESS`, "End the trip instead." (AC3).
8. Admin deactivates Pedro with a future booking → bookings `CANCELLED`, count returned, quota freed; deactivation with an active trip → `409 ACTIVE_TRIP`.
9. Run the concurrency suite (C1-C14) and read the database invariants (no overlap, simultaneity ≤ quota).

Expected evidence: Cucumber report with the WW-46 split Tests, concurrency report, PIT report. Not produced yet.
