#!/usr/bin/env python3
"""The generator reads the real repository: its invariants must hold on every commit."""
import importlib.util
import json
import tempfile
import types
import unittest
from pathlib import Path

spec = importlib.util.spec_from_file_location("tm", Path(__file__).with_name("traceability-matrix.py"))
tm = importlib.util.module_from_spec(spec)
spec.loader.exec_module(tm)


class TraceabilityMatrix(unittest.TestCase):
    def setUp(self):
        self.scenarios = tm.feature_scenarios()

    def test_every_scenario_has_one_test_key_and_a_story(self):
        page, gaps = tm.build(types.SimpleNamespace(cucumber=None, junit=None))
        self.assertEqual([], gaps)
        self.assertIn("## Dashboard", page)

    def test_outline_examples_are_counted(self):
        turnaround = next(s for s in self.scenarios if s["name"] == "A vehicle needs ten minutes between two uses")
        self.assertEqual(4, turnaround["examples"])
        self.assertEqual(["WW-29"], turnaround["reqs"])
        self.assertEqual(["WW-297"], turnaround["tests"])

    def test_business_junit_classes_are_linked_by_the_req_tag(self):
        self.assertTrue(any(name == "ChangeAndCancelBookingIT" for _, name, _ in tm.tagged_sources()["WW-31"]))

    def evidence(self, sha, tests):
        d = Path(tempfile.mkdtemp())
        (d / "meta.json").write_text(json.dumps({"source_sha": sha}))
        scen = [{"type": "scenario", "name": k, "tags": [{"name": f"@TEST_{k}"}, {"name": "@REQ_WW-29"}], "steps": [{"result": {"status": s}}]} for k, s in tests.items()]
        (d / "cucumber.json").write_text(json.dumps([{"elements": scen}]))
        return d

    def page(self, **kw):
        return tm.build(types.SimpleNamespace(cucumber=None, junit=None, **kw))[0]

    def test_without_results_the_column_says_unavailable_not_not_run(self):
        page = self.page()
        self.assertIn("UNAVAILABLE", page)
        self.assertNotIn("| PASSED |", page)

    def test_results_of_another_commit_are_refused(self):
        page = self.page(evidence=self.evidence("aaa", {"WW-297": "passed"}), sha="bbb")
        self.assertIn("UNAVAILABLE (evidence was built at aaa, this page at bbb)", page)
        self.assertNotIn("| PASSED |", page)

    def test_results_of_this_commit_fill_the_column_and_absent_keys_are_not_run(self):
        page = self.page(evidence=self.evidence("aaa", {"WW-297": "passed"}), sha="aaa")
        self.assertIn("| PASSED |", page)
        self.assertIn("| NOT_RUN |", page)
        self.assertNotIn("UNAVAILABLE", page)

    def test_tagged_other_tests_never_count_as_criterion_proof(self):
        page = self.page()
        matrix = page.split("## Matrix: criterion-level proof")[1].split("## Story association")[0]
        self.assertNotIn("ChangeAndCancelBookingIT", matrix)
        self.assertIn("ChangeAndCancelBookingIT", page.split("## Story association")[1])


    def test_frontend_and_playwright_business_tests_are_associated_by_their_req_comment(self):
        layers = {lay for lay, _, _ in tm.tagged_sources()["WW-26"]}
        self.assertTrue({"Frontend", "Playwright"} <= layers)


if __name__ == "__main__":
    unittest.main()
