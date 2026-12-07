> Status: Draft for review, not approved. Prepared 2026-12-07.

# Quickstart: how a reviewer will verify WW-33 (after implementation)

Nothing here modifies data outside the test containers. Implementation does not exist yet; these steps describe the later check.

1. Read [spec.md](spec.md) and [review-questions.md](review-questions.md); confirm Q1–Q7 are decided and recorded in the Clarifications section with their tier.
2. Confirm WW-105 and WW-116 are merged, and note the Flyway version this story's migration took (`ls app/backend/src/main/resources/db/migration`).
3. Run the checks (each starts its own throwaway containers):
   - `make test` — domain unit tests (`Relocation`, reason codes, idempotent `complete`).
   - `make integration` — Testcontainers PostgreSQL ITs (atomic move, concurrency, two-tenant RLS) and Cucumber `@REQ_WW-33` scenarios.
   - `make frontend-build` — ticket page relocation fields.
   - `make e2e` — Playwright relocation journey with axe.
4. In the integration report, check the concurrency tests assert committed rows (hub counts, `vehicle.current_hub`, `completed_at`) and reason codes, not only HTTP status counts.
5. Check the Xray Tests split from WW-48 carry `@REQ_WW-33` and `@TEST_WW-<n>` tags, and that WW-48's cross-organization and multi-vehicle content was re-scoped (traceability.md).
