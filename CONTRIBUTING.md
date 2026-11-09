# Contributor guidelines

## Workflow
1. Pick a story from the iteration board in Jira (`FLT-123`).
2. Branch from `main`: `FLT-123-short-description`. One branch per story.
3. Commit messages start with the key: `FLT-123 add quota check on booking`.
4. Open a pull request using the template. Title starts with the key.
5. CI must be green and another member must approve. Merge by squash.

## Code style (key choices)
- Java 21, Google-style formatting (4-space indent acceptable, be consistent).
- Layered packages: boundary / service / data / domain.
- Business rules in domain/service, never in controllers.
- Inject `Clock` for anything time-dependent.
- Test names state the rule (`bookingIsRefusedWhenDepartmentQuotaIsFull`), one reason to fail each.

## Review checklist
- [ ] Story key in branch, commits and PR
- [ ] Acceptance criteria covered by a Gherkin scenario or test
- [ ] Business rule has a unit test; would it fail if the rule were broken?
- [ ] No secrets, no real personal data
- [ ] Quality gate passes; no new hotspots left unreviewed
- [ ] AI-generated parts reviewed line by line by the author

## References
- Lab guides (JUnit, Spring Boot test slices, Cucumber, Playwright) and QA Manual in `docs/`.
