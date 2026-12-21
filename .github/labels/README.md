# Work Wheels labels

Use a type and the relevant areas. Add a risk marker or a pending dependency only when justified. These are repository labels for issues and pull requests. Runner labels belong to the VM configuration. No repository label grants access, confirms QA acceptance or bypasses a gate.

| Prefix | Values |
| --- | --- |
| `area:` | backend, frontend, devops, qa, observability, docs |
| `type:` | feature, fix, maintenance |
| `risk:` | critical |
| `needs:` | vm, evidence, human-review |

For WW-131 start with `type:maintenance`, `area:devops`, `area:observability` and `needs:vm`. Add `needs:human-review` when ready. Remove a pending marker only when its condition is resolved. Do not relabel unrelated work.

From a trusted checkout at the repository root:

```sh
python3 .github/labels/sync.py --offline
python3 -m unittest discover -s .github/labels
python3 .github/labels/sync.py
```

The last command reads all GitHub label pages using an authenticated GitHub CLI. It previews missing names and reports drift. A repository maintainer may run `python3 .github/labels/sync.py --apply` after reviewing the diff. This creates only missing labels on `github.com/Amorim3000/work-wheels`. It never edits colours or descriptions of existing labels, never deletes or assigns labels and does not run from a workflow. If an operation fails, recheck permissions and preview again. No access token belongs in Git.
