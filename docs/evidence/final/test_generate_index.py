import importlib.util
import json
import tempfile
import unittest
from pathlib import Path

SPEC = importlib.util.spec_from_file_location("generate_index", Path(__file__).with_name("generate-index.py"))
gen = importlib.util.module_from_spec(SPEC)
assert SPEC.loader is not None
SPEC.loader.exec_module(gen)


class GenerateIndexTest(unittest.TestCase):
    def test_deterministic_and_sanitised_mixed_results(self):
        payload = {
            "source_sha": "7f5dd3ae6160335fc8876b7c0f3f5d21e53407ed",
            "records": [
                {
                    "id": "2",
                    "group": "security",
                    "practice": "Q6",
                    "objective": "Image scan",
                    "observation": "4 HIGH CVEs in base image",
                    "status": "FAIL",
                    "reason": "run 49388738419",
                    "revision": "f7797b4a",
                    "run": "49388738419/1",
                    "timestamp": "2026-12-14T20:46:06Z",
                    "environment": "github-hosted",
                    "link": "https://github.com/Amorim3000/work-wheels/actions/runs/49388738419",
                },
                {
                    "id": "1",
                    "group": "ci",
                    "practice": "D2",
                    "objective": "Aggregate gate",
                    "observation": "bearer supersecretvalue",
                    "status": "PASS",
                    "reason": "green",
                    "revision": "7f5dd3ae",
                    "run": "50705648917/1",
                    "timestamp": "2026-12-21T01:10:14Z",
                    "environment": "github-hosted",
                    "link": "https://github.com/Amorim3000/work-wheels/actions/runs/50705648917",
                },
            ],
        }
        first = gen.render_markdown(payload)
        second = gen.render_markdown(payload)
        self.assertEqual(first, second)
        self.assertNotIn("supersecretvalue", first)
        self.assertIn("[REDACTED]", first)
        self.assertLess(first.index("| ci |"), first.index("| security |"))

    def test_rejects_mandatory_na_and_missing_reason(self):
        with self.assertRaises(ValueError):
            gen.render_markdown({"records": [{"id": "x", "status": "N/A", "reason": ""}]})
        with self.assertRaises(ValueError):
            gen.render_markdown({"records": [{"id": "y", "status": "N/A", "reason": "skip", "mandatory": True}]})
        with self.assertRaises(ValueError):
            gen.render_markdown(
                {
                    "records": [
                        {"id": "z", "status": "PASS", "mandatory": True, "revision": "", "link": "https://example.test"}
                    ]
                }
            )
        with self.assertRaises(ValueError):
            gen.render_markdown(
                {"records": [{"id": "w", "status": "PASS", "mandatory": True, "revision": "abc1234", "link": ""}]}
            )

    def test_cli_fail_on_error(self):
        with tempfile.TemporaryDirectory() as tmp:
            inp = Path(tmp) / "in.json"
            out = Path(tmp) / "out.md"
            inp.write_text(json.dumps({"records": [{"id": "f", "group": "g", "status": "FAIL"}]}), encoding="utf-8")
            rc = gen.main(["--input", str(inp), "--out", str(out), "--fail-on-error"])
            self.assertEqual(rc, 1)
            self.assertTrue(out.exists())


if __name__ == "__main__":
    unittest.main()
