# 0001. Modular monolith

**Status:** Accepted · 2026-11-16

**Context.** Three developers, one VM, one pipeline, five weekly iterations. The guidelines require Spring Boot and a separate simulator; they do not require microservices.

**Decision.** One Spring Boot application with one module per area (`iam`, `organization`, `fleet`, `telemetry`, `booking`, `maintenance`, `billing`, `reporting`). Modules expose only their `api` package, depend on each other in one direction and react to each other through domain events. An architecture test (ArchUnit) fails the build on a violation.

**Consequences.**
- One build, one deployment, and booking plus quota checks run in a single transaction.
- No independent scaling; acceptable at this size.
- Boundaries depend on discipline, which is why the architecture test blocks the merge.

**Rejected.** Microservices: the operations cost and the distributed transaction needed for booking outweigh the benefits at this scale.
