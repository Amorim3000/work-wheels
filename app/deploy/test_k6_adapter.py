import importlib.util
import json
import tempfile
import unittest
from pathlib import Path

ADAPTER_SPEC = importlib.util.spec_from_file_location("k6_adapter", Path(__file__).with_name("k6-adapter.py"))
adapter = importlib.util.module_from_spec(ADAPTER_SPEC)
assert ADAPTER_SPEC.loader is not None
ADAPTER_SPEC.loader.exec_module(adapter)

SLO_SPEC = importlib.util.spec_from_file_location("slo_runner", Path(__file__).with_name("slo-runner.py"))
slo = importlib.util.module_from_spec(SLO_SPEC)
assert SLO_SPEC.loader is not None
SLO_SPEC.loader.exec_module(slo)

GATE_SPEC = importlib.util.spec_from_file_location("check_load_result", Path(__file__).with_name("check-load-result.py"))
gate = importlib.util.module_from_spec(GATE_SPEC)
assert GATE_SPEC.loader is not None
GATE_SPEC.loader.exec_module(gate)

SHA = "0123456789abcdef0123456789abcdef01234567"

# Exact metric shape produced by `grafana/k6:1.3.0 run --summary-export` against a healthy local stub
# (0 refusals, 0 technical errors, flat metric objects, Rate exported as `value`/`passes`/`fails`).
REAL_K6_SLO1_HEALTHY_EXPORT = {
    "metrics": {
        "booking_created_201": {"count": 4, "rate": 1.993, "thresholds": {"count>0": False}},
        "booking_business_refused": {"count": 0, "rate": 0, "thresholds": {"count>=0": False}},
        "booking_technical_errors": {"count": 0, "rate": 0, "thresholds": {"count>=0": False}},
        "booking_body_valid": {"passes": 4, "fails": 0, "value": 1, "thresholds": {"rate==1": False}},
        "http_reqs{name:book}": {"count": 4, "rate": 1.993, "thresholds": {"count>0": False}},
        "http_req_duration{name:book}": {
            "min": 0.218,
            "med": 0.261,
            "max": 0.303,
            "avg": 0.261,
            "p(90)": 0.294,
            "p(95)": 0.298,
            "thresholds": {"p(95)<500": False},
        },
    }
}

# Exact metric shape produced by `grafana/k6:1.3.0 run --summary-export` for app/deploy/k6-slo5-dashboards.js.
REAL_K6_SLO5_HEALTHY_EXPORT = {
    "metrics": {
        "http_reqs{name:mobility}": {"count": 4, "rate": 1.987, "thresholds": {"count>0": False}},
        "http_req_duration{name:mobility}": {
            "min": 0.381,
            "med": 1.160,
            "max": 2.174,
            "avg": 1.219,
            "p(90)": 2.099,
            "p(95)": 2.137,
            "thresholds": {"p(95)<800": False},
        },
        "http_reqs{name:business_kpis}": {"count": 4, "rate": 1.987, "thresholds": {"count>0": False}},
        "http_req_duration{name:business_kpis}": {
            "min": 0.360,
            "med": 0.988,
            "max": 1.728,
            "avg": 1.016,
            "p(90)": 1.516,
            "p(95)": 1.622,
            "thresholds": {"p(95)<800": False},
        },
    }
}


class K6AdapterTest(unittest.TestCase):
    # --- B2: real k6 --summary-export format for SLO1 ---
    def test_real_k6_slo1_healthy_export_passes_with_zero_refusals_and_rate_value(self):
        norm = adapter.adapt(
            REAL_K6_SLO1_HEALTHY_EXPORT,
            scenario="slo1-booking",
            source_sha=SHA,
            workflow_sha=SHA,
            deployed_release=SHA[:12],
            origin="https://stage.test",
            environment="reference",
            vus=50,
            duration_s=300,
            exit_code=0,
            raw_summary_path="k6-summary.json",
        )
        self.assertEqual(norm["deployed_release"], SHA[:12])
        self.assertEqual(norm["workflow_sha"], SHA)
        self.assertTrue(norm["SLO1"]["body_validation_passed"])
        self.assertEqual(norm["SLO1"]["business_refusals"], 0)
        self.assertEqual(norm["SLO1"]["technical_errors"], 0)

        rep = slo.evaluate_all(norm)
        self.assertEqual(rep["slos"]["SLO1"]["status"], "PASS")
        self.assertEqual(rep["slos"]["SLO1"]["details"]["created_ratio"], 1.0)
        self.assertEqual(rep["slos"]["SLO1"]["details"]["refusal_ratio"], 0.0)

    def test_slo1_body_validation_rate_failure_or_zero_samples_fails(self):
        bad_body = json.loads(json.dumps(REAL_K6_SLO1_HEALTHY_EXPORT))
        bad_body["metrics"]["booking_body_valid"] = {"passes": 3, "fails": 1, "value": 0.75}
        norm = adapter.adapt(
            bad_body,
            scenario="slo1-booking",
            source_sha=SHA,
            origin="https://stage.test",
            environment="reference",
            vus=50,
            duration_s=300,
            exit_code=0,
            raw_summary_path="k6-summary.json",
        )
        self.assertFalse(norm["SLO1"]["body_validation_passed"])
        self.assertEqual(slo.evaluate_all(norm)["slos"]["SLO1"]["status"], "FAIL")

        zero_rate = json.loads(json.dumps(REAL_K6_SLO1_HEALTHY_EXPORT))
        zero_rate["metrics"]["booking_body_valid"] = {"passes": 0, "fails": 0, "value": 0}
        norm_zero = adapter.adapt(
            zero_rate,
            scenario="slo1-booking",
            source_sha=SHA,
            origin="https://stage.test",
            environment="reference",
            vus=50,
            duration_s=300,
            exit_code=0,
            raw_summary_path="k6-summary.json",
        )
        self.assertNotIn("body_validation_passed", norm_zero["SLO1"])
        self.assertEqual(slo.evaluate_all(norm_zero)["slos"]["SLO1"]["status"], "FAIL")

    def test_plain_booking_flow_reports_not_run_when_k6_passes_and_fails_on_k6_error_or_slo1_scenario(self):
        summary = {
            "metrics": {
                "http_req_duration{name:book}": {"p(95)": 80.0},
                "http_reqs{name:book}": {"count": 50},
            }
        }
        # N2: healthy plain `booking-flow` (rc=0) keeps SLO1 NOT_RUN so load-test.yml stays green while qualify still rejects it.
        norm_bf_ok = adapter.adapt(
            summary,
            scenario="booking-flow",
            source_sha=SHA,
            origin="https://stage.test",
            environment="reference",
            vus=50,
            duration_s=300,
            exit_code=0,
            raw_summary_path="k6-summary.json",
        )
        self.assertNotIn("SLO1", norm_bf_ok)
        rep_bf_ok = slo.evaluate_all(norm_bf_ok)
        self.assertEqual(rep_bf_ok["slos"]["SLO1"]["status"], "NOT_RUN")
        self.assertFalse(slo.evaluate_all(norm_bf_ok, mode="qualify")["qualified"])
        with tempfile.TemporaryDirectory() as tmp:
            p = Path(tmp) / "bf-ok.json"
            p.write_text(json.dumps(rep_bf_ok), encoding="utf-8")
            self.assertEqual(gate.main(["--exit-code", "0", "--report", str(p)]), 0)

        # Failing plain `booking-flow` (rc=99) reports SLO1 FAIL and fails the gate.
        norm_bf_fail = adapter.adapt(
            summary,
            scenario="booking-flow",
            source_sha=SHA,
            origin="https://stage.test",
            environment="reference",
            vus=50,
            duration_s=300,
            exit_code=99,
            raw_summary_path="k6-summary.json",
        )
        self.assertEqual(slo.evaluate_all(norm_bf_fail)["slos"]["SLO1"]["status"], "FAIL")

        # `slo1-booking` scenario without counters ALWAYS fails closed even if exit_code=0.
        norm_slo1_missing = adapter.adapt(
            summary,
            scenario="slo1-booking",
            source_sha=SHA,
            origin="https://stage.test",
            environment="reference",
            vus=50,
            duration_s=300,
            exit_code=0,
            raw_summary_path="k6-summary.json",
        )
        self.assertNotIn("created_201", norm_slo1_missing["SLO1"])
        self.assertEqual(slo.evaluate_all(norm_slo1_missing)["slos"]["SLO1"]["status"], "FAIL")

    # --- B4(c): SLO5 must measure BOTH /api/v1/me/mobility AND /api/v1/business-kpis and propagate exit_code ---
    def test_real_k6_slo5_both_endpoints_pass(self):
        norm = adapter.adapt(
            REAL_K6_SLO5_HEALTHY_EXPORT,
            scenario="slo5-dashboards",
            source_sha=SHA,
            origin="https://stage.test",
            environment="reference",
            vus=25,
            duration_s=180,
            exit_code=0,
            raw_summary_path="k6-summary.json",
        )
        self.assertEqual(norm["SLO5"]["exit_code"], 0)
        self.assertEqual(norm["SLO5"]["client_kpis"]["route"], "/api/v1/business-kpis")
        self.assertEqual(norm["SLO5"]["personal_dashboard"]["route"], "/api/v1/me/mobility")
        self.assertEqual(slo.evaluate_all(norm)["slos"]["SLO5"]["status"], "PASS")

    def test_slo5_nonzero_exit_code_fails_even_with_low_latency(self):
        norm = adapter.adapt(
            REAL_K6_SLO5_HEALTHY_EXPORT,
            scenario="slo5-dashboards",
            source_sha=SHA,
            origin="https://stage.test",
            environment="reference",
            vus=25,
            duration_s=180,
            exit_code=99,
            raw_summary_path="k6-summary.json",
        )
        self.assertEqual(slo.evaluate_all(norm)["slos"]["SLO5"]["status"], "FAIL")

    def test_slo5_missing_either_half_or_fleet_only_stays_not_run(self):
        fleet_only = {
            "metrics": {
                "http_req_duration{name:fleet}": {"p(95)": 120.0},
                "http_reqs{name:fleet}": {"count": 200},
                "http_req_duration{name:mobility}": {"p(95)": 100.0},
                "http_reqs{name:mobility}": {"count": 200},
            }
        }
        norm_fleet = adapter.adapt(
            fleet_only,
            scenario="dashboards",
            source_sha=SHA,
            origin="https://stage.test",
            environment="reference",
            vus=25,
            duration_s=180,
            exit_code=0,
            raw_summary_path="k6-summary.json",
        )
        # /api/v1/dashboard/fleet must NEVER be mapped to client_kpis
        self.assertNotIn("client_kpis", norm_fleet["SLO5"])
        self.assertEqual(slo.evaluate_all(norm_fleet)["slos"]["SLO5"]["status"], "NOT_RUN")

        kpi_only = {
            "metrics": {
                "http_req_duration{name:business_kpis}": {"p(95)": 120.0},
                "http_reqs{name:business_kpis}": {"count": 200},
            }
        }
        norm_kpi = adapter.adapt(
            kpi_only,
            scenario="slo5-dashboards",
            source_sha=SHA,
            origin="https://stage.test",
            environment="reference",
            vus=25,
            duration_s=180,
            exit_code=0,
            raw_summary_path="k6-summary.json",
        )
        self.assertEqual(slo.evaluate_all(norm_kpi)["slos"]["SLO5"]["status"], "NOT_RUN")

    def test_availability_missing_dataset_fails_closed(self):
        summary = {
            "metrics": {
                "http_req_duration{name:search}": {"p(95)": 50.0},
                "http_reqs{name:search}": {"count": 500},
            }
        }
        norm = adapter.adapt(
            summary,
            scenario="availability",
            source_sha=SHA,
            origin="https://stage.test",
            environment="reference",
            vus=50,
            duration_s=300,
            exit_code=0,
            raw_summary_path="k6-summary.json",
            dataset=None,
        )
        self.assertEqual(slo.evaluate_all(norm)["slos"]["SLO2"]["status"], "FAIL")

    # --- B1: final load-test workflow gate must fail when k6 or any SLO fails ---
    def test_load_result_gate_fails_on_k6_failure_or_slo_fail_and_allows_not_run(self):
        with tempfile.TemporaryDirectory() as tmp:
            rep_path = Path(tmp) / "slo-report.json"

            # Healthy SLO1 run (SLO2..SLO8 NOT_RUN) -> gate passes (rc=0)
            norm_ok = adapter.adapt(
                REAL_K6_SLO1_HEALTHY_EXPORT,
                scenario="slo1-booking",
                source_sha=SHA,
                origin="https://stage.test",
                environment="staging",
                vus=50,
                duration_s=300,
                exit_code=0,
                raw_summary_path="k6-summary.json",
            )
            rep_ok = slo.evaluate_all(norm_ok, mode="exploratory")
            rep_path.write_text(json.dumps(rep_ok), encoding="utf-8")
            self.assertEqual(gate.main(["--exit-code", "0", "--report", str(rep_path)]), 0)

            # B1 regression: k6 exit 99 with slow p95 (2500 ms) -> gate fails (rc=1)
            slow = json.loads(json.dumps(REAL_K6_SLO1_HEALTHY_EXPORT))
            slow["metrics"]["http_req_duration{name:book}"]["p(95)"] = 2500.0
            norm_fail = adapter.adapt(
                slow,
                scenario="slo1-booking",
                source_sha=SHA,
                origin="https://stage.test",
                environment="staging",
                vus=50,
                duration_s=300,
                exit_code=99,
                raw_summary_path="k6-summary.json",
            )
            rep_fail = slo.evaluate_all(norm_fail, mode="exploratory")
            self.assertEqual(rep_fail["slos"]["SLO1"]["status"], "FAIL")
            rep_path.write_text(json.dumps(rep_fail), encoding="utf-8")
            self.assertEqual(gate.main(["--exit-code", "99", "--report", str(rep_path)]), 1)

            # Non-zero k6 exit code fails even if report had no FAIL
            rep_path.write_text(json.dumps(rep_ok), encoding="utf-8")
            self.assertEqual(gate.main(["--exit-code", "99", "--report", str(rep_path)]), 1)

            # Missing report (e.g. k6 aborted with exit 108 before exporting summary) -> gate fails (rc=1)
            self.assertEqual(gate.main(["--exit-code", "108", "--report", str(Path(tmp) / "missing.json")]), 1)


if __name__ == "__main__":
    unittest.main()
