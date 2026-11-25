# 0015. VM deployment: reverse proxy, broker credentials and databases

**Status:** Accepted · 2026-11-25 (product-owner review of the [product specification](../../requirements/product-specification.md)).

**Context.** Only the local Docker Compose file exists. It binds every port to `127.0.0.1`, runs Mosquitto without authentication for local development, and PR #43 adds Authentik with its own PostgreSQL 16 container next to the application's PostgreSQL 18. The deployment to the course VM (I3) needs HTTPS for sign-in, a broker that is not open, and must fit a small VM; Authentik alone recommends about 2 GB of memory.

**Decision.**
- **nginx** is the only public entry point. It terminates **HTTPS**, serves the web client and proxies `/api` to the backend on the same origin (needed by ADR 0014). All other containers stay bound to `127.0.0.1` or the internal Compose network. The certificate source (Let's Encrypt needs a publicly reachable domain; otherwise a UA certificate or a self-signed one) is confirmed with the teaching staff when the VM is known.
- **Mosquitto requires authentication** on the VM, with two least-privilege users: `ww-telemetry-pub` (the simulator) may only publish to `fleet/+/telemetry`; `ww-telemetry-sub` (the backend) may only subscribe to it. The access lists extend to the fault and lock event topics of ADR 0006 when those are defined. Passwords are random (`openssl rand -base64 24`), live in the VM's `.env` and in GitHub Secrets for CD, and are **never committed**; the repository holds only `.env.example` with placeholders. Anonymous access remains for local development only.
- **One PostgreSQL server** holds both the application database and the Authentik database, as two databases with separate users, instead of two PostgreSQL containers, provided the Authentik release supports that PostgreSQL major version; otherwise the separate container stays and the reason is recorded.

**Consequences.**
- Sign-in works over HTTPS and the session cookie can be `Secure`.
- A leaked simulator password cannot read telemetry or publish elsewhere.
- One database container less on the VM; backups cover both databases.
- CD (I3) must create the broker users and the second database from the environment.

**Rejected.**
- Exposing the backend, the broker or the database ports publicly.
- Committing fixed "invented" credentials: secrets in Git break `AGENTS.md` and the QA manual and are flagged by the scanner.
- Caddy or Traefik: nginx is already used by the frontend image.
