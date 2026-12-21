import importlib.util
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

SHA = "0123456789abcdef0123456789abcdef01234567"


class K6AdapterTest(unittest.TestCase):
    def test_slo1_harness_summary_passes_when_complete(self):
        summary = {
            "metrics": {
                "http_req_duration{name:book}": {"values": {"p(95)": 142.5}},
                "http_reqs{name:book}": {"values": {"count": 120}},
                "booking_created_201": {"values": {"count": 100}},
                "booking_business_refused": {"values": {"count": 20}},
                "booking_technical_errors": {"values": {"count": 0}},
                "booking_body_valid": {"values": {"rate": 1.0}},
            }
        }
        norm = adapter.adapt(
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
        rep = slo.evaluate_all(norm)
        self.assertEqual(rep["slos"]["SLO1"]["status"], "PASS")

    def test_plain_booking_flow_omits_missing_counters_and_fails_closed(self):
        summary = {
            "metrics": {
                "http_req_duration{name:book}": {"values": {"p(95)": 80.0}},
                "http_reqs{name:book}": {"values": {"count": 50}},
            }
        }
        norm = adapter.adapt(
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
        self.assertNotIn("created_201", norm["SLO1"])
        self.assertEqual(slo.evaluate_all(norm)["slos"]["SLO1"]["status"], "FAIL")

    def test_dashboards_without_personal_route_stays_not_run(self):
        summary = {
            "metrics": {
                "http_req_duration{name:fleet}": {"values": {"p(95)": 120.0}},
                "http_reqs{name:fleet}": {"values": {"count": 200}},
            }
        }
        norm = adapter.adapt(
            summary,
            scenario="dashboards",
            source_sha=SHA,
            origin="https://stage.test",
            environment="reference",
            vus=25,
            duration_s=180,
            exit_code=0,
            raw_summary_path="k6-summary.json",
        )
        self.assertEqual(slo.evaluate_all(norm)["slos"]["SLO5"]["status"], "NOT_RUN")

    def test_availability_missing_dataset_fails_closed(self):
        summary = {
            "metrics": {
                "http_req_duration{name:search}": {"values": {"p(95)": 50.0}},
                "http_reqs{name:search}": {"values": {"count": 500}},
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


if __name__ == "__main__":
    unittest.main()
