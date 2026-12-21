# Feature Specification: WW-28 — React to telemetry faults and low battery

**Feature branch:** `WW-28-telemetry-faults`
**Created:** 2026-12-11 | **Status:** Draft for approval, first slice implemented | **Owner:** Nuno Costa
**Input:** [WW-28](https://work-wheels-tqs.atlassian.net/browse/WW-28) acceptance criteria AT-US08-AC1 to AC7 (Jira text, as drafted for Xray in the owner's import files), [US08](../../doc/content/requirements/user-stories/us08.md), [product baseline](../../doc/content/requirements/product-baseline.md) BR5, BR6, BR16, BR18; [ADR 0006](../../doc/content/architecture/decisions/0006-simulator-integration.md) (single ingestion port), [ADR 0013](../../doc/content/architecture/decisions/0013-vehicle-availability-faults-and-maintenance.md); WW-107 decisions D-04 (fault during a trip) and D-12 (unknown codes block); WW-153 register decisions E2 (outbox, accepted by the owner in PR #106) and E6 (open a ticket atomically, PR #84). Xray: one Test per criterion since 2026-12-13 (T002): AC1 = [WW-43](https://work-wheels-tqs.atlassian.net/browse/WW-43) (the former umbrella Test), AC2 to AC7 = [WW-167](https://work-wheels-tqs.atlassian.net/browse/WW-167) to [WW-172](https://work-wheels-tqs.atlassian.net/browse/WW-172). Scenarios: `app/backend/src/test/resources/features/telemetry/telemetry-faults.feature`.

**Scope of this first slice.** A fault reported by telemetry takes the vehicle out of service (blocking faults) and gets a maintenance ticket with its SLA deadline (every fault), exactly once, whatever the source. **Not in this slice** (each depends on work that does not exist yet): AC1 (organization minimum battery, WW-23), the booking move of AC2 (WW-30), AC6 (offline and abnormal-behaviour alerts; movement without a trip needs trips, WW-31).

## Acceptance criteria and status

| Criterion | This slice | Evidence |
|---|---|---|
| AC1 — below the organization's minimum battery, the vehicle stays AVAILABLE and is not offered | **done** (T009, 2026-12-18): telemetry changes no state for a low battery; search and booking for a start now exclude a battery below the organization's `min_battery_percent` (WW-23 rules, WW-29/WW-30 `Availability`); a future start is not filtered, as the battery may recover | `TelemetryBookingIT.ac1…` (2), feature `@AC1` (`@TEST_WW-43`) |
| AC2 — blocking fault: UNDER_MAINTENANCE and one unresolved ticket with its SLA; cosmetic: ticket only; future booking moved | **done** (booking move since T010: `VehicleWithdrawn(BLOCKED)`, WW-32 #167) | `TelemetryFaultTicketIT.ac2…`, `TelemetryFaultTicketsTest.ac2…`, `TelemetryBookingIT.ac2…`, feature `@AC2` |
| AC3 — same message, redelivery or same timestamp has no second effect | **done**, booking half included (T010) | `TelemetryFaultTicketIT.ac3…`, `TelemetryServiceTest.ww28ARe…`, `TelemetryBookingIT.ac3…` |
| AC4 — a message older than the stored reading is ignored | **done** | `TelemetryFaultTicketIT.ac4…` |
| AC5 — a fault that disappears keeps the vehicle restricted until its ticket is resolved | **done** (release rule of WW-35) | `TelemetryFaultTicketIT.ac5…` |
| AC6 — offline vehicle, battery-drop and movement-without-trip alerts | **third slice, implemented (PR #180); thresholds approved by the PO on 20 Dec as configurable defaults** (FR-010..FR-013, W28-D3) | `AlertRulesTest`, `TelemetryAlertServiceTest`, `TelemetryAlertIT`, `features/telemetry/telemetry-alerts.feature` (WW-171), `vehicle-alerts.spec.ts` |
| AC7 — a second telemetry source passes the same contract with no business-code change | **done** | `TelemetryFaultTicketIT.ac7…` |
| AC-GPS (R-4) — telemetry v1 carries the GPS position additively; the latest position and the stationary proof are available to the trip/recovery flow | **second slice, implemented, awaiting approval** (FR-007..FR-009) | `GeoPositionTest`, `TelemetryMessageParserTest.ww28…`, `LatestTelemetryStationaryTest`, `JdbcLatestTelemetryStoreIT.ww28…`, simulator `test_position…` |

## Requirements (this slice)

- **FR-001:** An applied reading with fault codes records one waiting fault per category in `telemetry_fault_outbox`, in the same transaction as the reading and the vehicle block. An unlisted code is category `UNKNOWN` and blocking (D-12). A duplicate, out-of-order or future reading records nothing.
- **FR-002:** Telemetry never writes or calls maintenance (decision E2). Maintenance reads the waiting faults through `telemetry.api.PendingFaults`, so the module graph stays acyclic and `FaultCategories` stays where it is.
- **FR-003:** Maintenance opens each waiting fault through `TicketService.open`: kind `REPAIR`, the fault's category and blocking flag, priority by W28-D1, created by `telemetry`, description with the fault code, category, hub and reading time. The BR6 rule (one unresolved ticket per vehicle and category), the D8 raise and the E6 lock and transaction apply unchanged.
- **FR-004:** A waiting fault is removed only after its ticket exists, and only if no newer reading replaced it meanwhile. A failed attempt keeps it, counts the attempt and records the reason; it is retried on the next run, after the faults that have not failed. A fault of a vehicle that no longer exists or is retired is dropped and logged.
- **FR-005:** The job runs in the background at start-up and then every `work-wheels.maintenance.telemetry-ticket-interval` (default 5 s), up to `telemetry-ticket-batch` (default 50) faults per run; `work-wheels.maintenance.telemetry-tickets=false` turns it off (tests do, and run it explicitly).
- **FR-006:** A fault that disappears never releases the vehicle; only resolving its ticket does (BR18, WW-35).

### Second slice: GPS position (R-4, WW-107 / PR #80)

- **FR-007:** Contract v1 gains an optional `position` `{latitude, longitude}` (decimal degrees, rounded to 6 decimals). Absent or `null` is "no fix", stored as unknown, never 0,0 (US07). A malformed position is logged and dropped; the rest of the reading is applied, so a GPS error never loses a fault. Producers without the field stay valid.
- **FR-008:** The latest state stores `latitude`, `longitude` and `position_since` (V27), all set or all NULL. `position_since` is the device time of the first consecutive reading at the same 6-decimal position; a different position, a reading without a fix, or a gap between two readings longer than the BR5 staleness limit (`work-wheels.telemetry.stale-after`, PT50S) restarts it. Across such a gap nobody saw the vehicle, so it may have moved and come back. Exactly at the limit the proof continues. Duplicate and stale readings change nothing (same conditional upsert).
- **FR-009:** `LatestTelemetry` exposes `position`, `positionSince` and `stationaryFor(minimum, from)`: true when the readings show the vehicle at one position for at least `minimum`, counted from the later of `from` (the fault report) and `position_since`, up to the last reading (never "now"). `stationaryProofAt(minimum, from)` gives the instant the proof was reached, `max(from, position_since) + minimum`, or empty while the readings do not cover it yet. This is the earliest instant an overtime stop may take effect (WW-118 Q-05, PO 2026-12-17: no backdating to the start of the stationary period). The caller persists that instant, so a later movement cannot undo a proof already reached. The overtime stop itself belongs to WW-32 (recovery) and WW-118 (overtime).

### Third slice: operator alerts (AC6, 19 Dec 2026)

Implemented on 19 Dec, at the story owner's request, with the owner's proposal of 16 Dec as configurable defaults (`work-wheels.telemetry.alerts.*`). **PO decision, 20 Dec 2026 (Afonso, #180):** the proposed values are approved as **configurable defaults**:
  - a battery drop of at least 15 percentage points in under 10 minutes, outside a trip;
  - movement between readings with no active trip;
  - offline after 5 publish intervals (50 s only when the interval is 10 s);
  - a 24 h alert window;
  - readings with an equal timestamp stay deduplicated.

  They are defaults that can be adjusted, not fixed constants.

- **FR-010 Offline:** a vehicle that is active and not retired, with a latest reading older than the BR5 limit (`stale-after`, 50 s; `alerts.offline-after` overrides it) by the worse of the device and server clocks (`FreshnessPolicy`), is listed as offline. Derived when alerts are read, never stored; a fresh reading clears it; it cannot be dismissed.
- **FR-011 Battery drop:** (PO, 20 Dec, #180: comparison of two consecutive readings for the MVP; a sliding 10-minute window may be evaluated after the MVP) a newly applied reading whose battery is at least `battery-drop-points` (15) below the reading it replaces, less than `battery-drop-window` (10 min) after it, while the vehicle is not `IN_USE`, raises `BATTERY_DROP`.
- **FR-012 Movement without a trip:** both readings have a GPS fix more than `movement-minimum-meters` (0: any change, consistent with W28-D4) apart, while the vehicle is not `IN_USE`, raises `MOVEMENT_WITHOUT_TRIP`. "In a trip" is the fleet state `IN_USE` (set by the trip start, WW-87), so telemetry needs no booking dependency.
- **FR-013 Where and how long:** `GET /api/v1/telemetry-alerts` (fleet manager) lists offline vehicles, then the raised alerts of the last `window` (24 h) that were not dismissed; `POST /api/v1/telemetry-alerts/{id}/dismiss` (204, or 404 `ALERT_NOT_FOUND`). A panel on the fleet dashboard Overview shows them with a count badge. In-app only (Spec §2.1). An alert is never a maintenance ticket. One row per (vehicle, kind, reading) in `telemetry_alert` (V29), so a redelivered reading raises nothing new (AC3).
- **AC6 limits of the MVP (review of 20 Dec, #180; documented, no refactor):**
  - Battery drop and movement compare a reading with the one it replaces. Readings delivered late from a device buffer, or a state change (`IN_USE` to not) that lands between two readings, can raise a false positive; the operator dismisses it.
  - "Offline" is 5 publish intervals (`stale-after`, 50 s with the simulator's 10 s); a deployment that publishes less often must raise `alerts.offline-after` with it.
  - GPS is compared exactly (the simulator publishes exact positions, W28-F-22); a tolerance is post-MVP. The residual concurrency risk of W28-F-23 is accepted for the MVP.

## Decisions

- **E2 (accepted by the owner, PR #106, 2026-12-11):** outbox table; ticket opened by maintenance after the reading commits.
- **W28-D2 (owner, 2026-12-11): maintenance reads the outbox** rather than a telemetry dispatcher calling maintenance. Reason: no module cycle and no move of `FaultCategories`, which Francisco left open in the register.
- **W28-D1 (owner's proposal, 2026-12-11; confirmed by the PO on 20 Dec 2026 in the review of #180):** priority of a telemetry ticket by category: BRAKES, SAFETY, UNKNOWN → P1 (4 h); BATTERY, MOTOR → P2 (24 h); COSMETIC_BODY, COSMETIC_SADDLE → P3 (72 h). No document sets it; BR16 gives only the hours per priority. Pinned by `TelemetryFaultTicketsTest.w28d1…`.
- **W28-D4 (answered by the official text, 2026-12-18; source check by Francisco on #154):** the Product Specification (§3.2.6 BR13, Appendix C.1 D-04/R-4) requires the reported GPS position to stay **unchanged** for at least one minute after the fault, and BR5 does not let evidence bridge a gap (W28-D5). No source gives a tolerance in metres, so none is invented: "unchanged" is implemented as equal stored coordinates (6 decimals). The 6 decimals are the **storage precision**, not an approved distance tolerance. Known limit: a real receiver jitters by metres and could not prove it is stationary; the simulator reports an exact fixed position, so the MVP and the demo are not affected. A tolerance radius would be a new requirement for the PO, and its comparison must then use a fixed reference position (the first reading of the period), not the previous reading, so small steps cannot add up to a drift. Pinned by `JdbcLatestTelemetryStoreIT.w28d4…`.
- **W28-D5 (owner, 2026-12-18, review of #154):** the longest gap between two readings that keeps the stationary proof is the BR5 staleness limit (PT50S, five 10-second publish intervals). Reason: BR5 already defines when a reading stops being evidence; a second parameter would let the two disagree.
- **W28-D3 (decided 20 Dec 2026 by the PO, #180: the proposal, as configurable defaults):** AC6 thresholds: the staleness limit for "offline" (WW-34 uses 50 s for display), what counts as an abnormal battery drop, and where the operator sees the alerts.
- **Open question to the PO (PR #106, 2026-12-10, unanswered):** must a vehicle blocked by telemetry show a fresh reading without the fault before it is released? Today WW-35 keeps it in maintenance only while the latest reading still has a blocking fault.

## Edge cases

- A fault keeps being reported after its ticket was resolved: the next reading records it again and a **new** ticket opens. The vehicle stays restricted (WW-35 re-check), so it never sits in maintenance without a ticket.
- An operator's non-blocking ticket of the same category exists: the telemetry fault raises it (blocking, more urgent priority) instead of adding a second one (D8).
- A vehicle in use when the fault arrives: the block follows D-04 (not interrupted); the ticket opens as usual.
- The block fails (fleet error): the reading's transaction rolls back, so no outbox row exists either; the next reading tries again.
