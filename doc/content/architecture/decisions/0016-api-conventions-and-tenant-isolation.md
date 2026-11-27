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

## Addendum (WW-25, implementation) — status unchanged: Accepted

The mechanisms left open above were chosen and built for the vehicle API. The decision text is not rewritten; this section records what was built and what was found.

**Error format (implemented).** Every API error is RFC 9457 `application/problem+json` (`type`, `title`, `status`, `detail`, `instance`) with the stable refusal code as the top-level extension member `code`; validation failures (422, `VALIDATION_FAILED`) add `fields: [{field, message}]`. All existing codes and HTTP statuses are unchanged, so consumers that read `code` keep working. Controller errors go through `api/Problems`; the 401 and 403 written by the security filters (before MVC) use the same shape. One consequence: `instance` is the requested path, so two 404 bodies for different ids are no longer byte-identical; the no-existence-leak test compares them without `instance`.

**OpenAPI (implemented).** springdoc-openapi 3.2.0 (3.x targets Spring Boot 4; 3.2.1 was under two weeks old). `/v3/api-docs` and Swagger UI (`/swagger-ui.html`) are `permitAll` for GET only, everything else stays default-deny. Decision: public rather than administrator-only, because the document describes routes and schemas and no data, and Swagger UI is a static page that cannot present a bearer token when it is opened; "Try it out" still needs a pasted token and every real endpoint stays protected. Where even the route map should stay private, set `OPENAPI_ENABLED=false` (the paths then answer 404). A test asserts the vehicle paths and the `application/problem+json` error schema.

**Tenant-isolation safety net: PostgreSQL row-level security (implemented for `vehicle` and `vehicle_attribute`, migration V7).** Evaluated against the real table with Testcontainers; it works cleanly, so the Hibernate-filter alternative was not built.
- Policy: a row is visible and writable when the transaction-local setting `app.cross_organization` is `on` (operator roles and system work) or `organization_id` equals `app.organization_id`. With neither setting the policy matches nothing (fail-closed). `ENABLE` and `FORCE ROW LEVEL SECURITY`; unallocated vehicles (`organization_id` NULL) are visible only to operator scope.
- Binding: `TenantTransactionManager` (a `JpaTransactionManager`) runs `set_config(..., true)` when each transaction begins, from `TenantContext` (a thread-local scope). Transaction-local, so commit or rollback clears it and a pooled connection cannot carry one caller's scope to the next (tested). `TenantContextFilter` derives the scope after authentication: `FLEET_MANAGER` and `TECHNICIAN` are cross-organization, `CLIENT_MANAGER` and `EMPLOYEE` get their membership's organization, anyone else (including `ADMIN` and a membership without an organization) gets none. An account belongs to at most one client organization (Product Owner decision, 2026-11-27): a person who works for two client organizations has a separate account, with that organization's email, in each. Provisioning keeps this invariant (an invitation always creates a new identity, and an identity that already has a membership never binds another invitation); were it ever broken, organization roles spanning two organizations get no scope (fail-closed).
- The telemetry/MQTT thread has no caller: ingestion states `TenantContext.system(...)` explicitly, as does `FleetApi` (`SystemFleetApi`) and the telemetry latest-state read.
- Evidence (`TenantIsolationIT`, real PostgreSQL 18, application role not superuser): an unfiltered `findAll()` under a client-manager scope returns only that organization's rows; `findById` of another organization's vehicle and native SQL for it return nothing; with no scope every query returns nothing and an insert is refused by the policy; an organization scope cannot write another organization's row; operator scope sees every row.
- Database roles. A superuser or `BYPASSRLS` role ignores policies even with `FORCE`, and the Compose `POSTGRES_USER` is a superuser. The backend therefore connects as `workwheels_app` (created by `app/db/init/01-app-role.sh`: `LOGIN NOSUPERUSER NOBYPASSRLS`, DML only) while Flyway migrates as the schema owner (`DB_MIGRATION_USER`). The test suite uses the same split, so every integration test runs under row-level security. Running with a single superuser account (the default when `DB_MIGRATION_USER` is unset) works but gives no isolation; the init script runs only on a fresh database volume, so an existing local volume needs `make reset`.

**Limits found (not hidden).**
- Only work inside a Spring transaction is scoped. Raw JDBC in autocommit mode, outside any transaction, sees no tenant rows (fail-closed, but also a surprise). `VehicleJpaRepository` is therefore `@Transactional(readOnly = true)` so derived queries are covered, and the telemetry read joins `vehicle` inside an explicit system-scoped transaction.
- The scope is read when a transaction begins. A scope set inside a `@Transactional` method is too late; it must wrap the call (hence `SystemFleetApi` is not transactional and delegates to `VehicleService`).
- Row-level security guards only tables that have a policy. `vehicle_telemetry_state` has no organization column and is not covered; it is reachable only through vehicle ids that the vehicle policy already filtered. Future tenant-owned tables (bookings, trips, charges) need their own `ENABLE` + `FORCE` + policy in their migration, with a two-organization test.
- Foreign-key and unique checks are not filtered by policies (identifier uniqueness is global by design), so a client-scope write can learn that an identifier exists; client roles cannot create vehicles.
- Every transaction pays one extra statement when a scope is set.
- Referential-integrity checks and `ON DELETE CASCADE` run with the table owner's rights and bypass policies; this is expected.

## Amendment 2026-11-27 (PR #43 closeout) — public API documentation exception

This is a dated security-policy amendment, not a rewrite of the accepted decision. On 27 Nov 2026 the reviewer of PR #43 explicitly decided that the OpenAPI document and Swagger UI are public, in addition to health, info and status. **The Product Owner confirmed this decision on 2026-11-27.** The text of the original decision is unchanged.

- Rule: all API endpoints require a valid session or bearer token, except health, info, status, OpenAPI documentation (`/v3/api-docs`) and Swagger UI (`/swagger-ui.html`). Only GET is public. The public documentation does not grant access to protected resources and does not bypass role authorization, CSRF for browser mutations or tenant isolation; "Try it out" still needs a pasted token.
- Content rules: schemas and examples must not contain secrets, real records or personal data, and internal helper routes are not documented (`/api/v1/demo/*` and `/api/v1/csrf` are `@Hidden`). `OPENAPI_ENABLED=false` removes the routes (404) where even the route map must stay private.
- Evidence: `OpenApiIT` (anonymous documentation access; anonymous and wrong-role calls to protected routes denied; no secret-like or e-mail strings in the document; helper routes absent).

## Amendment 2026-11-27 (PR #67) — one client organization per account

Decided by the Product Owner. An account belongs to **at most one client organization**; a person who works for two client organizations has two accounts (one email address per organization). Several roles on that one account stay allowed (for example `FLEET_MANAGER` plus `CLIENT_MANAGER`).

- Provisioning: an invitation is refused with a conflict when the email or username already exists in Authentik, so a second client organization cannot be added through an invitation.
- Fail-closed: if the data ever shows organization roles in more than one client organization, `TenantContextFilter` gives that caller no tenant scope (no rows, never "all"). Tested in `TenantContextFilterTest`.
- Not enforced in the database: no constraint links a subject's memberships to a single client organization. Residual risk until a story needs it.
- Invitation email failure: when the mail cannot be sent, the invitation is **cancelled** (local row rolled back, Authentik invitation withdrawn) and the API answers `502 MAIL_UNAVAILABLE`; the administrator retries. If the withdrawal itself fails it is logged, and the leftover Authentik invitation provisions nobody because no local invitation matches it (`ProvisioningIT`).
