#!/usr/bin/env python3
"""Verify WW-30 PICT output dimensions and combinatorial coverage."""

from __future__ import annotations

import csv
import itertools
from pathlib import Path


ROOT = Path(__file__).parent


def model_domains(path: Path) -> dict[str, set[str]]:
    domains: dict[str, set[str]] = {}
    for raw in path.read_text().splitlines():
        line = raw.split("#", maxsplit=1)[0].strip()
        if not line or line.startswith("{") or ":" not in line:
            continue
        name, values = line.split(":", maxsplit=1)
        domains[name.strip()] = {value.strip() for value in values.split(",")}
    return domains


def generated_rows(path: Path) -> tuple[list[str], list[dict[str, str]]]:
    with path.open(newline="") as result:
        reader = csv.DictReader(result, delimiter="\t")
        return list(reader.fieldnames or []), list(reader)


def main() -> None:
    refusal_model = model_domains(ROOT / "wm30-refusal-matrix.pict")
    headers, rows = generated_rows(ROOT / "results/wm30-refusal-matrix-pairwise.tsv")
    assert headers == list(refusal_model), "PICT factor header differs from the model"
    for row in rows:
        assert all(row[name] in refusal_model[name] for name in headers), row

    total_pairs = covered_pairs = 0
    for left, right in itertools.combinations(headers, 2):
        expected = set(itertools.product(refusal_model[left], refusal_model[right]))
        observed = {(row[left], row[right]) for row in rows}
        assert observed <= expected
        total_pairs += len(expected)
        covered_pairs += len(observed)
    assert len(rows) == 732, f"expected 732 refusal rows, got {len(rows)}"
    assert (covered_pairs, total_pairs) == (404, 404), (covered_pairs, total_pairs)

    for model_name, output_name, expected_count in (
        ("wm30-quota-time-state.pict", "wm30-quota-time-state-3way.tsv", 120),
        ("wm30-role-tenant-operation.pict", "wm30-role-tenant-operation-3way.tsv", 84),
    ):
        domains = model_domains(ROOT / model_name)
        headers, rows = generated_rows(ROOT / "results" / output_name)
        expected_rows = set(itertools.product(*(domains[name] for name in headers)))
        observed_rows = {tuple(row[name] for name in headers) for row in rows}
        assert headers == list(domains), f"{model_name}: factor header differs from model"
        assert observed_rows == expected_rows, f"{model_name}: full factorial coverage differs"
        assert len(rows) == expected_count, f"{model_name}: expected {expected_count} rows, got {len(rows)}"

    print("PICT output checks passed: 404/404 pairs; 120 and 84 full-factorial rows.")


if __name__ == "__main__":
    main()
