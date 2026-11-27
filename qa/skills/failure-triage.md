# Skill Stub: Failure Triage (`failure-triage`)

## Purpose
Investigate and classify automated test or verification build failures.

## Workflow
1. **Classify:** Determine if failure is a unit assertion failure, integration setup issue, or environmental timeout.
2. **Root Cause:** Examine stack traces and execution logs to pinpoint the breaking commit or test condition.
3. **Remediation:** Fix defects or update tests if rules changed legitimately. Never loosen test assertions.
