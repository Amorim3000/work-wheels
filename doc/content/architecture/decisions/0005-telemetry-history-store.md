# 0005. Telemetry history store

**Status:** Accepted · 2026-11-16

**Confirmed by** [ADR 0013](0013-vehicle-availability-faults-and-maintenance.md) (latest state stays in its own table), 2026-11-25.

**Context.** The client dashboards need telemetry history (battery over time, depletion per department). Booking only needs the latest state per vehicle. Fleet size and message rate are not decided, but won't be very frequent.

**Decision.** Latest state per vehicle lives in PostgreSQL and is the only telemetry data booking reads. History is written through a `TelemetryHistory` port to a time-series store. The selected engine is TimescaleDB.

| | TimescaleDB | InfluxDB |
| --- | --- | --- |
| Extra service | None (extension in the PostgreSQL image) | One more container and volume |
| Joins with vehicles, hubs, departments | Plain SQL | Done in the application |
| Testcontainers | Same setup as the rest | Separate container and client |

**Consequences.**
- Swapping engines is one adapter, not a rewrite.
- First version stores one row per message; add retention or downsampling only if the load test shows a need.

**Rejected.** InfluxBD since the predicted data volume ingested is very handable by TimescaleDB.