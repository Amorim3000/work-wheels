#!/usr/bin/env python3
"""Positive control and negative controls for quality-passport.py (SC-002). Run: python3 .github/scripts/test_quality_passport.py"""
import copy
import importlib.util
import json
import os
import tempfile
import unittest

_s = importlib.util.spec_from_file_location("qp", os.path.join(os.path.dirname(__file__), "quality-passport.py"))
qp = importlib.util.module_from_spec(_s)
_s.loader.exec_module(qp)

SHA = "a" * 40
ENV = {"GITHUB_REPOSITORY": "o/r", "GITHUB_SHA": SHA, "GITHUB_EVENT_NAME": "pull_request", "GITHUB_REF": "refs/pull/1/merge",
       "GITHUB_RUN_ID": "1", "GITHUB_RUN_ATTEMPT": "1", "PR_HEAD_SHA": "b" * 40}
JUNIT = '<testsuite tests="{t}" failures="{f}" errors="0" skipped="{s}"><testcase name="x"/></testsuite>'
CUC = [{"elements": [{"type": "scenario", "steps": [{"result": {"status": "passed"}}]}]}]
JAC = '<report><counter type="LINE" missed="1" covered="9"/></report>'


def needs_ok():
    n = {j: {"result": "success", "outputs": {}} for j in qp.EXPECTED_JOBS}
    n["backend"]["outputs"] = {"sonar": "success"}
    n["risk"]["outputs"] = {"e2e": "true", "reason": "app changed"}
    return n


def write(d, rel, text):
    os.makedirs(os.path.dirname(os.path.join(d, rel)), exist_ok=True)
    open(os.path.join(d, rel), "w").write(text if isinstance(text, str) else json.dumps(text))


def evidence(d, sha=SHA):
    write(d, "unit/TEST-a.xml", JUNIT.format(t=3, f=0, s=0))
    write(d, "it/TEST-b.xml", JUNIT.format(t=2, f=0, s=0))
    write(d, "cucumber.json", CUC)
    write(d, "jacoco.xml", JAC)
    write(d, "meta.json", {"source_sha": sha})


class PassportTest(unittest.TestCase):
    def run_case(self, mutate_needs=None, mutate_ev=None, env=None):
        with tempfile.TemporaryDirectory() as d:
            evidence(d)
            n = needs_ok()
            if mutate_needs:
                mutate_needs(n)
            if mutate_ev:
                mutate_ev(d)
            return qp.build(n, d, {**ENV, **(env or {})})

    def assertBlocked(self, check_id, **kw):
        p, bad = self.run_case(**kw)
        self.assertFalse(p["eligibility"]["merge"])
        self.assertTrue(bad, "mandatory failure must make the gate fail")
        self.assertIn(check_id, bad)
        return p

    def test_positive_control(self):
        p, bad = self.run_case()
        self.assertEqual(bad, [])
        self.assertTrue(p["eligibility"]["merge"])
        self.assertFalse(p["eligibility"]["release"])
        self.assertEqual(p["checks"]["xray"]["status"], "NOT_RUN")
        self.assertEqual(p["pr_head_sha"], "b" * 40)

    def test_omitted_job(self):
        self.assertBlocked("gate-membership", mutate_needs=lambda n: n.pop("security"))

    def test_job_states(self):
        for r in ("failure", "cancelled", "skipped", ""):
            p = self.assertBlocked("dependencies", mutate_needs=lambda n, r=r: n["security"].update(result=r))
            self.assertNotEqual(p["checks"]["dependencies"]["status"], "PASS")

    def test_zero_tests(self):
        p = self.assertBlocked("backend-unit", mutate_ev=lambda d: write(d, "unit/TEST-a.xml", JUNIT.format(t=0, f=0, s=0)))
        self.assertEqual(p["checks"]["backend-unit"]["status"], "FAIL")

    def test_skipped_tests(self):
        self.assertBlocked("backend-integration", mutate_ev=lambda d: write(d, "it/TEST-b.xml", JUNIT.format(t=2, f=0, s=1)))

    def test_missing_junit(self):
        p = self.assertBlocked("backend-unit", mutate_ev=lambda d: os.remove(os.path.join(d, "unit/TEST-a.xml")))
        self.assertEqual(p["checks"]["backend-unit"]["status"], "MISSING")

    def test_corrupt_junit(self):
        self.assertBlocked("backend-unit", mutate_ev=lambda d: write(d, "unit/TEST-a.xml", "<not xml"))

    def test_empty_cucumber(self):
        p = self.assertBlocked("cucumber", mutate_ev=lambda d: write(d, "cucumber.json", []))
        self.assertEqual(p["checks"]["cucumber"]["status"], "FAIL")

    def test_unknown_cucumber_result(self):
        bad = [{"elements": [{"type": "scenario", "steps": [{"result": {"status": "undefined"}}]}]}]
        self.assertBlocked("cucumber", mutate_ev=lambda d: write(d, "cucumber.json", bad))

    def test_zero_step_scenario_is_not_a_pass(self):
        empty = CUC + [{"elements": [{"type": "scenario", "steps": []}]}]
        self.assertBlocked("cucumber", mutate_ev=lambda d: write(d, "cucumber.json", empty))

    def test_failed_cucumber_not_masked_by_passed(self):
        mixed = CUC + [{"elements": [{"type": "scenario", "steps": [{"result": {"status": "failed"}}]}]}]
        self.assertBlocked("cucumber", mutate_ev=lambda d: write(d, "cucumber.json", mixed))

    def test_absent_jacoco(self):
        p = self.assertBlocked("jacoco", mutate_ev=lambda d: os.remove(os.path.join(d, "jacoco.xml")))
        self.assertEqual(p["checks"]["jacoco"]["status"], "MISSING")

    def test_wrong_sha(self):
        p = self.assertBlocked("backend-unit", mutate_ev=lambda d: write(d, "meta.json", {"source_sha": "c" * 40}))
        self.assertIn("evidence built from", p["checks"]["backend-unit"]["reason"])

    def test_missing_meta(self):
        self.assertBlocked("backend-unit", mutate_ev=lambda d: os.remove(os.path.join(d, "meta.json")))

    def test_scanner_failure(self):
        p = self.assertBlocked("sonar", mutate_needs=lambda n: n["backend"]["outputs"].update(sonar="failure"))
        self.assertEqual(p["checks"]["sonar"]["status"], "FAIL")

    def test_scanner_skipped_on_pr_or_main_is_not_ok(self):
        for ev, ref in (("pull_request", "refs/pull/1/merge"), ("push", "refs/heads/main")):
            p = self.assertBlocked("sonar", mutate_needs=lambda n: n["backend"]["outputs"].update(sonar="skipped"),
                                   env={"GITHUB_EVENT_NAME": ev, "GITHUB_REF": ref})
            self.assertEqual(p["checks"]["sonar"]["status"], "FAIL")

    def test_branch_push_sonar_not_run_is_explicit_and_not_merge_eligible(self):
        p, bad = self.run_case(mutate_needs=lambda n: n["backend"]["outputs"].update(sonar="skipped"),
                               env={"GITHUB_EVENT_NAME": "push", "GITHUB_REF": "refs/heads/WW-1-x"})
        self.assertEqual(bad, [])
        self.assertEqual(p["checks"]["sonar"]["status"], "NOT_RUN")
        self.assertFalse(p["eligibility"]["merge"])

    def test_e2e_not_applicable_needs_reason(self):
        p, bad = self.run_case(mutate_needs=lambda n: n["risk"]["outputs"].update(e2e="false", reason="docs only"))
        self.assertEqual((bad, p["checks"]["e2e"]["status"], p["eligibility"]["merge"]), ([], "N/A", True))
        p, bad = self.run_case(mutate_needs=lambda n: n["risk"]["outputs"].update(e2e="false", reason=""))
        self.assertTrue(bad)

    def test_e2e_required_but_failed(self):
        self.assertBlocked("e2e", mutate_needs=lambda n: n["e2e"].update(result="failure"))

    def test_backend_failure_distrusts_reports(self):
        p = self.assertBlocked("backend-unit", mutate_needs=lambda n: n["backend"].update(result="failure"))
        self.assertEqual(p["checks"]["backend-unit"]["status"], "FAIL")


if __name__ == "__main__":
    unittest.main()
