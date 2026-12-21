"""Preview repository labels or add only missing names using the operator's GitHub CLI."""
import argparse
import json
import re
import subprocess
from pathlib import Path

REPO = "Amorim3000/work-wheels"


DEFAULT_CATALOG = Path(__file__).with_name("catalog.json")


def catalogue(path=DEFAULT_CATALOG):
    labels = json.loads(path.read_text(encoding="utf-8"))
    seen = set()
    for item in labels:
        name = item["name"]
        if not re.fullmatch(r"(area|type|risk|needs):[a-z][a-z-]+", name) or len(name) > 50 or name in seen:
            raise ValueError(f"Invalid or duplicate label: {name}")
        if not re.fullmatch(r"[a-fA-F0-9]{6}", item["color"]):
            raise ValueError(f"Invalid colour: {name}")
        if not 1 <= len(item["description"].strip()) <= 100:
            raise ValueError(f"Invalid description: {name}")
        seen.add(name)
    return labels


def current_labels():
    # One object per line, including all pages on older gh versions.
    raw = subprocess.check_output(
        ["gh", "api", "--hostname", "github.com", "--paginate", f"repos/{REPO}/labels?per_page=100",
         "--jq", ".[] | {name, color, description} | @json"],
        text=True,
    )
    return [json.loads(line) for line in raw.splitlines() if line.strip()]


def plan(desired, current):
    by_name = {label["name"].casefold(): label for label in current}
    for item in desired:
        old = by_name.get(item["name"].casefold())
        if old is None:
            yield "missing", item
        elif old["color"].lower() != item["color"].lower() or old.get("description") != item["description"]:
            yield "preserve-drift", item
        else:
            yield "present", item


def sync(apply=False):
    desired = catalogue()
    for status, item in plan(desired, current_labels()):
        print(status, item["name"])
        if apply and status == "missing":
            # Never force an update. A concurrent create stops this run safely.
            subprocess.run(
                ["gh", "label", "create", item["name"], "--repo", f"github.com/{REPO}",
                 "--color", item["color"], "--description", item["description"]],
                check=True,
            )


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    mode = parser.add_mutually_exclusive_group()
    mode.add_argument("--offline", action="store_true", help="Validate the catalogue with no network or gh dependency")
    mode.add_argument("--apply", action="store_true", help=f"Create missing labels on github.com/{REPO}")
    args = parser.parse_args()
    if args.offline:
        print(f"{len(catalogue())} valid labels")
    else:
        sync(args.apply)
