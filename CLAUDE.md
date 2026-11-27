# CLAUDE.md — Agent Guidelines

Refer to [AGENTS.md](AGENTS.md) for authoritative project rules, domain boundaries, architecture guidelines, and workflow requirements.

## Commands

All build and test tasks use Makefile targets:

- **Unit tests:** `make test`
- **Integration tests:** `make integration`
- **Frontend build & tests:** `make frontend-build`
- **Full check:** `make check`
- **Docs build:** `make docs-build`
- **E2E tests:** `make e2e`

## Operational Guidelines
- Do not duplicate rules from `AGENTS.md`.
- Never weaken assertions or remove tests to pass builds.
- Maintain domain boundaries as specified in architectural decisions.
