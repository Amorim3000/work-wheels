# Independent AI review log (Codex) — I2 integration branch, 2026-11-19

Reviewer: Codex (OpenAI) via the Codex plugin, read-only, run by Claude Code as coordinator. Raw outputs: `round-1-raw.md`, `round-2-raw.md`. **The reviewer does not approve or merge; human review is required.** Round 2 could not run Docker/Testcontainers or open sockets in its sandbox, so three of its six mutations were "not determined"; those mutations (org filter, unique constraint, upsert comparison) were covered by the authors' own mutation checks and by the coordinator's full `mvn verify` (see PR).

Status values: **accepted-fixed**, **accepted-pending** (real, not fixed here), **rejected**.

| # | Round | Sev. | Location | Finding | Evidence | Status | Decision |
|---|---|---|---|---|---|---|---|
| 1 | 1 | medium | `MqttTelemetryConsumer` catch block, `TelemetryService` | A processing failure after receipt (e.g. `markUnderMaintenance` fails) rolls the transaction back but the QoS 1 message is acknowledged, so a one-time fault event can be lost. | Code read; confirmed by design (documented as "error counted and acknowledged, not redelivered") | **accepted-pending** | Reviewer's secondary claim (redelivery classed as duplicate) is wrong because the upsert rolls back in the same transaction. A persistent fault is re-applied by the next message. Real fix needs manual acks plus retry or an outbox; out of scope for this increment, tracked in the PR as a known risk. |
| 2 | 1 | medium | `TelemetryMessageParser:28` | Payload size limit applies after the client materialised the `byte[]`. | Code read | **accepted-fixed** (partial) | Added `message_size_limit 8192` to `app/mosquitto/mosquitto.conf`. Parser check kept. |
| 3 | 1 | low (suspicion) | `TelemetryMessageParser:42` | `asInt()` narrows a long, so `schema_version: 4294967297` would pass as 1. | Coordinator test `TelemetryMessageParserTest` case "schema version wraps to 1…": failed without the fix, passes with `canConvertToInt()` | **accepted-fixed** | Suspicion confirmed by a failing test. |
| 4 | coordinator | high | `SecurityConfiguration` | `/actuator/metrics` readable by any authenticated role (introduced by WW-59 exposing `metrics`). | Found while integrating | **accepted-fixed** | `/actuator/**` (except health/info) requires FLEET_MANAGER; test `operationalMetricsAreRestrictedToTheFleetManager`. |
| 5 | 2 | medium | `SecurityConfiguration:44` | HEAD is served by the GET handlers but had no role rule: employee/technician could probe vehicle ids. | Coordinator test `headRequestsFollowTheSameRoleRuleAsGet` failed (non-403) after removing the HEAD matcher | **accepted-fixed** | HEAD matcher added; test kept. |
| 6 | 2 | medium | `.github/scripts/test-summary.py` | Skipped/pending tests exit 0 under `--require-tests`; missing Cucumber JSON not blocking. | Reviewer ran a synthetic report, exit 0 | **accepted-fixed** | Skipped/pending now fail required jobs; `--require-cucumber` added to the integration and Sonar jobs. Real report passes (148 tests, 0 skipped, Cucumber passed=8). |
| 7 | 2 | low | `.github/scripts/trivy-summary.py` | An empty scan result (`Packages: []`) satisfies the coverage guard. | Reviewer ran a synthetic report, exit 0 | **accepted-fixed** | Required targets with zero packages now fail. Not yet exercised in GitHub Actions. |
| 8 | 2 | medium | `VehicleController` imports `organization.MembershipService` | Fleet depended on a non-`api` type of another module (ADR 0001); ArchUnit did not cover organization. | Confirmed by reading the import | **accepted-fixed** | Membership port moved to `organization.api`; ArchUnit rule `otherModulesUseOnlyOrganizationApi` added. |
| 9 | 2 | low (suspicion) | `VehicleEntity:30`, list query | Eager `@ElementCollection` may cause N+1 on the list. | Not measured | **accepted-pending** | Inventory is small; measure with the SLO2 k6 run (WW-57) before optimising. |

## Reviewer limits and what remains un-reviewed

- Round 2 ran no database or HTTP tests (sandbox), so authorization findings 5 and tests of tenant isolation were verified by the coordinator, not by Codex.
- The reviewer did not run GitHub Actions; CI changes (including 6 and 7) have never executed on a runner.
- Findings were produced by one model family reviewing code produced by another; all fixes above were re-verified by running the tests.
