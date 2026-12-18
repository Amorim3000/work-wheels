#!/usr/bin/env python3
"""Measures how many feasible t-way combinations of a PICT model a generated suite contains.

Independent of PICT: it reads the model, enumerates the combinations the constraints allow and looks each one up in
the rows. Exit status 1 when a row breaks a constraint or a feasible combination is missing.
  coverage.py <model.pict> <rows.tsv> <t>
"""
import itertools
import re
import sys


def unquote(text):
    return text.strip().strip('"')


def parse(path):
    parameters, rules, text = {}, [], ""
    for line in open(path):
        line = line.strip()
        if not line or line.startswith("#"):
            continue
        if text or line.startswith("IF"):
            text += " " + line
            if text.endswith(";"):
                left, right = re.fullmatch(r"\s*IF (.*) THEN (.*);", text).groups()
                rules.append((condition(left), condition(right)))
                text = ""
            continue
        name, values = line.split(":", 1)
        parameters[name.strip()] = [v.strip() for v in values.split(",")]
    return parameters, rules


def condition(text):
    equal = re.fullmatch(r"\[(\w+)\] = (.+)", text.strip())
    if equal:
        return equal.group(1), {unquote(equal.group(2))}
    member = re.fullmatch(r"\[(\w+)\] in \{(.+)\}", text.strip())
    if not member:
        raise SystemExit(f"unsupported condition: {text}")
    return member.group(1), {unquote(v) for v in member.group(2).split(",")}


def allowed(row, rules):
    return all(row[a] not in left or row[b] in right for (a, left), (b, right) in rules)


def feasible(partial, parameters, rules):
    """Whether the remaining parameters can be completed; only those named in a rule matter."""
    named = sorted({p for (a, _), (b, _) in rules for p in (a, b)} - partial.keys())
    return any(
        allowed({**partial, **dict(zip(named, values))}, rules)
        for values in itertools.product(*(parameters[n] for n in named))
    )


def main(model, rows_path, t):
    parameters, rules = parse(model)
    lines = [line.rstrip("\n").split("\t") for line in open(rows_path)]
    rows = [dict(zip(lines[0], line)) for line in lines[1:]]
    broken = [r for r in rows if not allowed(r, rules)]
    total = covered = excluded = 0
    missing = []
    seen = set()
    for names in itertools.combinations(parameters, t):
        seen = {tuple(r[n] for n in names) for r in rows}
        for values in itertools.product(*(parameters[n] for n in names)):
            partial = dict(zip(names, values))
            free = {p for (a, _), (b, _) in rules for p in (a, b)} - partial.keys()
            ok = feasible(partial, parameters, rules) if free or rules else True
            if not ok:
                excluded += 1
                continue
            total += 1
            if values in seen:
                covered += 1
            else:
                missing.append(partial)
    print(f"{rows_path.split('/')[-1]}: {len(rows)} rows, {t}-way: {covered}/{total} feasible combinations covered"
          f" ({100 * covered / total:.1f}%), {excluded} excluded by constraints, {len(broken)} invalid rows")
    for partial in missing[:5]:
        print("  missing:", partial)
    return 1 if broken or missing else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1], sys.argv[2], int(sys.argv[3])))
