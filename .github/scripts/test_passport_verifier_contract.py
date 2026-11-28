#!/usr/bin/env python3
"""Producer/consumer contract C3: a Passport written by quality-passport.py (WW-104) is judged by the real
app/deploy/verify-passport.sh (WW-77), the script delivery.yml runs before it builds anything.

The two were built in parallel and each is tested against its own hand-made input; this test is the only place
where they meet. It fails when either side changes the schema, the check ids, or what counts as a pass.
Needs jq (present on GitHub runners). Without jq it skips locally and fails under CI, so the gate cannot go quiet.
"""
import importlib.util
import json
import os
import shutil
import subprocess
import sys
import tempfile
import unittest

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.dirname(os.path.dirname(HERE))
VERIFY = os.path.join(ROOT, "app", "deploy", "verify-passport.sh")
GENERATOR = os.path.join(HERE, "quality-passport.py")
SHA, REPO, RUN, ATTEMPT = "a" * 40, "Owner/work-wheels", "100", "1"

_spec = importlib.util.spec_from_file_location("tqp", os.path.join(HERE, "test_quality_passport.py"))
tqp = importlib.util.module_from_spec(_spec)
_spec.loader.exec_module(tqp)


def main_push_needs():
    """What a green push to main looks like: E2E not selected, so skipped with the risk reason; Sonar ran in backend."""
    needs = tqp.needs_ok()
    needs.setdefault("risk", {}).setdefault("outputs", {}).update(
        {"e2e": "false", "reason": "push run: E2E is covered by the scheduled and release-qualification runs"})
    needs["e2e"] = {"result": "skipped", "outputs": {}}
    needs.setdefault("backend", {}).setdefault("outputs", {})["sonar"] = "success"
    return needs


@unittest.skipUnless(shutil.which("jq") or os.environ.get("CI"), "jq not installed (required under CI)")
class PassportVerifierContract(unittest.TestCase):
    def passport(self, mutate=None, event="push", ref="refs/heads/main", sha=SHA):
        d = tempfile.mkdtemp()
        self.addCleanup(shutil.rmtree, d, ignore_errors=True)
        tqp.evidence(d, sha)
        needs = main_push_needs()
        if mutate:
            mutate(needs)
        with open(os.path.join(d, "needs.json"), "w") as f:
            json.dump(needs, f)
        env = dict(os.environ, GITHUB_REPOSITORY=REPO, GITHUB_SHA=sha, GITHUB_EVENT_NAME=event, GITHUB_REF=ref,
                   GITHUB_RUN_ID=RUN, GITHUB_RUN_ATTEMPT=ATTEMPT)
        env.pop("GITHUB_STEP_SUMMARY", None)
        out = os.path.join(d, "quality-passport.json")
        subprocess.run([sys.executable, GENERATOR, "--needs", os.path.join(d, "needs.json"), "--evidence", d, "--out", out],
                       env=env, capture_output=True, text=True)
        return out

    def verify(self, path, sha=SHA):
        return subprocess.run([VERIFY, path, REPO, sha, RUN, ATTEMPT], capture_output=True, text=True)

    def test_green_push_to_main_is_accepted(self):
        r = self.verify(self.passport())
        self.assertEqual(r.returncode, 0, r.stderr)

    def test_every_merge_required_job_failing_is_rejected(self):
        for job in ("backend", "frontend", "simulator", "docs", "security", "workflow-lint", "quality-gate-selftest"):
            with self.subTest(job=job):
                path = self.passport(lambda n, j=job: n[j].update(result="failure"))
                self.assertNotEqual(self.verify(path).returncode, 0)

    def test_omitted_job_is_rejected(self):
        r = self.verify(self.passport(lambda n: n.pop("simulator")))
        self.assertNotEqual(r.returncode, 0)

    def test_failed_scanner_step_is_rejected(self):
        r = self.verify(self.passport(lambda n: n["backend"]["outputs"].update(sonar="failure")))
        self.assertNotEqual(r.returncode, 0)
        self.assertIn("sonar", r.stderr)

    def test_pull_request_passport_is_not_delivery_evidence(self):
        r = self.verify(self.passport(event="pull_request", ref="refs/pull/1/merge"))
        self.assertNotEqual(r.returncode, 0)

    def test_passport_of_another_commit_is_rejected(self):
        r = self.verify(self.passport(), sha="b" * 40)
        self.assertNotEqual(r.returncode, 0)
        self.assertIn("source_sha", r.stderr)


if __name__ == "__main__":
    unittest.main()
