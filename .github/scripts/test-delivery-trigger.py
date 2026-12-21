#!/usr/bin/env python3
"""WW-131 regression tests for the delivery trigger, runner labels and disabled guards (AC01-AC04).

Verifies:
- ci.yml `delivery.if` uses `!cancelled()` (never implicit `success()` or blanket `always()`),
  requires `push` to `refs/heads/main` and `needs.quality-gate.result == 'success'`.
- Evaluates trusted and untrusted event/ref/gate/cancelled combinations against the real condition.
- delivery.yml and promote.yml use `[self-hosted, linux, deti-vm, staging|demo]`, guard self-hosted
  jobs behind explicit enable variables and emit hosted NOT_RUN summaries when disabled.
- load-test.yml restricts `base_url` to approved STAGING_URL / DEMO_URL origins before checkout/tokens.
- .github/actionlint.yaml lists `deti-vm`, `staging` and `demo`.
"""

import re
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]


def eval_delivery_if(
    *,
    cancelled: bool,
    event_name: str,
    ref: str,
    gate_result: str,
) -> bool:
    """Python mirror of the exact expression enforced in ci.yml `jobs.delivery.if`."""
    return (not cancelled) and event_name == "push" and ref == "refs/heads/main" and gate_result == "success"


def _job_block(text: str, job_name: str) -> str:
    match = re.search(rf"^  {re.escape(job_name)}:\n((?:    .*\n|\n)*)", text, re.MULTILINE)
    if not match:
        raise AssertionError(f"job {job_name!r} not found")
    return match.group(1)


class DeliveryTriggerTest(unittest.TestCase):
    def setUp(self):
        self.ci = (ROOT / ".github/workflows/ci.yml").read_text(encoding="utf-8")
        self.delivery = (ROOT / ".github/workflows/delivery.yml").read_text(encoding="utf-8")
        self.promote = (ROOT / ".github/workflows/promote.yml").read_text(encoding="utf-8")
        self.load_test = (ROOT / ".github/workflows/load-test.yml").read_text(encoding="utf-8")
        self.actionlint = (ROOT / ".github/actionlint.yaml").read_text(encoding="utf-8")

    def test_ci_delivery_if_exact_and_no_blanket_always(self):
        block = _job_block(self.ci, "delivery")
        self.assertIn("needs: quality-gate", block)
        expected = (
            "if: ${{ !cancelled() && github.event_name == 'push' && "
            "github.ref == 'refs/heads/main' && needs.quality-gate.result == 'success' }}"
        )
        self.assertIn(expected, block)
        self.assertNotIn("always()", block)
        self.assertIn("uses: ./.github/workflows/delivery.yml", block)

    def test_ci_delivery_matrix_ac01_ac02(self):
        # AC01: trusted main push with passing gate (whether E2E ran or was legitimately skipped)
        self.assertTrue(
            eval_delivery_if(
                cancelled=False,
                event_name="push",
                ref="refs/heads/main",
                gate_result="success",
            )
        )
        # AC02: every untrusted, cancelled or non-passing combination must be rejected
        for label, case in [
            (
                "pull_request",
                {"cancelled": False, "event_name": "pull_request", "ref": "refs/heads/main", "gate_result": "success"},
            ),
            (
                "workflow_dispatch",
                {
                    "cancelled": False,
                    "event_name": "workflow_dispatch",
                    "ref": "refs/heads/main",
                    "gate_result": "success",
                },
            ),
            (
                "schedule",
                {"cancelled": False, "event_name": "schedule", "ref": "refs/heads/main", "gate_result": "success"},
            ),
            (
                "tag push",
                {"cancelled": False, "event_name": "push", "ref": "refs/tags/v1.0.0", "gate_result": "success"},
            ),
            (
                "other branch",
                {
                    "cancelled": False,
                    "event_name": "push",
                    "ref": "refs/heads/WW-131-final-delivery",
                    "gate_result": "success",
                },
            ),
            (
                "cancelled main",
                {"cancelled": True, "event_name": "push", "ref": "refs/heads/main", "gate_result": "success"},
            ),
            (
                "failed gate",
                {"cancelled": False, "event_name": "push", "ref": "refs/heads/main", "gate_result": "failure"},
            ),
            (
                "skipped gate",
                {"cancelled": False, "event_name": "push", "ref": "refs/heads/main", "gate_result": "skipped"},
            ),
            (
                "cancelled gate",
                {"cancelled": False, "event_name": "push", "ref": "refs/heads/main", "gate_result": "cancelled"},
            ),
        ]:
            with self.subTest(case=label):
                self.assertFalse(eval_delivery_if(**case))

    def test_delivery_runner_labels_and_disabled_guard(self):
        stage_disabled = _job_block(self.delivery, "stage-disabled")
        self.assertIn("runs-on: ubuntu-latest", stage_disabled)
        self.assertIn("vars.STAGING_ENABLED != 'true'", stage_disabled)
        self.assertIn("NOT_RUN", stage_disabled)

        stage_preflight = _job_block(self.delivery, "stage-preflight")
        self.assertIn("runs-on: ubuntu-latest", stage_preflight)
        self.assertIn("STAGING_URL", stage_preflight)

        stage = _job_block(self.delivery, "stage")
        self.assertIn("runs-on: [self-hosted, linux, deti-vm, staging]", stage)
        self.assertIn("needs: [manifest, stage-preflight]", stage)
        self.assertIn("needs.stage-preflight.result == 'success'", stage)
        self.assertIn("vars.STAGING_ENABLED == 'true'", stage)
        self.assertNotIn("always()", stage)

    def test_promote_runner_labels_and_disabled_guard(self):
        preflight = _job_block(self.promote, "preflight")
        self.assertIn("runs-on: ubuntu-latest", preflight)
        self.assertIn("DEMO_ENABLED", preflight)
        self.assertIn("NOT_RUN", preflight)

        promote = _job_block(self.promote, "promote")
        self.assertIn("runs-on: [self-hosted, linux, deti-vm, demo]", promote)
        self.assertIn("needs: preflight", promote)
        self.assertIn("needs.preflight.outputs.enabled == 'true'", promote)
        self.assertIn("build-promotion-qual.sh", promote)
        self.assertNotIn("always()", promote)

    def test_load_test_restricts_target_origin_and_enforces_result_gate(self):
        self.assertIn("STAGING_URL", self.load_test)
        self.assertIn("DEMO_URL", self.load_test)
        self.assertIn("refusing to dispatch load or send credentials", self.load_test)
        # B1: final gate step must run after artifact upload and propagate k6 / SLO failures.
        upload_pos = self.load_test.find("actions/upload-artifact@")
        gate_pos = self.load_test.find("check-load-result.py")
        self.assertGreater(upload_pos, 0)
        self.assertGreater(gate_pos, upload_pos)
        self.assertIn("slo5-dashboards", self.load_test)
        self.assertIn("deployed_release", self.load_test)

    def test_actionlint_declares_deti_vm_labels(self):
        for label in ("deti-vm", "staging", "demo"):
            self.assertIn(f"- {label}", self.actionlint)


if __name__ == "__main__":
    unittest.main()
