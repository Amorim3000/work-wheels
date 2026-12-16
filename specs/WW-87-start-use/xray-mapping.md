# WW-87 Xray preparation (WW-94)

The prepared mapping splits umbrella Test WW-94 into planned criterion Tests plus one cross-cutting Test. QA must create/identify real Xray keys before replacing the placeholders. This table is a mapping only; no key, import, run, or evidence is claimed.

| Planned Test | WW-94 source | Scope | Traceability / feature tags |
|---|---|---|---|
| `WW-94-AC1` | criterion 1 | Reserved booking start and deposit confirmation | `-AC1`, `@AC1` |
| `WW-94-AC2` | criterion 2 | Vehicle selection, eligibility and replacement | `-AC2`, `@AC2` |
| `WW-94-AC3` | criterion 3 | Immediate use | `-AC3`, `@AC3` |
| `WW-94-AC4` | criterion 4 | Payment refusal, retry and recovery | `-AC4`, `@AC4` |
| `WW-94-AC5` | criterion 5 | Ownership, authorization and tenant privacy | `-AC5`, `@AC5` |
| `WW-94-AC6` | criterion 6 | No-show deadline and release | `-AC6`, `@AC6` |
| `WW-94-AC7` | criterion 7 | Reservation window opens | `-AC7`, `@AC7` |
| `WW-94-AC8a` | criterion 8a | Hold and payment outcomes | `-AC8a`, `@AC8` |
| `WW-94-AC8b` | criterion 8b | Durable idempotency/retry | `-AC8b`, `@AC8` |
| `WW-94-AC8c` | criterion 8c | Billing privacy and ledger invariants | `-AC8c`, `@AC8` |
| `WW-94-X` | cross-cutting item | Concurrency, restart, SLO7, isolation and abuse limits | `-X`, `@concurrency`, `@restart`, `@isolation`, `@SLO7` |
