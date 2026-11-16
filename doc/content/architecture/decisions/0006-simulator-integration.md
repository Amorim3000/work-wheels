# 0006. Simulator integration through MQTT and a port

**Status:** Accepted · 2026-11-16

**Context.** The guidelines require the simulator to be a separate service in its own container, reached through one integration interface, replaceable without changing business logic.

**Decision.** A `TelemetrySource` port owned by the domain, with an MQTT adapter (Mosquitto broker). One versioned JSON message schema on per-vehicle topics, for telemetry and for events such as faults and lock changes. Delivery is at least once, so processing is idempotent: a message older than the stored last-seen time is ignored.

**Consequences.**
- Another team's simulator means a new adapter that emits the same internal event.
- Tests use an in-memory source that replays scripted messages; the MQTT adapter itself is covered by integration tests against a Mosquitto container.
- Faults arriving as events can open maintenance tickets automatically, deduplicated per vehicle.

**Open.** How the simulator learns that a trip started. Default: it drives its own trips, with no commands from the platform in the MVP.
