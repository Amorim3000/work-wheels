# 0004. Authentik as identity provider

**Status:** Accepted · 2026-11-16

**Refined by** [ADR 0014](0014-browser-sign-in-and-account-provisioning.md) (backend-for-frontend sign-in for the web client), 2026-11-25.

**Context.** The platform needs registration, authentication and role-based access for four kinds of users. Password handling is not something we want to own.

**Decision.** Authentik provides OIDC sign-in (authorization code with PKCE). Spring Security validates its JWTs as a resource server and reads roles from the groups claim. Organizations, departments and memberships live in our database, keyed by the token's `sub`.

**Consequences.**
- No credential code in our application.
- More infrastructure: Authentik server, worker and a database. Pin one version and copy its official Compose file.
- E2E tests need a reproducible instance: groups and the persona users are created from a blueprint stored in the repository.
- Unit and integration tests use `spring-security-test` tokens and do not need Authentik.

**Rejected.** Own JWT issuing with Spring Security: less infrastructure, but we would own credential storage and registration flows.