#!/usr/bin/env python3
"""Offline validation of Grafana dashboard JSON, provisioning configs and label cardinality (WW-131, AC10)."""

import json
import unittest
from pathlib import Path

MONITORING = Path(__file__).resolve().parent
FORBIDDEN_LABELS = ("organization", "user", "email", "username", "tenant", "token", "password")


class MonitoringConfigTest(unittest.TestCase):
    def test_grafana_dashboard_json_and_low_cardinality(self):
        path = MONITORING / "grafana/dashboards/work-wheels-baseline.json"
        dashboard = json.loads(path.read_text(encoding="utf-8"))
        self.assertEqual(dashboard["uid"], "ww-baseline")
        panels = dashboard["panels"]
        self.assertGreaterEqual(len(panels), 11)
        titles = " ".join(p["title"] for p in panels)
        for expected in ("SLO1", "SLO2", "SLO3", "SLO5", "Backend logs"):
            self.assertIn(expected, titles)
        slo5_panel = next(p for p in panels if "SLO5" in p["title"])
        slo5_expr = slo5_panel["targets"][0]["expr"]
        for route_fragment in ("business-kpis", "department-usage", "me/.*"):
            self.assertIn(route_fragment, slo5_expr)
        for panel in panels:
            ds_uid = panel["datasource"]["uid"]
            self.assertIn(ds_uid, ("prometheus", "loki"))
            for target in panel.get("targets", []):
                expr = target.get("expr", "")
                for forbidden in FORBIDDEN_LABELS:
                    self.assertNotIn(f"{forbidden}=", expr, f"high-cardinality label in panel {panel['id']}")

    def test_alerts_preserve_existing_and_add_slo_rules_with_low_cardinality(self):
        alerts = (MONITORING / "alerts.yml").read_text(encoding="utf-8")
        for name in (
            "BackendDown",
            "HealthProbeFailing",
            "TelemetryBrokerDisconnected",
            "TelemetryRejectedHigh",
            "BookingLatencyHigh",
            "TelemetryLagHigh",
            "ApiErrorRateHigh",
        ):
            self.assertIn(f"alert: {name}", alerts)
        for forbidden in FORBIDDEN_LABELS:
            self.assertNotIn(f"{forbidden}=", alerts)

    def test_provisioning_files_exist_and_reference_expected_uids(self):
        ds = (MONITORING / "grafana/provisioning/datasources/datasources.yml").read_text(encoding="utf-8")
        self.assertIn("uid: prometheus", ds)
        self.assertIn("uid: loki", ds)
        db = (MONITORING / "grafana/provisioning/dashboards/dashboards.yml").read_text(encoding="utf-8")
        self.assertIn("/var/lib/grafana/dashboards", db)


if __name__ == "__main__":
    unittest.main()
