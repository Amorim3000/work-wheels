# Divergences from the product-owner decisions

Checked on 2026-11-24 against [Appendix B of the product specification](product-specification.md) (PR #38) and the code on branch `WW-25-i2-core-integration` (PR #43). Nothing here is changed in PR #43: each row names the user story that resolves it, so the decision is made once, in the story, with its tests.

| # | Product-owner decision | What the implementation does today | Resolved in |
| --- | --- | --- | --- |
| 1 | A new vehicle is created **inactive** until the operator activates it; "active" is a flag separate from the state (N8, section 3.3). | `POST /api/v1/vehicles` creates the vehicle `AVAILABLE`; there is no `active` flag (US05 AC1, `vehicle-registration.feature`, `VehicleApiIT`, `TelemetryFleetEndToEndIT`). | US05 / N8 |
| 2 | `Reserved` is entered when a booking window opens, not when a future booking is created. | The `RESERVED` state exists in `VehicleState` but nothing sets it: there is no booking module yet. | Booking stories (I3) |
| 3 | Telemetry older than a **staleness limit** (five publish intervals) is shown as unknown, never as fresh (BR5). | Only out-of-order messages are rejected (`observed_at` older than the stored one, BR7). The latest value carries its timestamp, but no age-based "unknown" is computed or exposed. | US07 |
| 4 | Minimum battery 20 percent, maximum duration, no-show, buffer, SLA and the other parameters are **per-organization rules** with defaults. | One global setting (`work-wheels.telemetry.low-battery-percent: 20`); there is no per-organization rule store. | US03 / N9 |
| 5 | The Compose database image is swapped to **TimescaleDB** together with the history writer (decision 9). | `postgres:18-alpine`; no history table. | Telemetry history story (I3/I4) |
| 6 | The persona Inês is **fleet manager and platform admin** (section 2.2); N5: "as admin I manage accounts and roles". | Two separate identities: `FLEET_MANAGER` (business) and `ADMIN` (technical: invites fleet managers and client managers, reads operations endpoints, no business data). Accounts cannot be disabled or have their role changed from the product, only invited. FR-M3 "monitor platform health" is `/actuator/health`, metrics for ADMIN and FLEET_MANAGER. | N5 / N6 |
| 7 | Hub capacity (BR11, BR23, BR24) and hub-based booking (BR20) are hard rules. | No hub or booking model exists; vehicles are not attached to a hub. | Booking and hub stories (I3) |

Aligned with the decisions: `telemetry` depends on `fleet.api` directly (audit F11, enforced by `TelemetryArchitectureTest`); the telemetry processing is idempotent (BR7); a fault code moves a registered vehicle to maintenance (BR6, partly: no ticket is opened yet).
