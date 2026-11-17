# CI/CD and documentation deployment

## Continuous integration

The GitHub workflow `.github/workflows/ci.yml` runs for PRs to `main` and pushes to the active `WW-*` / `chore/**` development branches.

| CI job | Check |
| --- | --- |
| `Backend unit` | Java 21 / Maven Surefire tests |
| `Backend integration` | Maven `clean verify`, Failsafe and JaCoCo artifacts |
| `Frontend build` | React / TypeScript and Vite build |
| `MkDocs strict` | `mkdocs build -f doc/mkdocs.yml --strict` |
| `Security scan` | Trivy filesystem scan, HIGH and CRITICAL |
| `SonarQube` | Only runs real analysis if server, token and key are configured; **does not enforce a gate by default** |

Successful CI for the early skeleton: [GitHub Actions #43895351404](https://github.com/Amorim3000/work-wheels/actions/runs/43895351404). This proves the checks of that commit, not the still unconfigured tools.

## Architecture and documentation provenance

- The source [WW-21 architecture](https://work-wheels-tqs.atlassian.net/browse/WW-21) is now in `main`, merged via [PR #22](https://github.com/Amorim3000/work-wheels/pull/22).
- The documentation migration preserves the diagram and the seven Accepted ADRs. [ADR register](../architecture/decisions/index.md).
- `doc/content/` is the MkDocs source. `docs/` is reserved for TQS PDF deliverables.
- `.github/workflows/docs-deploy.yml` publishes MkDocs from `main` using the official GitHub Pages artifact deployment. The job can only succeed if GitHub Pages is enabled and the repository's visibility/plan permits it.
- Run strict docs locally as follows:

```bash
python -m pip install -r doc/requirements.txt
mkdocs build -f doc/mkdocs.yml --strict
```

## Project owner configuration still required

1. In **Settings → Pages**, select **GitHub Actions** as the build/deployment source. Verify the `Docs` workflow actually publishes and the URL resolves.
2. In **Settings → Rules**, protect `main`: require pull requests, independent review and the exact check names observed after running CI. This needs repository admin rights.
3. Supply `SONAR_TOKEN`, `SONAR_HOST_URL` and `SONAR_PROJECT_KEY` via repository secrets and variables. Run the job and prove the quality gate blocks failing code.
4. Supply Xray Cloud client credentials securely, map Jira Tests and verify the Xray import workflow creates a real Test Execution from JUnit/Cucumber results. See [Jira/Xray guide](jira-xray.md).
5. Provision a test VM or cloud environment, configure environment secrets and implement deployment/rollback. A Docker Compose file on its own is not an automated CD pipeline.
6. Add and test actual domain rules, integration tests, end-to-end flows and nonfunctional measurements as they are implemented.

**No merge or deployment should be automated without the team's review and the course's required evidence.**
