#!/usr/bin/env python3
"""Server-side p95 per route from two /actuator/prometheus snapshots (stdlib only; WW-165).

Reads WW-117's http_server_requests_seconds histogram (SLO buckets, no organization tag) before and after a load run,
sums the bucket increase per uri over method, status and outcome, and estimates the quantile with the linear
interpolation of PromQL's histogram_quantile. It is the same number as

  histogram_quantile(0.95, sum by (le, uri) (increase(http_server_requests_seconds_bucket{uri=~"..."}[window])))

for a stack that no Prometheus scrapes (a local run). With the SLO buckets the estimate is only as fine as the bucket
edges (50, 100, 200, 300, 500, 800 ms, ...): it says which side of 800 ms the p95 is on, not its exact value.

  curl -s http://localhost:8080/actuator/prometheus > before.txt   # then the k6 run, then the same into after.txt
  python3 app/load/server_p95.py before.txt after.txt --uri '^/api/v1/dashboard/'
"""

import argparse
import math
import re
import sys
from collections import defaultdict

BUCKET = "http_server_requests_seconds_bucket"
SAMPLE = re.compile(r"^(?P<name>[a-zA-Z_:][a-zA-Z0-9_:]*)\{(?P<labels>.*)\}\s+(?P<value>\S+)")
LABEL = re.compile(r'(?P<key>[a-zA-Z_][a-zA-Z0-9_]*)="(?P<value>(?:[^"\\]|\\.)*)"')


def buckets(text, uri_pattern):
    """Cumulative bucket counts summed per uri: {uri: {le: count}}."""
    wanted = re.compile(uri_pattern)
    out = defaultdict(lambda: defaultdict(float))
    for line in text.splitlines():
        match = SAMPLE.match(line)
        if not match or match["name"] != BUCKET:
            continue
        labels = {m["key"]: m["value"] for m in LABEL.finditer(match["labels"])}
        uri = labels.get("uri")
        if uri is None or "le" not in labels or not wanted.search(uri):
            continue
        out[uri][float(labels["le"])] += float(match["value"])
    return out


def increase(before, after):
    """Bucket increase per uri; a counter that went down (restart) is refused, not silently clipped."""
    result = {}
    for uri, counts in after.items():
        delta = {}
        for le, value in counts.items():
            previous = before.get(uri, {}).get(le, 0.0)
            if value < previous:
                raise ValueError(f"{uri} bucket le={le} went down ({previous} -> {value}): the backend restarted")
            delta[le] = value - previous
        result[uri] = delta
    return result


def quantile(q, cumulative):
    """histogram_quantile on one cumulative histogram {le: count}; None without observations."""
    edges = sorted(cumulative)
    if not edges or edges[-1] != math.inf:
        raise ValueError("histogram without a +Inf bucket")
    total = cumulative[math.inf]
    if total == 0:
        return None
    rank = q * total
    lower, below = 0.0, 0.0
    for le in edges:
        count = cumulative[le]
        if count >= rank:
            if le == math.inf:
                return edges[-2] if len(edges) > 1 else math.inf  # PromQL answers the highest finite edge
            if count == below:
                return le
            return lower + (le - lower) * (rank - below) / (count - below)
        lower, below = le, count
    return edges[-2]


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("before")
    parser.add_argument("after")
    parser.add_argument("--uri", default="^/api/v1/dashboard/", help="regular expression on the uri label")
    parser.add_argument("--quantile", type=float, default=0.95)
    parser.add_argument("--target-ms", type=float, default=800.0)
    args = parser.parse_args(argv)
    with open(args.before, encoding="utf-8") as b, open(args.after, encoding="utf-8") as a:
        delta = increase(buckets(b.read(), args.uri), buckets(a.read(), args.uri))
    if not delta:
        print(f"no {BUCKET} sample matches uri {args.uri!r}", file=sys.stderr)
        return 1
    failed = False
    print(f"{'uri':40} {'requests':>9} {'p' + format(args.quantile * 100, 'g') + ' ms':>10}  verdict")
    for uri in sorted(delta):
        requests = delta[uri].get(math.inf, 0.0)
        value = quantile(args.quantile, delta[uri])
        if value is None:
            failed = True
            print(f"{uri:40} {0:>9} {'-':>10}  FAIL (no requests)")
            continue
        ms = value * 1000
        verdict = "PASS" if ms < args.target_ms else "FAIL"
        failed |= verdict == "FAIL"
        print(f"{uri:40} {requests:>9.0f} {ms:>10.1f}  {verdict} (target < {args.target_ms:g} ms)")
    return 1 if failed else 0


if __name__ == "__main__":
    sys.exit(main())
