# Telemetry contract and ingestion (WW-59)

How a simulator message becomes a vehicle's latest state. Decisions: [ADR 0005](decisions/0005-telemetry-history-store.md) (latest state in PostgreSQL) and [ADR 0006](decisions/0006-simulator-integration.md) (MQTT behind a port).

## Message contract v1

| | |
| --- | --- |
| Topic | `fleet/{vehicle_id}/telemetry` |
| QoS | 1 (at least once, so processing is idempotent) |
| Encoding | JSON object, UTF-8, at most 4096 bytes |

| Field | Type | Rule |
| --- | --- | --- |
| `schema_version` | integer | must be `1`; any other value is rejected and counted, never a crash |
| `vehicle_id` | string, 1..64 | the vehicle **business identifier** (`Vehicle.identifier`, for example `bike-001`), not the database id; must equal the topic segment |
| `observed_at` | string | ISO-8601 **with offset** (for example `2026-11-19T10:00:00+00:00`), the **device clock**; stored in UTC with microsecond precision |
| `battery_percent` | integer | 0..100 (no strings or decimals) |
| `hub_id` | string, 1..64 | |
| `locked` | boolean | |
| `fault_codes` | array of string | at most 16 entries, each 1..64 characters; empty means healthy |
| `position` | object, **optional** (WW-28, R-4) | `{"latitude": number, "longitude": number}`, decimal degrees (WGS84), latitude −90..90, longitude −180..180, rounded to 6 decimals (about 0.1 m). Absent or `null` means **no GPS fix**: the position is unknown, never 0,0 (US07). A malformed position is logged and treated as no fix; the rest of the reading is still applied, so a bad GPS field never drops a fault |

Unknown extra fields are ignored, so a later `schema_version` 1 producer may add fields without breaking the consumer. `position` was added this way: producers that do not send it stay valid.

### Position and stationary proof (WW-28, R-4)

The recovery flow (WW-32) may stop overtime only once a fault is reported **and** the vehicle has stayed at the same GPS position for at least one minute (R-4, [I4 product decisions](../requirements/product-decisions-i4.md#r-4-faults-during-a-trip-recovery-overtime-and-future-bookings)). Telemetry stores, per vehicle, the latest position and `position_since`: the device time of the first consecutive reading at that exact (6-decimal) position. A different position, a reading without a fix, or a gap between two readings longer than the BR5 staleness limit (`stale-after`, PT50S) restarts it. `LatestTelemetry.stationaryFor(minimum, from)` answers the R-4 question from readings only: it counts from the later of `from` (the fault report) and `position_since`, up to the **last reading**, never up to "now", so a vehicle that stops reporting proves nothing more. `stationaryProofAt(minimum, from)` returns the instant the proof was reached, `max(from, position_since) + minimum`, which is the earliest instant an overtime stop may take effect (no backdating).

## Time and ordering

- Ordering is **per vehicle by `observed_at` only**. `received_at` is the server clock, stored for staleness and lag measurements later; it never decides ordering.
- Newer than the stored value: applied. Equal: **duplicate**, ignored. Older: **stale** (also covers out-of-order arrival), ignored.
- `observed_at` later than server time plus `work-wheels.telemetry.max-future-skew` (default `PT5M`) is **rejected** (`future`). Otherwise one bad device clock would make every later, correct message look stale and freeze the vehicle forever.
- The decision is one conditional SQL statement, safe under redelivery and concurrent consumers:

```sql
INSERT INTO vehicle_telemetry_state AS s (...) VALUES (...)
ON CONFLICT (vehicle_id) DO UPDATE SET ...
WHERE s.observed_at < EXCLUDED.observed_at
```

Zero rows affected means duplicate or stale; one extra read tells the two apart for the counters.

## Storage

Table `vehicle_telemetry_state` (migration `V2__telemetry_state.sql`): `vehicle_id` uuid primary key and foreign key to `vehicle(id)`, `battery_percent`, `hub_id`, `locked`, `fault_codes text[]`, `observed_at`, `received_at`; since `V26__telemetry_position.sql` also `latitude`, `longitude` and `position_since`, all three NULL or all three set. It is its own row, not columns of `vehicle`, so a telemetry upsert never overwrites a concurrent vehicle edit. An unknown vehicle is **dropped and counted, never created**.

## What a message causes

| Outcome (`telemetry.messages{result=...}`) | Cause | Effect |
| --- | --- | --- |
| `applied` | valid, known vehicle, newer | latest state updated; each fault category in `fault_codes` is recorded in `telemetry_fault_outbox` for its maintenance ticket (WW-28); if a code is **blocking** (or unknown), `FleetApi.markUnderMaintenance(vehicleId)` is called; all in the same transaction. Cosmetic-only codes do not block |
| `duplicate`, `stale` | not newer | ignored |
| `invalid` | malformed JSON, missing or mistyped field, range, `schema_version`, topic/payload id mismatch, oversize | one WARN line (topic and reason, never the payload), acknowledged, no retry loop |
| `unknown_vehicle` | no vehicle with that identifier | dropped (DEBUG log) |
| `future` | beyond the allowed skew | rejected, WARN |
| `error` | unexpected failure (for example database down) | logged, counted, message left unacknowledged and redelivered after reconnect (see Delivery below) |

### Lag and freshness (WW-117)

`telemetry.lag` times `observed_at` to the **committed** latest-state update, for `applied` messages only; a negative duration increments `telemetry.lag.invalid` and is not timed. Both clocks are involved, so device clock drift shows in the figure.

Whether a stored reading still counts for an operational decision is one shared rule, `telemetry.api.FreshnessPolicy` (`work-wheels.telemetry.stale-after`, default `PT50S`, BR5): the age is the worse of `now - observed_at` and `now - received_at`, never negative; older than the limit is stale, exactly at the limit is not. A stale reading keeps its value and age for diagnosis. Consumers use the policy instead of their own arithmetic.

### Fault severity (ADR 0013)

A blocking category makes the vehicle unavailable at once; a non-blocking (cosmetic) one must not. `telemetry.domain.FaultCatalog` holds the table. **The table, including the rule that unknown codes block, was approved by the Product Owner on 2026-11-27** (only `E42` comes from the simulator default).

| Code | Category | Category key | Blocks |
| --- | --- | --- | --- |
| `E10` | brakes | `BRAKES` | yes |
| `E20` | battery | `BATTERY` | yes |
| `E30` | motor | `MOTOR` | yes |
| `E42` | generic safety fault (simulator default) | `SAFETY` | yes |
| `C01` | cosmetic: paint or body | `COSMETIC_BODY` | no |
| `C02` | cosmetic: saddle, grip or accessory wear | `COSMETIC_SADDLE` | no |
| any other code | unknown | `UNKNOWN` | **yes** (fail-safe) |

The category keys were added for maintenance tickets (WW-116); they name the categories above and change no blocking result. Other modules read them through `telemetry.api.FaultCategories`; the ticket form lists the same keys (`REPAIR_CATEGORIES` in `ticketFormat.ts`, kept by hand until an endpoint exposes them).

Matching ignores case and surrounding spaces. With several codes, one blocking or unknown code blocks. Idempotency is unchanged (only an `applied` message acts; duplicates and stale ones do not). An operator can open a ticket by hand for any category (WW-116). Telemetry faults get a ticket automatically (WW-28): maintenance reads `telemetry.api.PendingFaults` every few seconds and opens each one with the same rules as an operator's ticket; telemetry never calls maintenance (decision E2). A ticket from a user report (WW-32) is not implemented.

A recovered battery or an empty `fault_codes` **never clears maintenance**: leaving `MAINTENANCE` is a human decision of the fleet module. Telemetry has no API to do it.

**Low battery** is derived, not stored: `LatestTelemetryQuery.findByVehicleId(...)` (package `telemetry.api`) returns `lowBattery = battery_percent < work-wheels.telemetry.low-battery-percent` (default 20). Booking can use it to block a reservation later; no booking code exists yet.

## One integration boundary

```
simulator (container)  --MQTT-->  adapter.mqtt  --VehicleObservation-->  TelemetryIngestion (port)  -->  TelemetryService  -->  FleetApi, LatestTelemetryStore
```

Only `telemetry.adapter.mqtt` knows MQTT and JSON. `telemetry.domain`, `application` and `api` import no Spring, Paho, JSON or JDBC (enforced by an ArchUnit test). Another team's simulator needs a new adapter that calls `TelemetryIngestion.ingest(...)`, nothing else. ADR 0006 names this port `TelemetrySource`; in code it is the inbound port `TelemetryIngestion`.

## Connection behaviour

The backend starts without a broker. The first connect is retried in the background with backoff (1 s doubling to 30 s); after the first success the Paho client reconnects automatically. It subscribes again on every (re)connect, with a persistent session (`cleanStart=false`, session expiry 1 h), which makes the broker keep unacknowledged QoS 1 messages for this client. Acknowledgement is manual: a message is acknowledged only after it was applied (or rejected as invalid). A SUBACK with a reason code of 0x80 or higher (for example 0x87, not authorized) counts as a refused subscription: `/actuator/health` reports `connected, not subscribed` (DOWN) and the subscription is retried every 30 s. After a processing failure the consumer drops and reopens the connection (after 2 s, backing off to 30 s while failures continue), because MQTT 5 redelivers an unacknowledged message only when the session resumes. Covered against a real Mosquitto by `TelemetryMqttDeliveryIT` (refused SUBSCRIBE, unhealthy status, recovery after a broker restart on the same port, redelivery after a transient persistence failure applied once). Delivery is at-least-once; correctness relies on idempotent, order-aware ingestion (BR7). There is no exactly-once claim. Not tested: a client offline while messages are published (broker persistence is off in the test broker), and the 30 s subscription retry itself. The aggregate `/actuator/health` goes `DOWN` (HTTP 503) while the broker is unreachable, through an MQTT health indicator; this is why the compose healthcheck of the backend uses `/api/v1/status` instead. The client id is fixed (`work-wheels-backend`), so exactly one backend instance may consume.

## Run it

```bash
cd app && cp .env.example .env     # fill the secrets as described inside
docker compose up -d --build db broker authentik-db authentik-server authentik-worker simulator backend
scripts/demo-telemetry.sh          # needs the fleet module (WW-25) and V1 migration in the same tree
```

Simulator knobs (compose `SIM_*` variables): `SEED`, `FLEET_COUNT`, `INTERVAL_SECONDS`, `START_BATTERY`, `LOW_BATTERY_START` (first vehicle), `RECHARGE_BELOW` (default 30 in compose: a battery that would fall to this level is recharged to `START_BATTERY`; the `LOW_BATTERY_START` vehicle is never recharged; empty turns it off), `FAULT_AT` (tick number from which `bike-001` reports `FAULT_CODE`). Inspect the wire with `docker compose exec broker mosquitto_sub -t 'fleet/+/telemetry' -v`.

## Not implemented (gaps, on purpose)

- **History**: there is no `TelemetryHistory` writer and no TimescaleDB. ADR 0005 stays a decision; only the latest state exists.
- **Maintenance tickets** (US08): implemented in WW-28's first slice (see `specs/WW-28-telemetry-faults/`); the booking move, the organization battery minimum and the AC6 alerts are not.
- **Booking**: no booking code consumes `LatestTelemetryQuery` yet.
- **Poison messages**: a message that keeps failing for a persistent reason is redelivered after every reconnect (with backoff from 2 s up to 30 s while failures continue) and counted as `error` each time; there is no dead-letter handling. Invalid messages are counted and acknowledged.
- No telemetry REST endpoint and no authentication on the broker (local development only).

## Evidence

Measured on 2026-11-19, branch `WW-59-mqtt-telemetry`, `mvn -B clean verify` plus `python3 -m unittest` in `app/simulator`.

| Suite | Result |
| --- | --- |
| Unit (Surefire): `VehicleObservationTest` 9, `TelemetryMessageParserTest` 24, `TelemetryServiceTest` 7, `TelemetryArchitectureTest` 3 and the earlier WW-24 tests | 53 run, 0 failures |
| PostgreSQL IT: `JdbcLatestTelemetryStoreIT` | 6 run, 0 failures |
| Mosquitto IT: `TelemetryMqttIT` (valid, invalid x5 then still alive, duplicate/stale/out-of-order, future, unknown vehicle, low battery, fault and recovery) | 7 run, 0 failures |
| Broker outage IT: `TelemetryMqttOutageIT` (start without broker, connect, stop, restart, deliver) | 1 run, 0 failures |
| Simulator: `test_simulator.py` | 6 run, 0 failures |

Failsafe also lists the 8 `@wip` WW-25 Cucumber scenarios as skipped; they are not telemetry tests.

Real Docker Compose run (project `wwb`, backend + PostgreSQL 18 + Mosquitto + simulator + Authentik): the backend connected and subscribed, `mosquitto_sub` showed the contract messages, and `vehicle_telemetry_state` rows appeared for the registered vehicles with `Telemetry applied` log lines; a simulator run with `SIM_FAULT_AT=2` wrote `{E42}` and called `markUnderMaintenance`; stopping and starting the broker made `/actuator/health` go 503 then 200 with the backend subscribing again. That run used a **stand-in** `FleetApi` and a two-column `vehicle` table, because the fleet module (WW-25) was not in this branch; the vehicle state change itself was therefore **not observed**. It completes with `app/scripts/demo-telemetry.sh` on the integrated tree.
