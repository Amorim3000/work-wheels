import importlib.util
import json
import tempfile
import unittest
from pathlib import Path

SPEC = importlib.util.spec_from_file_location("slo_runner", Path(__file__).with_name("slo-runner.py"))
slo = importlib.util.module_from_spec(SPEC)
assert SPEC.loader is not None
SPEC.loader.exec_module(slo)


class SloRunnerTest(unittest.TestCase):
    def test_slo1_boundaries_and_negative_controls(self):
        self.assertEqual(slo.evaluate_slo1(None)["status"], "NOT_RUN")
        self.assertEqual(slo.evaluate_slo1({"exit_code": 108})["status"], "FAIL")
        self.assertEqual(
            slo.evaluate_slo1({"created_201": 0, "business_refusals": 50, "p95_ms": 100})["status"], "FAIL"
        )
        self.assertEqual(
            slo.evaluate_slo1({"created_201": 10, "p95_ms": 500.0, "environment": "reference"})["status"], "FAIL"
        )
        self.assertEqual(
            slo.evaluate_slo1(
                {
                    "created_201": 99,
                    "technical_errors": 1,
                    "total_requests": 100,
                    "p95_ms": 200,
                    "environment": "reference",
                }
            )["status"],
            "FAIL",
        )
        self.assertEqual(
            slo.evaluate_slo1(
                {
                    "created_201": 100,
                    "business_refusals": 20,
                    "technical_errors": 1,
                    "total_requests": 121,
                    "p95_ms": 499.9,
                    "environment": "reference",
                }
            )["status"],
            "PASS",
        )
        self.assertEqual(
            slo.evaluate_slo1({"created_201": 100, "p95_ms": 200, "environment": "local"})["status"],
            "LOCAL_PASS",
        )

    def test_slo2_wrong_dataset_and_route(self):
        self.assertEqual(
            slo.evaluate_slo2(
                {"route": "/api/v1/vehicles", "samples": 10, "vehicles": 60, "bookings": 10000, "p95_ms": 50}
            )["status"],
            "FAIL",
        )
        self.assertEqual(
            slo.evaluate_slo2(
                {"route": "/api/v1/availability", "samples": 10, "vehicles": 59, "bookings": 10000, "p95_ms": 50}
            )["status"],
            "FAIL",
        )
        self.assertEqual(
            slo.evaluate_slo2(
                {"route": "/api/v1/availability", "samples": 0, "vehicles": 60, "bookings": 10000, "p95_ms": 50}
            )["status"],
            "FAIL",
        )
        self.assertEqual(
            slo.evaluate_slo2(
                {
                    "route": "/api/v1/availability",
                    "samples": 50,
                    "vehicles": 60,
                    "bookings": 10000,
                    "p95_ms": 300.0,
                    "environment": "reference",
                }
            )["status"],
            "FAIL",
        )
        self.assertEqual(
            slo.evaluate_slo2(
                {
                    "route": "/api/v1/availability",
                    "samples": 50,
                    "vehicles": 60,
                    "bookings": 10000,
                    "p95_ms": 299.9,
                    "environment": "reference",
                }
            )["status"],
            "PASS",
        )

    def test_slo3_slo4_slo5_slo6_slo7_slo8(self):
        self.assertEqual(slo.evaluate_slo3({"samples": 0})["status"], "FAIL")
        self.assertEqual(
            slo.evaluate_slo3({"samples": 100, "vehicles": 100, "msg_per_s": 10, "duration_s": 120, "p95_s": 1.0})[
                "status"
            ],
            "NOT_RUN",
        )
        self.assertEqual(
            slo.evaluate_slo3({"samples": 100, "vehicles": 100, "msg_per_s": 10, "duration_s": 300, "p95_s": 5.0})[
                "status"
            ],
            "FAIL",
        )
        self.assertEqual(
            slo.evaluate_slo3({"samples": 100, "vehicles": 100, "msg_per_s": 10, "duration_s": 300, "p95_s": 4.9})[
                "status"
            ],
            "PASS",
        )

        self.assertEqual(slo.evaluate_slo4({"contenders": 199, "winners": 1})["status"], "FAIL")
        self.assertEqual(slo.evaluate_slo4({"contenders": 200, "winners": 0})["status"], "FAIL")
        self.assertEqual(slo.evaluate_slo4({"contenders": 200, "winners": 1, "overlaps": 1})["status"], "FAIL")
        self.assertEqual(
            slo.evaluate_slo4({"contenders": 200, "winners": 1, "overlaps": 0, "quota_overruns": 0})["status"], "PASS"
        )

        self.assertEqual(
            slo.evaluate_slo5({"users": 25, "client_kpis": {"samples": 10, "p95_ms": 100}})["status"], "NOT_RUN"
        )
        self.assertEqual(
            slo.evaluate_slo5(
                {
                    "users": 25,
                    "personal_dashboard": {"samples": 10, "p95_ms": 800},
                    "client_kpis": {"samples": 10, "p95_ms": 100},
                }
            )["status"],
            "FAIL",
        )
        self.assertEqual(
            slo.evaluate_slo5(
                {
                    "users": 25,
                    "personal_dashboard": {"samples": 10, "p95_ms": 799},
                    "client_kpis": {"samples": 10, "p95_ms": 400},
                }
            )["status"],
            "PASS",
        )

        self.assertEqual(slo.evaluate_slo6({"total_probes": 60, "ok_probes": 60, "window_s": 600})["status"], "NOT_RUN")
        self.assertEqual(slo.evaluate_slo6({"total_probes": 100, "ok_probes": 98, "window_s": 1800})["status"], "FAIL")
        self.assertEqual(slo.evaluate_slo6({"total_probes": 100, "ok_probes": 99, "window_s": 1800})["status"], "PASS")

        self.assertEqual(slo.evaluate_slo7({"retries": 99, "duplicates": 0})["status"], "FAIL")
        self.assertEqual(slo.evaluate_slo7({"retries": 100, "duplicates": 1})["status"], "FAIL")
        self.assertEqual(slo.evaluate_slo7({"retries": 100, "duplicates": 0})["status"], "PASS")

        self.assertEqual(
            slo.evaluate_slo8({"screens": ["/login", "/a", "/b", "/c"], "environment": "deployed"})["status"], "FAIL"
        )
        self.assertEqual(
            slo.evaluate_slo8({"screens": ["/login", "/if/flow/x", "/app/employee"], "environment": "isolated-ci"})[
                "status"
            ],
            "LOCAL_PASS",
        )
        self.assertEqual(
            slo.evaluate_slo8({"screens": ["/login", "/if/flow/x", "/app/employee"], "environment": "deployed"})[
                "status"
            ],
            "PASS",
        )

    def test_cli_strict_exit_code(self):
        with tempfile.TemporaryDirectory() as tmp:
            inp = Path(tmp) / "in.json"
            out = Path(tmp) / "out.json"
            inp.write_text(json.dumps({"source_sha": "abc", "SLO1": {"created_201": 0}}), encoding="utf-8")
            rc = slo.main(["--input", str(inp), "--out", str(out), "--strict"])
            self.assertEqual(rc, 1)
            report = json.loads(out.read_text(encoding="utf-8"))
            self.assertEqual(report["slos"]["SLO1"]["status"], "FAIL")
            self.assertEqual(report["slos"]["SLO2"]["status"], "NOT_RUN")


if __name__ == "__main__":
    unittest.main()
