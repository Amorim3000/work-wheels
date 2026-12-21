import importlib.util
import math
import tempfile
import unittest
from pathlib import Path

SPEC = importlib.util.spec_from_file_location("slo_runner", Path(__file__).with_name("slo-runner.py"))
slo = importlib.util.module_from_spec(SPEC)
assert SPEC.loader is not None
SPEC.loader.exec_module(slo)

VALID_SHA = "0123456789abcdef0123456789abcdef01234567"
VALID_TS = "2026-12-21T03:00:00Z"


def valid_slo1(**over):
    d = {
        "created_201": 100,
        "business_refusals": 20,
        "technical_errors": 1,
        "total_requests": 121,
        "p95_ms": 499.9,
        "vus": 50,
        "duration_s": 300,
        "body_validation_passed": True,
        "exit_code": 0,
        "environment": "reference",
    }
    d.update(over)
    return d


def valid_slo2(**over):
    d = {
        "route": "/api/v1/availability",
        "samples": 50,
        "vehicles": 60,
        "bookings": 10000,
        "organizations": 3,
        "departments": 6,
        "hubs": 4,
        "vus": 50,
        "duration_s": 300,
        "p95_ms": 299.9,
        "exit_code": 0,
        "environment": "reference",
    }
    d.update(over)
    return d


def valid_slo3(**over):
    d = {
        "persisted_updates": 3000,
        "vehicles": 100,
        "msg_per_s": 10,
        "duration_s": 300,
        "p95_s": 4.9,
        "timestamps_verified": True,
        "environment": "reference",
    }
    d.update(over)
    return d


def valid_slo4(**over):
    d = {
        "contenders": 200,
        "overlaps": 0,
        "quota_overruns": 0,
        "winners": 1,
        "invariants_verified": True,
    }
    d.update(over)
    return d


def valid_slo5(**over):
    d = {
        "users": 25,
        "exit_code": 0,
        "personal_dashboard": {"route": "/api/v1/me/mobility", "samples": 10, "p95_ms": 799},
        "client_kpis": {"route": "/api/v1/business-kpis", "samples": 10, "p95_ms": 400},
        "environment": "reference",
    }
    d.update(over)
    return d


def valid_slo6(**over):
    d = {
        "endpoint": "/actuator/health",
        "total_probes": 120,
        "ok_probes": 119,
        "expected_intervals": 120,
        "missed_intervals": 0,
        "window_s": 1800,
        "environment": "deployed",
    }
    d.update(over)
    return d


def valid_slo7(**over):
    d = {
        "retries": 100,
        "duplicates": 0,
        "fault_injection_verified": True,
        "ledger_verified": True,
    }
    d.update(over)
    return d


def valid_slo8(**over):
    d = {
        "screens": ["/login", "/if/flow/x", "/app/employee"],
        "booking_confirmed": True,
        "booking_id": "bk-123",
        "environment": "deployed",
    }
    d.update(over)
    return d


class SloRunnerRegressionTest(unittest.TestCase):
    # --- Independent review false-positive regressions (Cases 1-5) ---
    def test_case1_empty_json_fails_strict_and_qualify(self):
        with tempfile.TemporaryDirectory() as tmp:
            inp = Path(tmp) / "empty.json"
            inp.write_text("{}", encoding="utf-8")
            self.assertEqual(slo.main(["--input", str(inp), "--strict"]), 1)
            self.assertEqual(slo.main(["--input", str(inp), "--mode", "qualify"]), 1)
            # Exploratory without --strict still returns 0 for partial visibility
            self.assertEqual(slo.main(["--input", str(inp), "--mode", "exploratory"]), 0)

    def test_case2_slo1_tiny_load_rejected(self):
        payload = {"created_201": 1, "p95_ms": 50, "vus": 1, "duration_s": 1, "environment": "reference"}
        self.assertEqual(slo.evaluate_slo1(payload)["status"], "FAIL")

    def test_case3_slo2_wrong_endpoint_rejected(self):
        payload = {
            "samples": 1,
            "vehicles": 60,
            "bookings": 10000,
            "p95_ms": 1,
            "route": "/api/v1/status",
            "environment": "reference",
            "vus": 1,
        }
        self.assertEqual(slo.evaluate_slo2(payload)["status"], "FAIL")

    def test_case4_slo7_missing_duplicates_rejected(self):
        self.assertEqual(slo.evaluate_slo7({"retries": 100})["status"], "FAIL")

    def test_case5_slo8_login_only_rejected(self):
        self.assertEqual(slo.evaluate_slo8({"screens": ["login"], "environment": "deployed"})["status"], "FAIL")

    # --- Strict type, finiteness and consistency controls ---
    def test_rejects_nan_inf_bool_and_negative_values(self):
        self.assertEqual(slo.evaluate_slo1(valid_slo1(p95_ms=math.nan))["status"], "FAIL")
        self.assertEqual(slo.evaluate_slo1(valid_slo1(p95_ms=math.inf))["status"], "FAIL")
        self.assertEqual(slo.evaluate_slo1(valid_slo1(created_201=True))["status"], "FAIL")
        self.assertEqual(slo.evaluate_slo1(valid_slo1(business_refusals=-1))["status"], "FAIL")
        self.assertEqual(slo.evaluate_slo1(valid_slo1(total_requests=999))["status"], "FAIL")
        self.assertEqual(slo.evaluate_slo1(valid_slo1(body_validation_passed=False))["status"], "FAIL")

    def test_slo1_thresholds_and_env(self):
        self.assertEqual(slo.evaluate_slo1(None)["status"], "NOT_RUN")
        self.assertEqual(slo.evaluate_slo1({"exit_code": 108})["status"], "FAIL")
        self.assertEqual(slo.evaluate_slo1(valid_slo1(created_201=0, total_requests=21))["status"], "FAIL")
        self.assertEqual(slo.evaluate_slo1(valid_slo1(p95_ms=500.0))["status"], "FAIL")
        self.assertEqual(slo.evaluate_slo1(valid_slo1(technical_errors=2, total_requests=122))["status"], "FAIL")
        self.assertEqual(slo.evaluate_slo1(valid_slo1(vus=49))["status"], "FAIL")
        self.assertEqual(slo.evaluate_slo1(valid_slo1(duration_s=299))["status"], "FAIL")
        self.assertEqual(slo.evaluate_slo1(valid_slo1(environment="local"))["status"], "LOCAL_PASS")
        self.assertEqual(slo.evaluate_slo1(valid_slo1())["status"], "PASS")

    def test_slo2_to_slo8_full_contracts(self):
        self.assertEqual(slo.evaluate_slo2(valid_slo2(route="/api/v1/vehicles"))["status"], "FAIL")
        self.assertEqual(slo.evaluate_slo2(valid_slo2(organizations=2))["status"], "FAIL")
        self.assertEqual(slo.evaluate_slo2(valid_slo2(p95_ms=300.0))["status"], "FAIL")
        self.assertEqual(slo.evaluate_slo2(valid_slo2())["status"], "PASS")

        self.assertEqual(slo.evaluate_slo3(valid_slo3(timestamps_verified=False))["status"], "FAIL")
        self.assertEqual(slo.evaluate_slo3(valid_slo3(p95_s=5.0))["status"], "FAIL")
        self.assertEqual(slo.evaluate_slo3(valid_slo3(duration_s=120))["status"], "FAIL")
        self.assertEqual(slo.evaluate_slo3(valid_slo3())["status"], "PASS")

        self.assertEqual(slo.evaluate_slo4({"contenders": 200, "winners": 1})["status"], "FAIL")
        self.assertEqual(slo.evaluate_slo4(valid_slo4(invariants_verified=False))["status"], "FAIL")
        self.assertEqual(slo.evaluate_slo4(valid_slo4(overlaps=1))["status"], "FAIL")
        self.assertEqual(slo.evaluate_slo4(valid_slo4())["status"], "PASS")

        self.assertEqual(
            slo.evaluate_slo5(
                {"users": 25, "exit_code": 0, "client_kpis": {"route": "/api/v1/business-kpis", "samples": 10, "p95_ms": 100}}
            )["status"],
            "NOT_RUN",
        )
        self.assertEqual(
            slo.evaluate_slo5(
                {"users": 25, "exit_code": 0, "personal_dashboard": {"route": "/api/v1/me/mobility", "samples": 10, "p95_ms": 100}}
            )["status"],
            "NOT_RUN",
        )
        self.assertEqual(slo.evaluate_slo5(valid_slo5(exit_code=99))["status"], "FAIL")
        self.assertEqual(
            slo.evaluate_slo5(
                valid_slo5(client_kpis={"route": "/api/v1/dashboard/fleet", "samples": 10, "p95_ms": 100})
            )["status"],
            "FAIL",
        )
        self.assertEqual(
            slo.evaluate_slo5(
                valid_slo5(personal_dashboard={"route": "/api/v1/dashboard/fleet", "samples": 10, "p95_ms": 100})
            )["status"],
            "FAIL",
        )
        self.assertEqual(slo.evaluate_slo5(valid_slo5())["status"], "PASS")

        self.assertEqual(slo.evaluate_slo6(valid_slo6(endpoint="/"))["status"], "FAIL")
        self.assertEqual(
            slo.evaluate_slo6(valid_slo6(missed_intervals=5, total_probes=115, ok_probes=115))["status"], "FAIL"
        )
        self.assertEqual(slo.evaluate_slo6(valid_slo6(window_s=600))["status"], "FAIL")
        self.assertEqual(slo.evaluate_slo6(valid_slo6())["status"], "PASS")

        self.assertEqual(slo.evaluate_slo7(valid_slo7(fault_injection_verified=False))["status"], "FAIL")
        self.assertEqual(slo.evaluate_slo7(valid_slo7(ledger_verified=False))["status"], "FAIL")
        self.assertEqual(slo.evaluate_slo7(valid_slo7(duplicates=1))["status"], "FAIL")
        self.assertEqual(slo.evaluate_slo7(valid_slo7())["status"], "PASS")

        self.assertEqual(slo.evaluate_slo8(valid_slo8(booking_confirmed=False))["status"], "FAIL")
        self.assertEqual(slo.evaluate_slo8(valid_slo8(booking_id=""))["status"], "FAIL")
        self.assertEqual(slo.evaluate_slo8(valid_slo8(screens=["a", "b", "c", "d"]))["status"], "FAIL")
        self.assertEqual(slo.evaluate_slo8(valid_slo8(environment="isolated-ci"))["status"], "LOCAL_PASS")
        self.assertEqual(slo.evaluate_slo8(valid_slo8())["status"], "PASS")

    def test_qualify_mode_requires_all_eight_pass_and_identity(self):
        full = {
            "source_sha": VALID_SHA,
            "environment": "reference",
            "executed_at": VALID_TS,
            "SLO1": valid_slo1(),
            "SLO2": valid_slo2(),
            "SLO3": valid_slo3(),
            "SLO4": valid_slo4(),
            "SLO5": valid_slo5(),
            "SLO6": valid_slo6(),
            "SLO7": valid_slo7(),
            "SLO8": valid_slo8(),
        }
        report = slo.evaluate_all(full, mode="qualify")
        self.assertTrue(report["qualified"])

        # Missing identity fails qualification
        bad_id = dict(full, source_sha="short")
        self.assertFalse(slo.evaluate_all(bad_id, mode="qualify")["qualified"])

        # LOCAL_PASS cannot qualify
        local_only = dict(full, SLO1=valid_slo1(environment="local"))
        self.assertFalse(slo.evaluate_all(local_only, mode="qualify")["qualified"])


if __name__ == "__main__":
    unittest.main()
