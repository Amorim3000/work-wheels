import tempfile
import unittest
from pathlib import Path

import product_baseline as pb


def export(fr=29, br=26, slo=8, extra=""):
    lines = ["| --- | --- | --- | --- |"]
    lines += [
        f"| \\*\\*{fid}\\*\\* | req {i} | E | Must | US01 | UC1 |" for i, fid in enumerate(sorted(pb.FR_IDS)[:fr], 1)
    ]
    lines += [f"| BR{i} | rule {i} | detail | FR-U1 |" for i in range(1, br + 1)]
    lines += [f"| SLO{i} | objective | target | load | k6 |" for i in range(1, slo + 1)]
    lines += ["| Maximum duration (BR3) | 120 min | Organisation |", extra]
    return "\n".join(lines)


ARGS = ["--revision", "r1", "--url", "https://example.test/doc"]


class ParseTest(unittest.TestCase):
    def test_valid_export_has_all_identifiers(self):
        d = pb.parse(export())
        self.assertEqual((len(d["FR"]), len(d["BR"]), len(d["SLO"])), (29, 26, 8))
        self.assertEqual(d["PARAM"]["Maximum duration (BR3)"], ["120 min", "Organisation"])

    def test_unknown_fr_id_is_rejected_even_with_the_right_count(self):
        with self.assertRaisesRegex(pb.BaselineError, "FR ids differ"):
            pb.parse(export().replace("FR-C1\\*", "FR-Z9\\*", 1))

    def test_missing_identifier_is_rejected(self):
        with self.assertRaisesRegex(pb.BaselineError, "expected 26 BR"):
            pb.parse(export(br=25))

    def test_duplicate_identifier_is_rejected(self):
        with self.assertRaisesRegex(pb.BaselineError, "duplicate BR1"):
            pb.parse(export(extra="| BR1 | again | detail | x |"))

    def test_malformed_row_is_rejected(self):
        with self.assertRaisesRegex(pb.BaselineError, "malformed SLO"):
            pb.parse(export(slo=7, extra="| SLO8 | only objective |"))

    def test_missing_parameter_table_is_rejected(self):
        with self.assertRaisesRegex(pb.BaselineError, "Table 3.1"):
            pb.parse(export().replace("(BR3)", ""))


class CliTest(unittest.TestCase):
    def setUp(self):
        self.dir = Path(tempfile.mkdtemp())
        self.src = self.dir / "export.md"
        self.out = self.dir / "baseline.md"
        self.src.write_text(export(), encoding="utf-8")

    def run_cli(self, *extra):
        return pb.main([str(self.src), *ARGS, "-o", str(self.out), *extra])

    def test_generation_is_byte_stable_and_checkable(self):
        self.assertEqual(self.run_cli(), 0)
        first = self.out.read_bytes()
        self.assertEqual(self.run_cli(), 0)
        self.assertEqual(first, self.out.read_bytes())
        self.assertEqual(self.run_cli("--check"), 0)

    def test_changed_input_fails_check(self):
        self.run_cli()
        self.src.write_text(export().replace("req 1 ", "req one "), encoding="utf-8")
        self.assertEqual(self.run_cli("--check"), 1)

    def test_removed_parameter_needs_a_decision(self):
        self.run_cli()
        self.src.write_text(
            export().replace("| Maximum duration (BR3) | 120 min | Organisation |", "| Other (BR4) | 1 | x |"),
            encoding="utf-8",
        )
        self.assertEqual(self.run_cli(), 1)

    def test_changed_parameter_needs_a_decision(self):
        self.run_cli()
        self.src.write_text(export().replace("120 min", "90 min"), encoding="utf-8")
        self.assertEqual(self.run_cli(), 1)
        self.assertEqual(self.run_cli("--decision", "PO-2026-12-01"), 0)
        self.assertIn("PO-2026-12-01", self.out.read_text(encoding="utf-8"))


if __name__ == "__main__":
    unittest.main()
