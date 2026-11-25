# QA Handoff Contract

## 1. Feature Context
- **Jira Key:** [e.g. WW-30]
- **Branch / PR:** [e.g. feature/WW-30-vehicle-booking]
- **Author / Agent:** [Developer / Agent ID]

## 2. Mandatory Verification Checklist
- [ ] Feature specifications defined in `specs/` in Given/When/Then format.
- [ ] Core domain model remains free of infrastructure imports (Spring, JPA, MQTT).
- [ ] Business logic unit tests pass (`make test`).
- [ ] Integration and Cucumber acceptance tests pass (`make integration`).
- [ ] Frontend tests and build pass (`make frontend-build`).
- [ ] Verification suite passes cleanly (`make check`).
- [ ] No hardcoded secrets, keys, or personal data committed.

## 3. Evidence of Execution
Provide test execution logs or outputs proving all checks passed.

## 4. Sign-Off
- **Developer Handoff:** Completed
- **QA Verification:** Pending / Approved
