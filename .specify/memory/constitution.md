# Specify Constitution — Work Wheels

This document defines governing technical principles for Work Wheels development derived from `AGENTS.md` and project ADRs.

## Principles

1. **QA Process Compliance**
   - Follow TQS 2026/27 QA guidelines.
   - All stories require Gherkin acceptance criteria, unit tests for domain logic, and integration tests for adapters.

2. **Domain Isolation**
   - Work Wheels is a modular monolith containing domains: `iam`, `organization`, `fleet`, `telemetry`, `booking`, `maintenance`, `billing`, and `reporting`.
   - Core domain code MUST NOT depend on Spring, JPA, or MQTT framework classes.
   - Modules communicate across boundaries exclusively via exposed `api` interfaces.

3. **Feature Scope & Skeleton Integrity**
   - Implement only explicitly requested features.
   - Do not invent code for unassigned domains.

4. **Testing Integrity**
   - Tests verify system rules independently from specific implementations.
   - Assertions must never be weakened or removed to make builds pass.

5. **Secrets & Privacy**
   - No hardcoded secrets, credentials, or production data. Use synthetic test fixtures only.
