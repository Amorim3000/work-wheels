# WW-25 acceptance tests: contract, status and Xray plan

Jira [WW-25](https://work-wheels-tqs.atlassian.net/browse/WW-25) (US05, register and edit fleet vehicles), QA task [WW-56](https://work-wheels-tqs.atlassian.net/browse/WW-56). Specification: [us05.md](../requirements/user-stories/us05.md).

!!! info "Status on 2026-11-19: implemented on branch `WW-25-vehicle-registration`, pending review"
    All 8 Cucumber scenarios (7 Xray Tests, one outline with 2 examples) run in `mvn verify` and pass against the real application, real PostgreSQL 18 (Testcontainers), the real Flyway migration and real signed test tokens. The Product Owner has **not** confirmed the contract: see [vehicle contract hypotheses](../requirements/vehicle-contract.md). WW-25 is not Done until review and the Product Owner decisions.

## 1. API contract

The contract was first proposed by QA and is now implemented; every value that is not fixed by an approved acceptance criterion is a hypothesis listed with rationale, examples and the open N8 conflict (explicit activation versus "created available") in [vehicle contract hypotheses](../requirements/vehicle-contract.md).

## 2. Scenarios

File: `app/backend/src/test/resources/features/fleet/vehicle-registration.feature`. Each scenario carries `@TEST_<key>` of an atomic Xray Test, created from the 4-scenario collection WW-40 (which stays as the parent specification) and linked to WW-25 with the `Test` link. The feature-level `@wip` and the `@blocked` tags were removed; no scenario is filtered out.

| Criterion | Xray Test | Scenario | Result on 2026-11-19 (real run) |
|---|---|---|---|
| AC1 create as available | WW-60 | 1 | pass |
| AC2 duplicate rejected | WW-61 | 1 | pass |
| AC3 edit visible | WW-62 | 1 | pass |
| AC4 listed once | WW-63 | 1 | pass |
| AC5 invalid, no partial change | WW-64 | outline, 2 examples | pass (both) |
| AC6 reserved vehicle keeps state | WW-65 | 1 | pass: `RESERVED` is set by writing the row through the repository (fixture, no mock) |
| AC7 tenant isolation | WW-66 | 1 | pass, with positive controls (the owning client manager and the fleet manager do see the vehicle; status is asserted `200`, so an error response cannot satisfy it) |

Result of `mvn -B clean verify`: unit tests 45 run, 0 failed; integration tests 41 run, 0 failed, of which `AcceptanceIT` (Cucumber) 8 scenarios, 0 failed, 0 skipped, 0 pending. Pending and undefined steps were checked with a throwaway probe: this setup reports both as errors (red), never as passed.

Changes to the original scenarios, to be reviewed: the AC6 scenario now edits attributes and keeps the type `ELECTRIC_BIKE`, because the proposed rule H8 rejects a type change on a non-available vehicle (that rejection is covered by the integration tests); the AC7 scenario allocates the vehicle to a second synthetic organization (test-only membership of `joana.reis`) and adds the positive controls.

Run them yourself:

```bash
cd app/backend
mvn -B verify          # runs unit tests, then the integration and Cucumber suites; needs Docker
```

Beyond Cucumber, `VehicleApiIT` covers concurrent duplicate registration (12 threads: one `201`, eleven `409`, one row), concurrent edits with the same `version`, role gates, organization isolation, and every state rule; `VehicleTest` covers the domain rules without Spring; `ArchitectureTest` enforces the module boundaries.

## 3. Remaining hand-off

1. Product Owner decisions on the hypotheses (types, required attributes, N8, roles).
2. Test identities are synthetic RS256 tokens validated with the production issuer and audience rules; they prove API authorization, not Authentik.
3. Allocation of a vehicle to an organization (US01) and booking (US10) do not exist; their states are produced by fixtures.

Steps never contain assertions that can pass without the endpoint: every `Then` reads the HTTP response of the running application.

## 4. Xray import

Workflow `.github/workflows/xray-import.yml` (manual) downloads the CI artifact `cucumber-reports`, refuses to continue when a scenario lacks a `@TEST_<key>` tag (an unmapped scenario could create new Tests), and posts `cucumber.json` to `POST /api/v2/import/execution/cucumber` after authenticating. It replaces the JUnit importer, which creates Tests for unmapped test cases. Tag form `@TEST_<key>` follows the sample Cucumber JSON of the [Xray Cloud REST v2 documentation](https://docs.getxray.app/display/XRAYCLOUD/Import+Execution+Results+-+REST+v2); the exact matching rules are not stated there and **must be confirmed by the first real import**.

**Executed imports: none.** Blocker: no Xray Cloud API key is stored as `XRAY_CLIENT_ID` / `XRAY_CLIENT_SECRET` (repository secrets list is empty; the Atlassian MCP has no tool to create an Xray key; the GitHub account is not an admin). A Jira API token is not an Xray key. Admin steps are in the gap register G-01 in the quality manual PR (WW-55). Until a Test Execution exists, no result is recorded in Xray.
