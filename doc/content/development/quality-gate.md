# SonarQube quality gate (Q1/Q2)

!!! warning "Status on 2026-11-19: not met in CI"
    No SonarQube or SonarQube Cloud instance, token, host URL or project key exists for this repository. The pipeline below was proven against a **local throwaway SonarQube container**, which is evidence of the pipeline logic only, **not** of Q1/Q2 compliance. A GitHub-hosted run is blocked until a server and the settings exist.

## What the workflow does

Since WW-104 the scanner runs as the last step of the single `Backend (unit, integration, Sonar)` job (`.github/scripts/sonar-scan.sh` runs only the scanner goal on the workspace of that job's one `mvn clean verify`, and fails closed if `target/classes` or `jacoco.xml` are missing); the `SonarQube quality gate` job aggregates the result. The script runs

```bash
mvn -B -ntp -f app/backend/pom.xml \
  org.sonarsource.scanner.maven:sonar-maven-plugin:5.9.0.7382:sonar \
  -Dsonar.projectKey=$SONAR_PROJECT_KEY -Dsonar.host.url=$SONAR_HOST_URL \
  -Dsonar.coverage.jacoco.xmlReportPaths=target/site/jacoco/jacoco.xml \
  -Dsonar.qualitygate.wait=true -Dsonar.qualitygate.timeout=300
```

`SONAR_TOKEN` is read from the environment by the scanner (never on the command line). The checkout uses `fetch-depth: 0` so SCM blame can date new code. `sonar.qualitygate.wait=true` makes Maven exit non-zero when the gate fails.

## Fail closed, no opt-out variable

The job is **always required**: if `SONAR_TOKEN`, `SONAR_HOST_URL` (repository secrets) or `SONAR_PROJECT_KEY` (repository variable) is missing the script exits 2 with an error naming the missing ones (values are never printed). We chose this over a `SONAR_REQUIRED` switch because an opt-out variable can be deleted or forgotten and would turn the gate back into a false green. The cost is that the check is red on every PR until SonarQube is provisioned. The ruleset script can drop this check explicitly (`INCLUDE_SONAR=false`) as a recorded, temporary exception.

Pushes to `WW-*` branches skip the job (the pull request run covers them); `main` pushes, pull requests and manual runs execute it.

**Fork and Dependabot pull requests** do not receive repository secrets, so the job fails closed for them. Decision: this is acceptable because the team has no external contributors and Dependabot updates are already consolidated by a maintainer branch; re-push the branch inside the repository to get a real analysis. Alternatively add the three settings as Dependabot secrets.

## Edition limits (verified)

SonarQube **Community Build 26.11** rejects `sonar.pullrequest.*` and `sonar.branch.name` ("Developer Edition or above is required", `docs/reports/2026-11-19/ww-58/probe-community-pr-branch-params.log`). Consequences with Community: there is one analysis state per project (last run wins), runs are serialised by a workflow `concurrency` group, and there is no pull request decoration. If Developer Edition or SonarQube Cloud is used, set repository variable `SONAR_PR_ANALYSIS=true`: the workflow then passes `sonar.pullrequest.key/branch/base` for PR decoration.

## Quality gate `ww-new-code` (clean-as-you-code)

Created through the API on the local server; it must be recreated on the real server (`docs/reports/2026-11-19/ww-58/quality-gate-definition-ww-new-code.json`).

| Condition on new code | Fails when | Why |
| --- | --- | --- |
| Coverage | below 80% | The Sonar way default, no artificial threshold |
| Duplicated lines | above 3% | Sonar way default |
| Reliability rating | worse than A | Requested criterion |
| Security rating | worse than A | Requested criterion |
| Maintainability rating | worse than A | Cheap, standard clean-as-you-code |
| Security hotspots reviewed | below 100% | Requested criterion |
| Issues | more than 0 | Sonar way default (inherited by the copy) |

New code definition: the server default `previous version` was replaced by `number of days = 30` for the project, so every pull request is judged on recently changed lines.

## Behaviour observed locally (read before trusting a green)

- **The first analysis of a project passes vacuously**: there is no baseline, so new-code conditions have no data. It only establishes the baseline. A project's first run proves nothing about quality.
- With zero new lines the new-code conditions are not evaluated, so an unchanged tree is green even if old code has issues (the existing `java:S4502` CSRF finding in `SecurityConfiguration` is not on new code and does not fail the gate).
- The coverage condition is **not evaluated for a small change**: 7 new uncovered lines produced `new_coverage=0.0` with condition status OK; 20+ new lines produced `ERROR`. Small PRs can therefore slip through on coverage. This matches SonarSource community answers (conditions on coverage ignored below 20 new lines); one moderator reply says it can be switched off under General Settings, Quality Gate, which we did **not** verify on 26.11. An admin should check that setting.
- Overall coverage of the clean tree was 87.9% (JaCoCo, imported from `target/site/jacoco/jacoco.xml`).
- Sonar's "SCA dependency analysis" is skipped on Community; dependency scanning is the Trivy `Security scan` job (Q3).

## Local evidence (not GitHub-hosted)

Directory `docs/reports/2026-11-19/ww-58/`, local SonarQube Community 26.11.0.134175 in a throwaway container on port 9100 (removed afterwards; its URL, admin password and token are not recorded):

| File | Scenario | Result |
| --- | --- | --- |
| `run-0-fail-closed-missing-config.log` | Token and project key unset | exit 2, no analysis |
| `run-1-clean-baseline.log` | Clean tree, first analysis | gate PASSED (vacuous baseline) |
| `run-2-clean-no-new-lines.log` | Clean tree again | PASSED (0 new lines) |
| `run-3-bad-code-FAIL.log`, `gate-fail-project-status.json`, `fail-new-code-issues.txt` | Throwaway commit with untested class, SQL concatenation, hard-coded password | gate FAILED, Maven `BUILD FAILURE`, exit 1. New security rating C, new issues 1, new coverage 0.0 |
| `run-4-good-new-code-PASS.log`, `gate-pass-new-covered-code.json` | Throwaway commit with clean, unit-tested class | PASSED, new coverage 100%, all ratings A |

The hard-coded password constant and the null dereference in the failing class were **not** flagged by the default rule set; only the dynamic SQL (`java:S2077`) and the untested code failed the gate. Do not read the demo as full vulnerability detection.

## Administrator steps to make Q1/Q2 real

1. Provide a SonarQube server reachable from GitHub-hosted runners (or SonarQube Cloud). A localhost container is not reachable from Actions.
2. Create the project and a token with *Execute Analysis*; recreate gate `ww-new-code` and make it the project gate.
3. Add repository secrets `SONAR_TOKEN`, `SONAR_HOST_URL` and variable `SONAR_PROJECT_KEY` (Settings, Secrets and variables, Actions). Optionally `SONAR_PR_ANALYSIS=true` on Developer Edition or Cloud. On SonarQube Cloud (`SONAR_HOST_URL=https://sonarcloud.io`) also add the variable `SONAR_ORGANIZATION` (organization key); without it the script fails closed. Turn off Automatic Analysis in the SonarQube Cloud project, or CI analysis is rejected.
4. Open one clean PR (expect green) and one PR with deliberately failing code (expect red), record both run URLs and the dashboard URL in the WW-58 Jira ticket, then add `SonarQube quality gate` to the ruleset.
