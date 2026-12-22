#!/usr/bin/env python3
"""Xray import preflight (WW-104, FR-007). Runs before any Xray mutation; any doubt exits 1.

1. Source run identity (from `gh api repos/R/actions/runs/ID[/attempts/N]` JSON): same repository, push to main, success,
   expected attempt and, when given, expected SHA. Arbitrary PR or branch runs are never imported (D07).
2. cucumber.json: not empty, every scenario has exactly one @TEST_<KEY> and at least one @REQ_<KEY>; scenarios or outline examples sharing a
   Test key aggregate explicitly: any failed one fails the Test, a pass never masks a failure.
Prints the per-Test mapping as JSON on stdout. Existing Test/plan readback needs Xray/Jira credentials and is a separate
authorised step; this script never calls the network.
Usage: xray-preflight.py --run run.json --report cucumber.json --repo owner/name --attempt N [--sha SHA]
"""
import argparse
import pathlib
import json
import re
import sys

TEST = re.compile(r"@TEST_([A-Z][A-Z0-9]*-\d+)")
REQ = re.compile(r"@REQ_([A-Z][A-Z0-9]*-\d+)")


def verify_run(run, repo, attempt, sha):
    errs = []
    if (run.get("repository") or {}).get("full_name") != repo:
        errs.append(f"run repository {(run.get('repository') or {}).get('full_name')} != {repo}")
    if run.get("event") != "push" or run.get("head_branch") != "main":
        errs.append(f"run is {run.get('event')} on {run.get('head_branch')}: only push on main is imported")
    if (run.get("head_repository") or {}).get("full_name") not in (None, repo):
        errs.append("run head repository differs (fork)")
    if run.get("conclusion") != "success":
        errs.append(f"run conclusion is {run.get('conclusion')}, not success")
    if str(run.get("run_attempt")) != str(attempt):
        errs.append(f"run attempt {run.get('run_attempt')} != expected {attempt}")
    if sha and run.get("head_sha") != sha:
        errs.append(f"run SHA {run.get('head_sha')} != expected {sha}")
    return errs


def map_scenarios(features):
    errs, tests, stories = [], {}, {}
    scenarios = [e for f in features for e in f.get("elements", []) if e.get("type") == "scenario"]
    if not scenarios:
        return ["no scenarios in cucumber.json: nothing to import"], {}
    for e in scenarios:
        tags = [t.get("name", "") for t in e.get("tags", [])]
        keys = [m.group(1) for t in tags for m in [TEST.fullmatch(t)] if m]
        if len(keys) != 1:
            errs.append(f"scenario '{e.get('name')}' has {len(keys)} @TEST tags (exactly 1 expected)")
            continue
        if not any(REQ.fullmatch(t) for t in tags):
            errs.append(f"scenario '{e.get('name')}' has no @REQ tag")
        steps = [s.get("result", {}).get("status", "undefined") for s in e.get("steps", [])]
        status = next((s for s in ("failed", "undefined", "pending", "skipped") if s in steps), "passed" if steps else "undefined")
        # One Test is one criterion of one story: the same key under two different stories is a mapping mistake.
        stories.setdefault(keys[0], set()).add(frozenset(m.group(1) for t in tags for m in [REQ.fullmatch(t)] if m))
        t = tests.setdefault(keys[0], {"names": set(), "statuses": []})
        t["names"].add(e.get("name"))
        t["statuses"].append(status)
    errs += [f"Test {k} is tagged under different stories: {sorted(sorted(r) for r in v)}" for k, v in stories.items() if len(v) > 1]
    # A Test covering several scenarios or outline examples is explicit aggregation: it passes only if every one passed.
    out = {k: {"scenarios": len(t["statuses"]), "distinct_scenarios": len(t["names"]), "outcome": "PASSED" if set(t["statuses"]) == {"passed"} else "FAILED",
               "statuses": sorted(set(t["statuses"]))} for k, t in tests.items()}
    return errs, out


def coverage_errors(features, features_dir):
    """Keys that .feature files on disk carry but the report lacks: a feature or scenario dropped from the run is lost coverage."""
    on_disk = {m.group(1) for f in pathlib.Path(features_dir).rglob("*.feature") for line in f.read_text().splitlines()
               if line.lstrip().startswith("@") for m in TEST.finditer(line)}
    in_report = {m.group(1) for f in features for e in f.get("elements", []) for t in e.get("tags", []) for m in [TEST.fullmatch(t.get("name", ""))] if m}
    return [f"Test {k} is in the feature files but not in the report (scenario excluded or not run)" for k in sorted(on_disk - in_report)]


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--run", required=True)
    ap.add_argument("--report", required=True)
    ap.add_argument("--repo", required=True)
    ap.add_argument("--attempt", required=True)
    ap.add_argument("--sha")
    ap.add_argument("--features-dir", help="optional: also fail when a @TEST_ key of these .feature files is missing from the report")
    a = ap.parse_args()
    try:
        run = json.load(open(a.run))
        features = json.load(open(a.report))
    except (OSError, ValueError) as e:
        print(f"::error::cannot read preflight input: {e}")
        return 1
    errs = verify_run(run, a.repo, a.attempt, a.sha)
    merrs, mapping = map_scenarios(features)
    errs += merrs
    if a.features_dir:
        errs += coverage_errors(features, a.features_dir)
    for e in errs:
        print(f"::error::Xray preflight: {e}", file=sys.stderr)
    if errs:
        return 1
    print(json.dumps({"source_sha": run["head_sha"], "run_attempt": a.attempt, "tests": mapping}, indent=2, sort_keys=True))
    return 0


if __name__ == "__main__":
    sys.exit(main())
