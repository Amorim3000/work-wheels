# Skill Stub: Invariant Testing (`invariant-testing`)

## Purpose
Verify system invariants that must always hold across all system states and domain transitions.

## Key Invariants
1. **Domain Purity:** Domain entities do not depend on framework/infrastructure classes.
2. **State Consistency:** Entities transition only through defined valid states.
3. **Tenant Isolation:** Data access and operations strictly enforce organization boundaries.
4. **Idempotency:** Re-executing idempotent actions produces identical state without side-effect errors.
