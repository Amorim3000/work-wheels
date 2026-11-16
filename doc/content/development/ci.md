# CI and documentation deployment

## Required checks

- `CI / backend`: `mvn clean verify` (Surefire unit and Failsafe `*IT` tests), JaCoCo XML artifact
- `CI / frontend`: TypeScript checking and Vite production build
- `CI / mkdocs`: `mkdocs build --strict`
- `CI / security`: dependency filesystem scan with Trivy (HIGH/CRITICAL)
- `Docs / deploy`: publish MkDocs via the GitHub Pages artifact workflow from `main`
- `E2E / playwright`: separate manual workflow, not part of every PR build

## Pending external configuration

1. Enable **GitHub Pages → GitHub Actions** in repository settings; a repository admin may need to enable Pages for a private repository.
2. Set **rulesets/branch protection**: require PR, 1 human approval, and the required backend/frontend/docs/security checks (after confirming exact job names). Without admin rights this cannot be enforced.
3. Set `SONAR_TOKEN`, `SONAR_HOST_URL`, and `SONAR_PROJECT_KEY` for SonarQube; configure the new-code quality gate and verify it blocks the PR. The skeleton only collects JaCoCo coverage and does not claim Sonar compliance.
4. Configure Jira, Xray Cloud credentials and a test-execution mapping. Do not mark PM5/T1/T3 complete until actual results are imported and visible in Xray.
5. Configure a VM/staging and deployment secrets before adding CD; deploying solely because a skeleton exists is unsafe.

**Safety:** no auto-merge, no hidden publish, no production credentials committed. GitHub Actions workflow runs are evidence of their own result, not proof that unconfigured dashboards or deployments work.
