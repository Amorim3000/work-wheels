# Phase 1 validation (2026-11-24, commit cdff139)

Stack: `docker compose` project `wwphase1` (db, broker, simulator with SIM_FAULT_AT=4, backend, real Authentik 2026.8.5), built from the PR head.

| Check | Result |
| --- | --- |
| `scripts/demo-telemetry.sh` | Authentik token for `ines.duarte`, `POST /api/v1/vehicles` 201, MQTT row in `vehicle_telemetry_state`, vehicle `MAINTENANCE` via API, counter `telemetry.messages{result:applied}` = 1 |
| Anonymous POST / PUT / GET | 401 / 401 / 401 |
| Invalid Bearer POST | 401 |
| Employee, technician POST and GET | 403 / 403 |
| Client manager POST, GET | 403, 200 |
| Fleet manager GET | 200 |
| Restart db + backend | vehicle and telemetry row still present (persistence) |

Note: the first two script runs failed with Authentik `400 Invalid client identifier` because the blueprint was applied about 15 s after the server became healthy; the third run, after the blueprint instance was `successful`, passed. Callers must wait for the blueprint.

## CSRF (Sonar `java:S4502`) rationale

The API is a stateless OAuth2 resource server (no session, no cookie credential), so `csrf.disable()` was technically safe. The code now keeps Spring's default CSRF protection instead: requests carrying a Bearer token are exempt by Spring, and a CSRF rejection (only possible without a token) is reported as 401 `UNAUTHENTICATED`, preserving the previous 401/403 contract (verified above and by `VehicleApiIT`/`SecurityApiTest`). This was chosen after the finding, not independently of it; a reviewer who prefers `csrf.disable()` plus a documented false positive is making an equally valid choice.
