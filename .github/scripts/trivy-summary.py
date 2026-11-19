#!/usr/bin/env python3
"""Prove what the Trivy dependency scan actually covered (WW-58, Q3) and fail if an ecosystem was not scanned.

A vulnerability scan that silently found no manifests would be a false green.
Usage: trivy-summary.py <trivy-json> <required-target-substring>...
"""
import json
import os
import sys

report = json.load(open(sys.argv[1]))
required = sys.argv[2:]
rows, vulns, targets = [], [], []
for r in report.get("Results", []):
    v = r.get("Vulnerabilities") or []
    rows.append(f"| {r['Target']} | {r.get('Type', '')} | {len(r.get('Packages', []))} | {len(v)} |")
    targets.append(r["Target"])
    vulns += [f"- {x['VulnerabilityID']} {x['PkgName']} {x['InstalledVersion']} ({x['Severity']}, fixed in {x.get('FixedVersion', 'n/a')})" for x in v]
text = "### Trivy dependency scan coverage\n\n| Target | Type | Packages | HIGH/CRITICAL (fixed available) |\n| --- | --- | --- | --- |\n" + "\n".join(rows) + "\n"
if vulns:
    text += "\nFindings:\n" + "\n".join(vulns) + "\n"
print(text)
if os.environ.get("GITHUB_STEP_SUMMARY"):
    open(os.environ["GITHUB_STEP_SUMMARY"], "a").write(text)
empty = [r["Target"] for r in report.get("Results", []) if any(m in r["Target"] for m in required) and not r.get("Packages")]
if empty:
    print(f"::error title=Dependency scan extracted nothing::Required target(s) with zero packages: {', '.join(empty)}")
    sys.exit(1)
missing = [m for m in required if not any(m in t for t in targets)]
if missing:
    print(f"::error title=Dependency scan coverage gap::No scanned target matched: {', '.join(missing)}")
    sys.exit(1)
