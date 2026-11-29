#!/usr/bin/env python3
"""Deterministic Quality Passport (WW-104, contract C3): quality-passport.json + job summary.

Facts only: job results from `needs`, backend reports from the `backend-evidence` artifact, SHA identity.
Failure, cancellation, skip, missing or empty evidence is never PASS. Exit 1 when a mandatory check is FAIL/MISSING.
Usage: quality-passport.py --needs needs.json --evidence DIR --out quality-passport.json
Env: GITHUB_REPOSITORY GITHUB_SHA GITHUB_EVENT_NAME GITHUB_REF GITHUB_RUN_ID GITHUB_RUN_ATTEMPT [PR_HEAD_SHA] [GITHUB_STEP_SUMMARY]
"""
import argparse
import glob
import importlib.util
import json
import os
import sys
import xml.etree.ElementTree as ET

_spec = importlib.util.spec_from_file_location("test_summary", os.path.join(os.path.dirname(__file__), "test-summary.py"))
ts = importlib.util.module_from_spec(_spec)
_spec.loader.exec_module(ts)

# Jobs the aggregate must see in `needs`; a removed job is a FAIL, never a smaller gate.
EXPECTED_JOBS = ["backend", "frontend", "simulator", "docs", "security", "workflow-lint", "quality-gate-selftest", "risk", "e2e"]
MERGE = ["merge", "story"]


def check(status, reason="", evidence=None, required_for=None):
    return {"required_for": required_for or MERGE, "applicable": status != "N/A", "status": status, "reason": reason,
            "evidence": evidence or {}}


def job_check(needs, job, required_for=None):
    if job not in needs:
        return check("MISSING", f"job '{job}' absent from needs", required_for=required_for)
    result = needs[job].get("result", "")
    status = {"success": "PASS", "failure": "FAIL", "cancelled": "FAIL", "skipped": "MISSING"}.get(result, "MISSING")
    return check(status, f"job result: {result or '<empty>'}", {"job": job}, required_for)


def report_checks(evidence_dir, source_sha, backend_ok):
    """unit, integration, cucumber, jacoco from the downloaded backend evidence; every failure mode is explicit."""
    out = {}
    meta_path = os.path.join(evidence_dir, "meta.json")
    meta = {}
    if os.path.exists(meta_path):
        try:
            meta = json.load(open(meta_path))
        except ValueError:
            meta = {}
    sha_error = None
    if not meta:
        sha_error = "meta.json missing or unreadable"
    elif meta.get("source_sha") != source_sha:
        sha_error = f"evidence built from {meta.get('source_sha')} but run validates {source_sha}"

    def junit_check(sub):
        files = glob.glob(os.path.join(evidence_dir, sub, "TEST-*.xml"))
        if not files:
            return check("MISSING", f"no JUnit reports in {sub}/")
        try:
            tot = {k: sum(int(ET.parse(f).getroot().get(k, 0)) for f in files) for k in ("tests", "failures", "errors", "skipped")}
        except ET.ParseError as e:
            return check("FAIL", f"corrupt JUnit report: {e}")
        if tot["tests"] == 0:
            return check("FAIL", "zero tests executed", tot)
        if tot["failures"] or tot["errors"] or tot["skipped"]:
            return check("FAIL", "failures, errors or skipped tests", tot)
        return check("PASS", f"{tot['tests']} tests, none failed or skipped", {**tot, "files": len(files)})

    def cucumber_check():
        path = os.path.join(evidence_dir, "cucumber.json")
        if not os.path.exists(path):
            return check("MISSING", "cucumber.json absent")
        try:
            counts = ts.cucumber(path)
        except ValueError as e:
            return check("FAIL", f"corrupt cucumber.json: {e}")
        if not counts.get("passed"):
            return check("FAIL", "no passed Cucumber scenario (empty or all unknown)", counts)
        if set(counts) != {"passed"}:
            return check("FAIL", "non-passed Cucumber scenarios", counts)
        return check("PASS", f"{counts['passed']} scenarios passed", counts)

    def jacoco_check():
        path = os.path.join(evidence_dir, "jacoco.xml")
        if not os.path.exists(path):
            return check("MISSING", "jacoco.xml absent")
        try:
            cov = ts.jacoco(path)
        except ET.ParseError as e:
            return check("FAIL", f"corrupt jacoco.xml: {e}")
        line = (cov or {}).get("LINE")
        if not line or line[1] == 0:
            return check("FAIL", "jacoco.xml has no LINE counter")
        return check("PASS", f"line coverage {100 * line[0] / line[1]:.1f}% (informational, new-code gate is Sonar)",
                     {"line_covered": line[0], "line_total": line[1]})

    for cid, fn in (("backend-unit", lambda: junit_check("unit")), ("backend-integration", lambda: junit_check("it")),
                    ("cucumber", cucumber_check), ("jacoco", jacoco_check)):
        c = fn()
        if sha_error and c["status"] == "PASS":
            c = check("FAIL", sha_error, c["evidence"])
        elif sha_error and c["status"] == "MISSING":
            c["reason"] += f"; {sha_error}"
        if not backend_ok and c["status"] == "PASS":
            c = check("FAIL", "backend job did not succeed; reports are not trusted", c["evidence"])
        out[cid] = c
    return out


def build(needs, evidence_dir, env):
    sha = env["GITHUB_SHA"]
    event, ref = env["GITHUB_EVENT_NAME"], env["GITHUB_REF"]
    checks = {}
    backend = job_check(needs, "backend")
    checks.update(report_checks(evidence_dir, sha, backend["status"] == "PASS"))
    for cid, job in (("frontend", "frontend"), ("simulator", "simulator"), ("docs", "docs"), ("dependencies", "security")):
        checks[cid] = job_check(needs, job)
    lint = [job_check(needs, j) for j in ("workflow-lint", "quality-gate-selftest")]
    checks["lint"] = check("PASS" if all(c["status"] == "PASS" for c in lint) else
                           ("MISSING" if any(c["status"] == "MISSING" for c in lint) else "FAIL"),
                           "workflow-lint and quality-gate-selftest", {"jobs": ["workflow-lint", "quality-gate-selftest"]})
    # Sonar runs inside the single backend job; its step outcome is exported as a job output.
    outcome = needs.get("backend", {}).get("outputs", {}).get("sonar", "")
    branch_push = event == "push" and ref != "refs/heads/main"
    if backend["status"] == "PASS" and outcome == "success":
        checks["sonar"] = check("PASS", "scanner and quality gate step succeeded", {"step_outcome": outcome})
    elif branch_push and outcome in ("skipped", ""):
        checks["sonar"] = check("NOT_RUN", "branch push without pull request: analysed on the PR run; not merge evidence")
    else:
        checks["sonar"] = check("FAIL" if outcome else "MISSING", f"scanner step outcome: {outcome or '<none>'}")
    risk = needs.get("risk", {}).get("outputs", {})
    if risk.get("e2e") == "true":
        checks["e2e"] = job_check(needs, "e2e")
    elif risk.get("e2e") == "false":
        checks["e2e"] = check("N/A", risk.get("reason") or "no reason supplied")
        if not risk.get("reason"):
            checks["e2e"] = check("MISSING", "e2e marked not applicable without a reason")
    else:
        checks["e2e"] = check("MISSING", "risk selection produced no decision")
    checks["xray"] = check("NOT_RUN", "manual authorised import after main CI; recorded as a separate exact-SHA record",
                           required_for=["story"])
    mandatory_bad = [k for k, c in checks.items() if "merge" in c["required_for"] and c["status"] in ("FAIL", "MISSING")]
    missing_jobs = [j for j in EXPECTED_JOBS if j not in needs]
    if missing_jobs:
        checks["gate-membership"] = check("MISSING", f"expected jobs absent from needs: {', '.join(missing_jobs)}")
        mandatory_bad.append("gate-membership")
    merge_ok = all(c["status"] in ("PASS", "N/A") for c in checks.values() if "merge" in c["required_for"])
    passport = {
        "schema_version": 1,
        "repository": env["GITHUB_REPOSITORY"], "source_sha": sha, "event": event, "ref": ref,
        "run_id": env["GITHUB_RUN_ID"], "run_attempt": env["GITHUB_RUN_ATTEMPT"],
        "checks": checks,
        "eligibility": {"merge": merge_ok, "release": False,
                        "release_reason": "pending WW-77 release qualification; deterministic checks only, not human approval"},
    }
    if env.get("PR_HEAD_SHA"):
        passport["pr_head_sha"] = env["PR_HEAD_SHA"]
    return passport, mandatory_bad


def summary(p):
    rows = ["### Quality Passport", "", f"`{p['source_sha']}` run {p['run_id']} attempt {p['run_attempt']} ({p['event']}, {p['ref']})", "",
            "| Check | Status | Reason |", "| --- | --- | --- |"]
    rows += [f"| {k} | {c['status']} | {c['reason']} |" for k, c in p["checks"].items()]
    rows += ["", f"Deterministic merge eligibility: **{p['eligibility']['merge']}** (not human approval). Release: pending."]
    return "\n".join(rows) + "\n"


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--needs", required=True)
    ap.add_argument("--evidence", required=True)
    ap.add_argument("--out", required=True)
    a = ap.parse_args()
    env = {k: os.environ.get(k, "") for k in ("GITHUB_REPOSITORY", "GITHUB_SHA", "GITHUB_EVENT_NAME", "GITHUB_REF", "GITHUB_RUN_ID",
                                               "GITHUB_RUN_ATTEMPT", "PR_HEAD_SHA")}
    if not env["GITHUB_SHA"]:
        print("::error::GITHUB_SHA missing: cannot bind evidence to a revision")
        return 1
    passport, bad = build(json.load(open(a.needs)), a.evidence, env)
    with open(a.out, "w") as f:
        json.dump(passport, f, indent=2, sort_keys=True)
    text = summary(passport)
    print(text)
    if os.environ.get("GITHUB_STEP_SUMMARY"):
        with open(os.environ["GITHUB_STEP_SUMMARY"], "a") as f:
            f.write(text)
    if bad:
        print(f"::error::Mandatory checks not satisfied: {', '.join(bad)}")
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
