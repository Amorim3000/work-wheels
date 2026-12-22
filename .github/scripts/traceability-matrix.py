#!/usr/bin/env python3
"""Generate the requirements traceability matrix and dashboard page for MkDocs.

Story -> acceptance criterion -> Xray Test -> BDD scenarios, JUnit/e2e tests -> result.
Everything comes from the repository: the @REQ_/@AC/@TEST_ tags of the .feature files and the
same REQ_ token (a JUnit @Tag("REQ_WW-n") or a comment) in the other test sources. Results are
optional: pass the evidence directory of a CI run (--evidence, checked against --sha) or --cucumber/--junit directly.
Result vocabulary: PASSED/FAILED (a Cucumber outcome), NOT_RUN (results loaded, nothing ran this Test) and UNAVAILABLE
(no results loaded, so nothing is known). A JUnit/frontend/Playwright file tagged REQ_WW-n is only *associated* with
the story: only a Gherkin scenario with an @AC tag proves a single criterion.
The page is generated at build time and git-ignored, so it cannot go stale.
Requirement coverage here is the share of stories and criteria that a test points at; it says
nothing about code coverage (JaCoCo). Existence of a key in Xray is only checked on import.
"""
import argparse
import importlib.util
import json
import re
import sys
import xml.etree.ElementTree as ET
from collections import defaultdict
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
FEATURES = ROOT / "app/backend/src/test/resources/features"
SOURCES = {
    "JUnit": (ROOT / "app/backend/src/test/java", "*.java"),
    "Frontend": (ROOT / "app/frontend/src", "*.test.ts*"),
    "Playwright": (ROOT / "app/e2e/tests", "*.spec.ts"),
}
BLOB = "https://github.com/Amorim3000/work-wheels/blob/main/"
JIRA = "https://work-wheels-tqs.atlassian.net/browse/"
REQ = re.compile(r"REQ_(WW-\d+)")
TEST = re.compile(r"@TEST_(WW-\d+)\b")
AC = re.compile(r"@(AC\d+)\b")


def feature_scenarios():
    """One record per Scenario / Scenario Outline with its tags and number of examples."""
    out = []
    for path in sorted(FEATURES.rglob("*.feature")):
        rel = path.relative_to(ROOT).as_posix()
        tags, feature_tags, cur, in_examples, header = [], [], None, False, True
        for n, raw in enumerate(path.read_text().splitlines(), 1):
            line = raw.strip()
            if line.startswith("@"):
                tags += line.split()
            elif line.startswith("Feature:"):
                feature_tags, tags = tags, []
            elif re.match(r"Scenario( Outline)?:", line):
                cur = {"file": rel, "line": n, "name": line.split(":", 1)[1].strip(), "tags": feature_tags + tags, "examples": 0}
                out.append(cur)
                tags, in_examples = [], False
            elif line.startswith("Examples:"):
                in_examples, header = True, True
            elif in_examples and line.startswith("|") and cur:
                if header:
                    header = False
                else:
                    cur["examples"] += 1
    for s in out:
        t = " ".join(s["tags"])
        s["reqs"] = sorted(set(REQ.findall(t)))
        s["tests"] = sorted(set(TEST.findall(t)))
        s["acs"] = sorted(set(AC.findall(t)), key=lambda a: int(a[2:])) or ["-"]
        s["pending"] = "@pending_po" in s["tags"]
        s["size"] = max(s["examples"], 1)
    return out


def tagged_sources():
    """Test files outside Gherkin that carry a REQ_ token, per story."""
    found = defaultdict(list)
    for layer, (base, pattern) in SOURCES.items():
        for path in sorted(base.rglob(pattern)):
            for story in sorted(set(REQ.findall(path.read_text(errors="ignore")))):
                found[story].append((layer, path.stem, path.relative_to(ROOT).as_posix()))
    return found


def stories():
    """The 15 stories and their umbrella Tests, from the existing Jira/Xray traceability table."""
    text = (ROOT / "doc/content/development/traceability.md").read_text()
    rows = re.findall(r"^\| \[US(\d+)\][^|]*\| \[(WW-\d+)\][^|]*\| \[(WW-\d+)\]", text, re.M)
    return {s: ("US" + u, t) for u, s, t in rows}


def junit_only_tests():
    """Tests that a specs/*/traceability.md row says have no Cucumber scenario: NOT_RUN in Xray."""
    out = {}
    for path in sorted((ROOT / "specs").glob("*/traceability.md")):
        for line in path.read_text().splitlines():
            cells = line.split("|")
            if len(cells) > 5 and "JUnit only" in line:
                m = re.search(r"(WW-\d+)", cells[2])
                s = re.search(r"WW-\d+", path.parent.name)
                if m and s:
                    out[m.group(1)] = (s.group(0), cells[2].split(":")[0].strip(), path.relative_to(ROOT).as_posix())
    return out


def cucumber_results(report):
    spec = importlib.util.spec_from_file_location("preflight", Path(__file__).with_name("xray-preflight.py"))
    mod = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(mod)
    _, mapping = mod.map_scenarios(json.loads(Path(report).read_text()))
    return {k: v["outcome"] for k, v in mapping.items()}


def junit_results(directory):
    """class simple name -> (tests, failed, skipped) from surefire/failsafe XML."""
    out = {}
    for xml in Path(directory).rglob("TEST-*.xml"):
        suite = ET.parse(xml).getroot()
        name = suite.get("name", "").rsplit(".", 1)[-1]
        t, f, s = (int(suite.get(a, 0)) for a in ("tests", "failures", "skipped"))
        f += int(suite.get("errors", 0))
        old = out.get(name, (0, 0, 0))
        out[name] = (old[0] + t, old[1] + f, old[2] + s)
    return out


def load_evidence(directory, sha):
    """(cucumber.json, junit dir, reason): the backend-evidence artifact of this run, or why it cannot be trusted."""
    d = Path(directory)
    try:
        built = json.loads((d / "meta.json").read_text()).get("source_sha")
    except (OSError, ValueError):
        return None, None, f"no readable meta.json in {d}"
    if sha and built != sha:
        return None, None, f"evidence was built at {str(built)[:9]}, this page at {sha[:9]}"
    if not (d / "cucumber.json").is_file():
        return None, None, "evidence has no cucumber.json"
    return d / "cucumber.json", d, None


def link(label, path, line=None):
    return f"[{label}]({BLOB}{path}{'#L%d' % line if line else ''})"


def build(args):
    sc, src, st, notrun = feature_scenarios(), tagged_sources(), stories(), junit_only_tests()
    cucumber, junit, why = getattr(args, "cucumber", None), getattr(args, "junit", None), None
    if getattr(args, "evidence", None):
        cucumber, junit, why = load_evidence(args.evidence, getattr(args, "sha", None))
    cuc = cucumber_results(cucumber) if cucumber else {}
    jun = junit_results(junit) if junit else {}
    run_url = getattr(args, "run_url", None)
    loaded = bool(cucumber)
    gaps = []
    for s in sc:
        where = f"{s['file']}:{s['line']}"
        if len(s["tests"]) != 1:
            gaps.append(f"`{where}` scenario \"{s['name']}\" has {len(s['tests'])} @TEST_ keys (exactly 1 expected)")
        if not s["reqs"]:
            gaps.append(f"`{where}` scenario \"{s['name']}\" has no @REQ_ tag")
    owner = defaultdict(set)
    for s in sc:
        for t in s["tests"]:
            owner[t].update(s["reqs"])
    gaps += [f"{t} is used under several stories: {', '.join(sorted(r))}" for t, r in owner.items() if len(r) > 1]
    rows = defaultdict(lambda: defaultdict(list))
    for s in sc:
        for story in s["reqs"]:
            for ac in s["acs"]:
                rows[story][(ac, s["tests"][0] if s["tests"] else "-")].append(s)
    with_bdd = {r for s in sc for r in s["reqs"]}
    with_other = set(src)
    tests = {t for s in sc for t in s["tests"]}
    pending = [s for s in sc if s["pending"]]
    every = set(st) | with_bdd | with_other

    md = ["# Requirements traceability and test dashboard", "",
          "Generated from the repository at build time (`.github/scripts/traceability-matrix.py`); do not edit. "
          "This is **requirements** coverage (which story, criterion and Xray Test a test points at), not code coverage: "
          "JaCoCo and Sonar report that separately. Whether a key exists in Xray is checked only by the import "
          "preflight; here a key is valid when it is well formed and used by exactly one story.", "",
          "## Dashboard", "",
          "| Measure | Value |", "| --- | --- |",
          f"| Stories (the 15 of traceability.md plus any a test references) | {len(every)} |",
          f"| Stories with an executable Gherkin scenario | {len(with_bdd)} of {len(every)} |",
          f"| Stories associated with other tests (JUnit, frontend, Playwright; association only, not criterion proof) | {len(with_other)} of {len(every)} |",
          f"| Stories with neither | {len(every - with_bdd - with_other)} of {len(every)} |",
          f"| Gherkin scenarios / examples run | {len(sc)} / {sum(s['size'] for s in sc)} |",
          f"| Xray Test keys carried by scenarios | {len(tests)} |",
          f"| Criteria (story, AC) with a Gherkin scenario | {len({(s0, a0) for s in sc for s0 in s['reqs'] for a0 in s['acs'] if a0 != '-'})} |",
          f"| Business Tests with JUnit only (stay NOT_RUN: JUnit is never imported) | {len(notrun)} |",
          f"| Scenarios waiting for a PO decision (`@pending_po`) | {len(pending)} |",
          f"| Scenarios without an @AC tag (convention not applied yet) | {sum(s['acs'] == ['-'] for s in sc)} |",
          f"| Traceability gaps found | {len(gaps)} |", ""]
    if loaded:
        md += [f"**Execution**: {len(cuc)} Tests with a Cucumber outcome, from the CI run of this same commit"
               + (f" ([run]({run_url}); artifacts `cucumber-reports`, `backend-junit-reports`, `jacoco-report`)." if run_url else "."), ""]
    else:
        md += [f"**Execution**: UNAVAILABLE{' (' + why + ')' if why else ''}. No results were loaded, so the Result column says "
               "UNAVAILABLE (unknown), not NOT_RUN (known not to have run).", ""]
    md += ["## Gaps", ""] + ([f"- {g}" for g in gaps] or ["None."]) + [""]
    md += ["## Matrix: criterion-level proof", "",
           "One row per story, criterion and Xray Test that a Gherkin scenario exercises. Only these rows prove a criterion.", "",
           "| Story | AC | Xray Test | Gherkin scenarios (examples) | Result |", "| --- | --- | --- | --- | --- |"]
    for story in sorted(set(st) | set(rows), key=lambda k: int(k.split("-")[1])):
        label = f"[{story}]({JIRA}{story}) {st.get(story, ('', ''))[0]}".strip()
        if story not in rows:
            umbrella = f"[{st[story][1]}]({JIRA}{st[story][1]}) (umbrella)" if story in st else "-"
            md.append(f"| {label} | - | {umbrella} | none | NOT_RUN |")
            continue
        for (ac, test), scs in sorted(rows[story].items()):
            t_ = f"[{test}]({JIRA}{test})" if test != "-" else "**no key**"
            bdd = "<br>".join(f"{link(s['name'][:60], s['file'], s['line'])} ({s['size']})" for s in scs)
            res = cuc.get(test, "NOT_RUN") if loaded else "UNAVAILABLE"
            md.append(f"| {label} | {ac} | {t_} | {bdd} | {res} |")
    for test, (story, name, path) in sorted(notrun.items()):
        md.append(f"| [{story}]({JIRA}{story}) | - | [{test}]({JIRA}{test}) | none (JUnit only, see {link('traceability', path)}) | NOT_RUN |")
    md += ["", "## Story association: other tests", "",
           "A file tagged `REQ_WW-n` belongs to the story. It does **not** show that it covers every criterion of it, "
           "so these tests never turn a criterion row above green.", "",
           "| Story | Tests associated to the story (JUnit, frontend, Playwright) |", "| --- | --- |"]
    for story in sorted(src, key=lambda k: int(k.split("-")[1])):
        md.append(f"| [{story}]({JIRA}{story}) {st.get(story, ('', ''))[0]} | " + "<br>".join(link(f"{lay} {name}", p) for lay, name, p in src[story]) + " |")
    if jun:
        md += ["", "## JUnit results of the tagged classes", "", "| Class | Tests | Failed | Skipped |", "| --- | ---: | ---: | ---: |"]
        for name in sorted({x[1] for v in src.values() for x in v if x[0] == "JUnit"}):
            t, f, k = jun.get(name, (0, 0, 0))
            md.append(f"| {name} | {t} | {f} | {k} |")
    return "\n".join(md) + "\n", gaps


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--out", default=str(ROOT / "doc/content/qa/traceability-matrix.md"))
    ap.add_argument("--cucumber")
    ap.add_argument("--junit")
    ap.add_argument("--evidence", help="backend-evidence artifact directory of a CI run (cucumber.json, unit/, it/, meta.json)")
    ap.add_argument("--sha", help="commit this page is built at; --evidence from another commit is ignored")
    ap.add_argument("--run-url", help="CI run whose artifacts back the results")
    ap.add_argument("--strict", action="store_true", help="exit 1 when a traceability gap is found")
    a = ap.parse_args()
    page, gaps = build(a)
    Path(a.out).write_text(page)
    for g in gaps:
        print(f"::warning::traceability: {g}", file=sys.stderr)
    return 1 if gaps and a.strict else 0


if __name__ == "__main__":
    sys.exit(main())
