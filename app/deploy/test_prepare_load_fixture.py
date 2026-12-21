import importlib.util
import unittest
from pathlib import Path

SPEC = importlib.util.spec_from_file_location(
    "prepare_load_fixture", Path(__file__).with_name("prepare-load-fixture.py")
)
fixture = importlib.util.module_from_spec(SPEC)
assert SPEC.loader is not None
SPEC.loader.exec_module(fixture)


class PrepareLoadFixtureTest(unittest.TestCase):
    def test_detects_synthetic_dataset_two_client_gap(self):
        orgs = [
            {"name": "Work Wheels", "kind": "OPERATOR"},
            {"name": "Hospital da Ria", "kind": "CLIENT"},
            {"name": "Universidade de Aveiro", "kind": "CLIENT"},
        ]
        res = fixture.plan_client_orgs(orgs)
        self.assertFalse(res["ready"])
        self.assertEqual(res["client_organizations"], 2)
        self.assertEqual(res["missing_client_orgs"], 1)

    def test_ready_when_three_client_orgs_exist(self):
        orgs = [
            {"name": "Work Wheels", "kind": "OPERATOR"},
            {"name": "Hospital da Ria", "kind": "CLIENT"},
            {"name": "Universidade de Aveiro", "kind": "CLIENT"},
            {"name": "Load Org Gamma", "kind": "CLIENT"},
        ]
        res = fixture.plan_client_orgs(orgs)
        self.assertTrue(res["ready"])
        self.assertEqual(res["missing_client_orgs"], 0)

    def test_dry_run_exits_zero_without_token(self):
        self.assertEqual(fixture.main(["--dry-run"]), 0)


if __name__ == "__main__":
    unittest.main()
