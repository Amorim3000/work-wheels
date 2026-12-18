# WW-30 PIT run

- Command: `./mvnw -B -ntp org.pitest:pitest-maven:mutationCoverage`
- Environment: local isolated composition of the WW-30 worktree and dependency branches WW-24, WW-33 and WW-86; not PR-head CI.
- Scope: `pt.ua.workwheels.booking.domain.*` with domain unit tests.
- Result: 84 generated, 84 killed, 0 survived, 0 no coverage; line coverage 138/149 (93%); test strength 100%.
- Raw report: [`mutations.xml`](mutations.xml), SHA-256 `ddbfd76746c188a60f7456cd74cf034dcf5da14d72b58703d915ccc40f73a513`.

The report is scoped to the current focused tests and this local composition. It does not claim complete integration coverage, independent review, or PR CI.
