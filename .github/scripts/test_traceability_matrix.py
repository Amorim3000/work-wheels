#!/usr/bin/env python3
"""The generator reads the real repository: its invariants must hold on every commit."""
import importlib.util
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


if __name__ == "__main__":
    unittest.main()
