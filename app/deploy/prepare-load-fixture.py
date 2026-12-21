#!/usr/bin/env python3
"""Idempotent helper documenting/provisioning the 3rd client organization for SLO1 load (WW-131).

Background: `SyntheticDataset` seeds 3 organizations = 1 operator (`Work Wheels`) + 2 client
organizations (`Hospital da Ria`, `Universidade de Aveiro`). `app/load/k6-booking-flow.js` requires
`MIN_ORGS=3` distinct bearer tokens. This helper prepares an isolated synthetic 3rd client org
(`Load Org Gamma`) via public REST APIs without reusing tokens or modifying business code.

Modes:
- `--dry-run`: prints the planned API operations without sending any network request.
- `--check`: reads organizations/hubs via operator token and exits 0 only if >= 3 client orgs exist.
- `--apply`: idempotently creates `Load Org Gamma`, its hub, allocates/activates bikes and sets quota.
  (User invitation activation stays an explicit operator/Authentik step — no secrets printed.)
"""

from __future__ import annotations

import argparse
import json
import os
import sys
import urllib.request

DEFAULT_ORG_NAME = "Load Org Gamma"
DEFAULT_HUB_NAME = "Gamma Load Hub"


def plan_client_orgs(organizations: list[dict], *, min_client_orgs: int = 3) -> dict:
    clients = [o for o in organizations if o.get("kind") == "CLIENT"]
    missing = max(0, min_client_orgs - len(clients))
    return {
        "total_organizations": len(organizations),
        "client_organizations": len(clients),
        "min_client_orgs": min_client_orgs,
        "ready": missing == 0,
        "missing_client_orgs": missing,
        "action": "none" if missing == 0 else f"create synthetic client org '{DEFAULT_ORG_NAME}'",
    }


def _api(base: str, token: str, method: str, path: str, body: dict | None = None):
    data = json.dumps(body).encode("utf-8") if body is not None else None
    req = urllib.request.Request(
        f"{base.rstrip('/')}/api/v1{path}",
        data=data,
        method=method,
        headers={"Authorization": f"Bearer {token}", "Content-Type": "application/json"},
    )
    with urllib.request.urlopen(req, timeout=15) as resp:
        return resp.status, json.loads(resp.read().decode("utf-8"))


def main(argv=None) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--base-url", default="https://staging.example.invalid")
    mode = parser.add_mutually_exclusive_group(required=True)
    mode.add_argument("--dry-run", action="store_true")
    mode.add_argument("--check", action="store_true")
    mode.add_argument("--apply", action="store_true")
    parser.add_argument("--vehicle-count", type=int, default=4)
    args = parser.parse_args(argv)

    if args.dry_run:
        print(
            json.dumps(
                {
                    "mode": "dry-run",
                    "target": args.base_url,
                    "steps": [
                        "GET /api/v1/organizations (check CLIENT count >= 3)",
                        f"POST /api/v1/organizations {{name: '{DEFAULT_ORG_NAME}'}} (only if missing)",
                        f"POST /api/v1/hubs {{name: '{DEFAULT_HUB_NAME}', physicalCapacity: 50}}",
                        f"POST /api/v1/organizations/{{id}}/vehicle-allocations {{vehicleCount: {args.vehicle_count}}}",
                        "PUT /api/v1/vehicles/{id}/current-hub + POST /api/v1/vehicles/{id}/activate",
                        "Operator step: invite & activate synthetic employee in Authentik to mint 3rd bearer token",
                    ],
                },
                indent=2,
            )
        )
        return 0

    token = os.environ.get("WW_OPERATOR_TOKEN", "")
    if not token:
        print("WW_OPERATOR_TOKEN env var is required for --check/--apply", file=sys.stderr)
        return 2

    _, orgs = _api(args.base_url, token, "GET", "/organizations")
    status = plan_client_orgs(orgs)
    print(json.dumps(status, indent=2))
    if args.check:
        return 0 if status["ready"] else 1

    if status["ready"]:
        return 0
    existing = next((o for o in orgs if o.get("name") == DEFAULT_ORG_NAME), None)
    if existing:
        org_id = existing["id"]
    else:
        _, created = _api(args.base_url, token, "POST", "/organizations", {"name": DEFAULT_ORG_NAME})
        org_id = created["id"]
    _, hubs = _api(args.base_url, token, "GET", "/hubs")
    if not any(h.get("organizationId") == org_id for h in hubs):
        _, hub = _api(
            args.base_url,
            token,
            "POST",
            "/hubs",
            {
                "organizationId": org_id,
                "name": DEFAULT_HUB_NAME,
                "location": "Synthetic Load Hub",
                "latitude": 40.631,
                "longitude": -8.653,
                "physicalCapacity": 50,
            },
        )
        _, alloc = _api(
            args.base_url,
            token,
            "POST",
            f"/organizations/{org_id}/vehicle-allocations",
            {"vehicleCount": args.vehicle_count},
        )
        for vid in alloc.get("allocatedVehicleIds", []):
            _api(args.base_url, token, "PUT", f"/vehicles/{vid}/current-hub", {"hubId": hub["id"]})
            _, v = _api(args.base_url, token, "GET", f"/vehicles/{vid}")
            _api(args.base_url, token, "POST", f"/vehicles/{vid}/activate", {"version": v["version"]})
    print(
        f"Prepared {DEFAULT_ORG_NAME} ({org_id}). Operator must invite/activate a synthetic user "
        "in Authentik and set its department quota to mint the 3rd token."
    )
    return 0


if __name__ == "__main__":
    sys.exit(main())
