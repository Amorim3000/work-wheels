#!/usr/bin/env python3
"""Exit 0 only when the Work Wheels blueprint is really applied (not merely when Authentik is healthy).

The blueprint is applied atomically by the worker, so the provider's discovery document and the last flow
it creates both being served proves it. Stdlib only; runs inside the pinned Authentik image.
"""
import json
import os
import sys
import time
import urllib.error
import urllib.request

BASE = os.environ.get("AUTHENTIK_URL", "http://localhost:9000").rstrip("/")
CHECKS = [
    "/application/o/work-wheels/.well-known/openid-configuration",
    "/api/v3/flows/executor/ww-invitation-enrollment/",
    "/api/v3/flows/executor/ww-recovery/",
    "/api/v3/flows/executor/ww-invalidation/",
]
DEADLINE = time.time() + int(os.environ.get("READY_TIMEOUT_SECONDS", "300"))


def ok(path):
    try:
        with urllib.request.urlopen(BASE + path, timeout=5) as response:
            json.load(response)
            return response.status == 200
    except (urllib.error.URLError, ValueError, OSError):
        return False


while time.time() < DEADLINE:
    if all(ok(path) for path in CHECKS):
        print("authentik blueprint applied")
        sys.exit(0)
    time.sleep(3)
sys.exit("timed out waiting for the Work Wheels blueprint")
