> Status: Draft — review consolidated 2026-12-07; not approved.

# Quickstart: how a reviewer will verify WW-33 (after implementation)

Implementation does not exist yet; these steps describe the later check. Nothing here touches data outside the test containers.

1. Read [spec.md](spec.md) and [review-questions.md](review-questions.md); confirm the PO answer on the AC2/AC3 rewording and Q2/Q4/Q5 is recorded with provenance, and the developer contracts (WW-105, WW-116, WW-35, WW-30, WW-87, WW-90) are agreed.
2. Confirm WW-105, WW-116 and WW-35 are merged; note the Flyway number the "relocation route" migration took.
3. Run `make test`, `make integration` (ITs, concurrency, two-tenant RLS, Cucumber `@REQ_WW-33`), `make frontend-build`, `make e2e`.
4. Check the concurrency tests assert committed rows (`current_hub`, hub occupancy, ticket status, history entries) and codes, not only HTTP counts.
5. Check the Xray Tests split from WW-48 carry `@REQ_WW-33 @TEST_WW-<n>` and follow the refinement in [traceability.md](traceability.md).
