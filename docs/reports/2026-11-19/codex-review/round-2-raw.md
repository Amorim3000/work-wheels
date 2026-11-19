## Findings

1. **Medium — [SecurityConfiguration.java](app/backend/src/main/java/pt/ua/workwheels/iam/SecurityConfiguration.java:44)**  
   **SUSPICION.** The role rule matches `HttpMethod.GET`, then falls through to `.anyRequest().authenticated()`. The controller exposes `@GetMapping` handlers at [VehicleController.java](app/backend/src/main/java/pt/ua/workwheels/fleet/adapter/web/VehicleController.java:44) and line 49. Spring MVC can serve those handlers for `HEAD`; that request misses the GET role rule. Employee and technician test identities have local memberships, and `organizationScope` uses membership for any non-fleet-manager role. This may let them distinguish existing from missing vehicle IDs through `HEAD` response status, despite ordinary GET tests expecting 403. **Consequence:** resource-existence disclosure outside the intended role matrix. **Fix:** apply the same role rule to `HEAD` and add HEAD tests for list and foreign vehicle IDs. I could not exercise HTTP behavior locally because the environment blocks socket operations.

2. **Medium — [.github/scripts/test-summary.py](.github/scripts/test-summary.py:74)**  
   **CONFIRMED:** A synthetic report with one skipped JUnit test and one pending Cucumber scenario, run as `python3 .github/scripts/test-summary.py … --require-tests`, printed a warning and exited `0`. The workflow uses `--require-tests` at [ci.yml](.github/workflows/ci.yml:53), but the script only fails when total JUnit tests are zero; it also treats missing Cucumber JSON as informational. **Consequence:** disabled or pending required checks can leave the job green, and missing Cucumber evidence is not independently blocking. **Fix:** fail when required tests/scenarios are skipped or pending, and require a nonempty Cucumber report in the integration job.

3. **Low — [.github/scripts/trivy-summary.py](.github/scripts/trivy-summary.py:25)**  
   **CONFIRMED:** A synthetic Trivy report containing every required target but `Packages: []` for each passed the coverage script with exit `0`. It checks target names, not whether dependencies were extracted. **Consequence:** a present but empty scan result can satisfy the coverage guard. **Fix:** require nonzero package counts for required nonempty manifests and a nonempty Java SBOM; fail closed if extraction is empty.

4. **Medium — [VehicleController.java](app/backend/src/main/java/pt/ua/workwheels/fleet/adapter/web/VehicleController.java:18)**  
   **CONFIRMED.** Fleet imports `pt.ua.workwheels.organization.MembershipService` directly; that interface is in the organization root package, not `organization.api`. ADR 0001 says modules expose only their `api` package. The ArchUnit rules cover fleet and telemetry boundaries but do not enforce organization’s boundary. **Consequence:** fleet depends on an organization implementation-level contract, and this violation is not caught by the current architecture tests. **Fix:** expose the membership port from `organization.api` and add an organization boundary rule.

5. **Low — [VehicleEntity.java](app/backend/src/main/java/pt/ua/workwheels/fleet/adapter/persistence/VehicleEntity.java:30)**  
   **SUSPICION.** `attributes` is an eager `@ElementCollection`; the list repository uses plain `findAllByOrderByIdentifierAsc()` at [VehicleJpaRepository.java](app/backend/src/main/java/pt/ua/workwheels/fleet/adapter/persistence/VehicleJpaRepository.java:11), with no fetch plan or batching. This can produce per-vehicle collection queries. **Consequence:** list-query cost may grow with inventory size. **Fix:** measure SQL query counts and use batching or a deliberate projection/fetch plan if confirmed. I could not measure it against PostgreSQL in this environment.

The ordinary GET organization checks look deliberate: the API IT has positive controls, verifies list isolation, and compares a foreign-ID 404 body with a missing-ID 404. Request DTOs contain no `state` or `organizationId`, and the IT explicitly sends those fields to verify they do not change stored values. The optional PUT version and last-write-wins behavior are documented in the contract, so I did not report them as defects.

## Mutations tried

| Mutation in `/tmp` copy | Test result |
|---|---|
| Disable the vehicle type lock | **Caught:** `VehicleTest.typeCanChangeOnlyWhileAvailable` failed; 1 failure out of 32. |
| Remove the organization filter from `VehicleService.list` | **Not determined:** `VehicleApiIT` errored before assertions; Docker was unavailable to Testcontainers. |
| Drop `uq_vehicle_identifier` from the migration | **Not determined:** same Docker/Testcontainers setup failure before assertions. |
| Flip telemetry upsert condition from `<` to `>` | **Not determined:** `JdbcLatestTelemetryStoreIT` errored before assertions; Docker was unavailable. |
| Add a Spring dependency to fleet domain | **Caught:** `ArchitectureTest.fleetDomainHasNoFrameworkDependencies` failed. |
| Add a telemetry dependency on `fleet.application` | **Caught:** `TelemetryArchitectureTest.telemetryReachesFleetOnlyThroughItsApi` failed. |

## Execution

- Offline `mvn -B -ntp -o clean verify`: **failed** after 90 Surefire tests, with 5 `SecurityApiTest` errors caused by Mockito’s inline mock maker being unable to self-attach.
- Focused unit/architecture run (`VehicleTest,ArchitectureTest,TelemetryArchitectureTest`): **38 tests passed**.
- Failsafe integration run: **58 errors**, with Testcontainers unable to find Docker and socket operations denied; database and HTTP assertions were not reached.
- `actionlint` on all workflow YAML files: **passed**.
- The original worktree was left unchanged; all mutations and generated files were confined to the requested `/tmp` copy.

Codex session ID: 01a1f60f-294c-7062-b5b9-c01f81201009
Resume in Codex: codex resume 01a1f60f-294c-7062-b5b9-c01f81201009
