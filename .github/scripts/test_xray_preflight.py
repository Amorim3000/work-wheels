#!/usr/bin/env python3
"""Controls for xray-preflight.py. Run: python3 .github/scripts/test_xray_preflight.py"""
import importlib.util
import os
import unittest

_s = importlib.util.spec_from_file_location("xp", os.path.join(os.path.dirname(__file__), "xray-preflight.py"))
xp = importlib.util.module_from_spec(_s)
_s.loader.exec_module(xp)

RUN = {"repository": {"full_name": "o/r"}, "head_repository": {"full_name": "o/r"}, "event": "push", "head_branch": "main",
       "conclusion": "success", "run_attempt": 1, "head_sha": "a" * 40}


def sc(name, tags, status="passed"):
    return {"type": "scenario", "name": name, "tags": [{"name": t} for t in tags], "steps": [{"result": {"status": status}}]}


GOOD = [{"elements": [sc("s1", ["@REQ_WW-25", "@TEST_WW-60"]), sc("s2", ["@REQ_WW-25", "@TEST_WW-61"])]}]


class PreflightTest(unittest.TestCase):
    def test_positive(self):
        self.assertEqual(xp.verify_run(RUN, "o/r", 1, "a" * 40), [])
        errs, m = xp.map_scenarios(GOOD)
        self.assertEqual((errs, m["WW-60"]["outcome"]), ([], "PASSED"))

    def test_run_identity_negatives(self):
        for patch in ({"event": "pull_request"}, {"head_branch": "WW-1"}, {"conclusion": "failure"}, {"run_attempt": 2},
                      {"repository": {"full_name": "x/y"}}, {"head_repository": {"full_name": "fork/r"}}, {"head_sha": "b" * 40}):
            self.assertTrue(xp.verify_run({**RUN, **patch}, "o/r", 1, "a" * 40), patch)

    def test_a_test_key_cannot_span_two_stories(self):
        f = [{"elements": [sc("a", ["@REQ_WW-25", "@TEST_WW-60"]), sc("b", ["@REQ_WW-29", "@TEST_WW-60"])]}]
        self.assertTrue(any("different stories" in e for e in xp.map_scenarios(f)[0]))

    def test_a_key_on_disk_missing_from_the_report_is_lost_coverage(self):
        import pathlib
        import tempfile
        with tempfile.TemporaryDirectory() as d:
            pathlib.Path(d, "x.feature").write_text("@REQ_WW-25\nFeature: x\n  @TEST_WW-60\n  Scenario: a\n  @TEST_WW-61\n  Scenario: b\n")
            errs = xp.coverage_errors(GOOD, d)
            self.assertEqual([], errs)
            pathlib.Path(d, "y.feature").write_text("@TEST_WW-99\nScenario: gone\n")
            self.assertEqual(1, len(xp.coverage_errors(GOOD, d)))

    def test_empty_and_unmapped(self):
        self.assertTrue(xp.map_scenarios([])[0])
        self.assertTrue(xp.map_scenarios([{"elements": []}])[0])
        self.assertTrue(xp.map_scenarios([{"elements": [sc("x", ["@REQ_WW-25"])]}])[0])
        self.assertTrue(xp.map_scenarios([{"elements": [sc("x", ["@TEST_WW-60"])]}])[0])
        self.assertTrue(xp.map_scenarios([{"elements": [sc("x", ["@REQ_WW-25", "@TEST_WW-60", "@TEST_WW-61"])]}])[0])
        self.assertTrue(xp.map_scenarios([{"elements": [sc("x", ["@REQ_WW-25", "@TEST_bad"])]}])[0])

    def test_distinct_scenarios_sharing_a_test_aggregate_without_masking(self):
        f = [{"elements": [sc("a", ["@REQ_WW-25", "@TEST_WW-60"]), sc("b", ["@REQ_WW-25", "@TEST_WW-60"], "failed")]}]
        errs, m = xp.map_scenarios(f)
        self.assertEqual((errs, m["WW-60"]["outcome"], m["WW-60"]["distinct_scenarios"]), ([], "FAILED", 2))

    def test_outline_examples_aggregate_and_failure_is_not_masked(self):
        f = [{"elements": [sc("o", ["@REQ_WW-25", "@TEST_WW-62"]), sc("o", ["@REQ_WW-25", "@TEST_WW-62"], "failed")]}]
        errs, m = xp.map_scenarios(f)
        self.assertEqual((errs, m["WW-62"]["outcome"], m["WW-62"]["scenarios"]), ([], "FAILED", 2))


if __name__ == "__main__":
    unittest.main()
