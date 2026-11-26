# 0002. Multi-tenancy with a shared schema

**Status:** Accepted · 2026-11-16

**Refined by** [ADR 0016](0016-api-conventions-and-tenant-isolation.md) (tenant-isolation safety net), 2026-11-25.

**Context.** One deployment serves several client organizations and one operator. Technicians work across clients; the fleet manager moves vehicles between them.

**Decision.** One database, one schema, an `organization_id` column on every tenant-owned table, applied in the repository layer. Only operator roles may query across organizations.

**Consequences.**
- Simple migrations and cross-organization operations (relocation, fleet overview).
- A missing filter is a data leak. Mitigation: an integration test per repository that loads data for two organizations and checks nothing crosses.

**Rejected.** Schema per tenant or database per tenant: migration and operations overhead with no benefit for the MVP.
