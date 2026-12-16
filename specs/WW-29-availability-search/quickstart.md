> Status: Draft / Pending independent approval. The commands below remain the reviewer workflow; actual local executions and results are in [handoff.md](handoff.md). No independent approval is claimed.

# Quickstart: validating WW-29

Prerequisites: WW-105 hubs, WW-23 rules, WW-22 departments, WW-30 `booking` table and the fleet candidate read are present; the synthetic seed holds hubs "Outpatient Clinic" and "Main Building", an EMPLOYEE (department Rehabilitation) of Hospital da Ria and another organization's hub "North Depot".

1. **Happy path.** As the EMPLOYEE call `GET /api/v1/availability?hubId=<Outpatient>&type=ELECTRIC_BIKE&start=<tomorrow 14:00Z>&durationMinutes=60`. Expect 200, `Cache-Control: no-store`, vehicles ordered, battery percentages, `reason` null.
2. **Turnaround boundary.** With a booking [10:00, 11:00) on the only vehicle, search start 11:09 (vehicle absent), then 11:10 (present).
3. **Unknown battery.** Stop the simulator for over 50 seconds; repeat for a future start: vehicles show `batteryUnknown: true` and no percentage; repeat with `start=now`: they are not listed.
4. **Nothing available.** Book all eligible vehicles until 15:00; search 14:00 for 60 minutes: empty, `NO_VEHICLE_AVAILABLE`, `nextFreeStart` 15:10, `otherHubs` with "Main Building".
5. **Quota.** Fill the department quota for 14:00 to 15:00; search 14:30 to 15:30: `QUOTA_EXCEEDED`, no other hubs.
6. **Invalid input.** `durationMinutes=121`, `durationMinutes=0`, `start` 30 days and one second ahead, a past start, a start without offset, several at once: 422 with every field listed.
7. **Tenant.** Search with "North Depot": 404 `HUB_NOT_FOUND`, body equal to a random id's except `instance`.
8. **Roles.** The same call as FLEET_MANAGER or CLIENT_MANAGER only: 403; unauthenticated: 401.
9. **Inventory untouched.** `GET /api/v1/vehicles` as a client manager: same response as before, parameters ignored.
10. **Page.** Open the search page as the EMPLOYEE: errors appear next to fields, the result says it is not a reservation, axe reports no critical or serious finding.
11. **Agreement.** Book (WW-30) exactly the searched inputs: accepted when the search listed a vehicle; refused with `VEHICLE_UNAVAILABLE` or `QUOTA_EXCEEDED` when it listed none.
12. **Performance (WW-84 environment).** Load the SLO2 dataset, run the k6 search scenario against the new route, then capture `EXPLAIN (ANALYZE, BUFFERS)` of the overlap, previous-booking and quota reads.

Expected checks to run in the repository: `make test`, `make integration`, `make frontend-build`, `make verify`.
