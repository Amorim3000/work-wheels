#!/usr/bin/env python3
"""Publish test, Cucumber and JaCoCo numbers to the GitHub job summary (WW-58).

Skipped and pending work must be visible, never hidden behind a green check.
Exit 1 when no test report exists at all (a build that ran no tests is not green).
Usage: test-summary.py <backend-dir> [--require-tests] [--require-cucumber] [--require-both]
"""
import glob
import json
import os
import sys
import xml.etree.ElementTree as ET


def junit(patterns):
    tot = {"tests": 0, "failures": 0, "errors": 0, "skipped": 0}
    files = [f for p in patterns for f in glob.glob(p)]
    for f in files:
        root = ET.parse(f).getroot()
        for k in tot:
            tot[k] += int(root.get(k, 0))
    return len(files), tot


def cucumber(path):
    counts = {}
    if not os.path.exists(path):
        return None
    for feature in json.load(open(path)):
        for el in feature.get("elements", []):
            if el.get("type") != "scenario":
                continue
            steps = [s.get("result", {}).get("status", "undefined") for s in el.get("steps", [])]
            # A scenario without executed steps proves nothing: count it as undefined, never passed.
            status = next((s for s in ("failed", "undefined", "pending", "skipped") if s in steps), "passed" if steps else "undefined")
            counts[status] = counts.get(status, 0) + 1
    return counts


def jacoco(path):
    if not os.path.exists(path):
        return None
    out = {}
    for c in ET.parse(path).getroot().findall("counter"):
        covered, missed = int(c.get("covered")), int(c.get("missed"))
        out[c.get("type")] = (covered, covered + missed)
    return out


def main():
    base = sys.argv[1]
    nfiles, t = junit([f"{base}/target/surefire-reports/TEST-*.xml", f"{base}/target/failsafe-reports/TEST-*.xml"])
    _, unit = junit([f"{base}/target/surefire-reports/TEST-*.xml"])
    _, it = junit([f"{base}/target/failsafe-reports/TEST-*.xml"])
    cuc = cucumber(f"{base}/target/cucumber-reports/cucumber.json")
    jac = jacoco(f"{base}/target/site/jacoco/jacoco.xml")
    md = ["### Backend test summary", "", f"JUnit report files: {nfiles} (unit/Surefire tests={unit['tests']}, integration/Failsafe tests={it['tests']})", "",
          "| Tests | Failures | Errors | Skipped |", "| --- | --- | --- | --- |",
          f"| {t['tests']} | {t['failures']} | {t['errors']} | {t['skipped']} |", ""]
    if cuc is not None:
        md += ["Cucumber scenarios: " + (", ".join(f"{k}={v}" for k, v in sorted(cuc.items())) or "none"), ""]
    else:
        md += ["Cucumber: no cucumber.json produced", ""]
    if jac:
        md += ["| JaCoCo | Covered | Total | % |", "| --- | --- | --- | --- |"]
        for k in ("LINE", "BRANCH", "INSTRUCTION"):
            if k in jac:
                c, n = jac[k]
                md.append(f"| {k.lower()} | {c} | {n} | {100 * c / n:.1f} |" if n else f"| {k.lower()} | 0 | 0 | n/a |")
    else:
        md += ["JaCoCo: no jacoco.xml (unit-only jobs do not produce it)"]
    text = "\n".join(md) + "\n"
    print(text)
    if os.environ.get("GITHUB_STEP_SUMMARY"):
        with open(os.environ["GITHUB_STEP_SUMMARY"], "a") as f:
            f.write(text)
    hidden = t["skipped"] + sum(v for k, v in (cuc or {}).items() if k not in ("passed", "failed"))
    if hidden:
        print(f"::warning title=Skipped or pending tests::{hidden} skipped/pending test or scenario item(s); they are NOT evidence of passing behaviour")
    if "--require-tests" in sys.argv and hidden:
        print("::error::Skipped or pending tests in a required job: a disabled test is not a passing test")
        return 1
    if "--require-cucumber" in sys.argv and not (cuc or {}).get("passed"):
        print("::error::No passed Cucumber scenario in cucumber.json: acceptance evidence is missing")
        return 1
    if "--require-tests" in sys.argv and t["tests"] == 0:
        print("::error::No test results found: refusing to treat an empty run as green")
        return 1
    if "--require-both" in sys.argv and (unit["tests"] == 0 or it["tests"] == 0):
        print("::error::Surefire (unit) and Failsafe (integration) must each report tests in the single backend lifecycle")
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
