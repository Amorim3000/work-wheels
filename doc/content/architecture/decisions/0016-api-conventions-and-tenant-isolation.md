# 0016. API conventions and tenant-isolation safety net

**Status:** Accepted · 2026-11-25 (product-owner review of the [product specification](../../requirements/product-specification.md)). It **refines** [ADR 0002](0002-multi-tenancy.md), whose shared-schema model is unchanged.

**Context.** The API is REST under `/api/v1` with stable refusal codes, but the error format was not fixed and no OpenAPI document exists. ADR 0002 relies on every repository query filtering by `organization_id`; a single forgotten filter leaks another client's data, and the only mitigation is a test per repository.

**Decision.**
- **Errors** use RFC 9457 *Problem Details* (`application/problem+json`, supported natively by Spring) with an extra `code` property carrying the stable refusal code (`QUOTA_EXCEEDED`, `OVERLAP`, `MAX_DURATION`, `VEHICLE_UNAVAILABLE`, `UNAUTHENTICATED`, `ACCESS_DENIED`, …).
- An **OpenAPI** document and Swagger UI are generated from the code (springdoc) from I3 on and linked from the README and the product specification.
- `/bookings` (the plan) and `/trips` (the actual use) stay separate resources.
- **Tenant-isolation safety net:** in addition to the explicit filter and the two-organization repository tests, tenant-owned tables are protected automatically, by PostgreSQL row-level security or a Hibernate filter bound to the tenant context, so that a forgotten `WHERE` returns nothing instead of another client's rows. The mechanism is chosen when the first tenant-owned repository is built (I3), knowing their limits: a Hibernate filter does not apply to `find()`/`getReference()` by id or to native SQL; row-level security is bypassed by the table owner unless `FORCE ROW LEVEL SECURITY` is set or the application connects with a non-owner role. Operator roles keep their explicit cross-organization access.

**Consequences.**
- The frontend and tests can rely on one error shape.
- The API is documented for the frontend and the teaching staff without hand-written pages.
- The safety net adds a small amount of configuration per tenant-owned table.

**Rejected.**
- A custom error body: Problem Details is the standard and needs no extra code.
- Relying only on the explicit filter: a single mistake becomes a data leak.
