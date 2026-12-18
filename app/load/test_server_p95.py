"""Tests for server_p95.py; expected values worked out by hand from PromQL's histogram_quantile rule.

cd app/load && python3 -m unittest -q
"""

import math
import os
import tempfile
import unittest

import server_p95

INF = math.inf


def exposition(fleet, tickets=None, other=None):
    """A /actuator/prometheus page: fleet split over two status series, so the per-uri sum is exercised."""
    lines = ["# HELP http_server_requests_seconds", "# TYPE http_server_requests_seconds histogram"]

    def series(uri, status, counts):
        for le, count in counts.items():
            edge = "+Inf" if le == INF else repr(le)
            lines.append(
                f'http_server_requests_seconds_bucket{{application="work-wheels-backend",method="GET",'
                f'outcome="SUCCESS",status="{status}",uri="{uri}",le="{edge}"}} {count}'
            )
        lines.append(f'http_server_requests_seconds_count{{method="GET",status="{status}",uri="{uri}"}} {counts[INF]}')

    half = {le: c // 2 for le, c in fleet.items()}
    series("/api/v1/dashboard/fleet", "200", half)
    series("/api/v1/dashboard/fleet", "304", {le: c - half[le] for le, c in fleet.items()})
    if tickets:
        series("/api/v1/dashboard/tickets", "200", tickets)
    if other:
        series("/api/v1/vehicles", "200", other)
    return "\n".join(lines) + "\n"


class QuantileTest(unittest.TestCase):
    def test_interpolates_inside_the_bucket_that_holds_the_rank(self):
        # 100 requests: 60 under 50 ms, 90 under 100 ms, all under 200 ms. Rank 95 falls in (0.1, 0.2],
        # 5 of its 10 requests in: 0.1 + 0.1 * 5/10 = 0.15 s.
        self.assertAlmostEqual(server_p95.quantile(0.95, {0.05: 60, 0.1: 90, 0.2: 100, INF: 100}), 0.15)

    def test_the_first_bucket_starts_at_zero(self):
        # All 10 under 50 ms: rank 9.5 of 10 in (0, 0.05] -> 0.05 * 9.5/10 = 0.0475 s.
        self.assertAlmostEqual(server_p95.quantile(0.95, {0.05: 10, 0.1: 10, INF: 10}), 0.0475)

    def test_a_rank_beyond_the_last_finite_edge_answers_that_edge(self):
        # 10 of 100 slower than 0.8 s: PromQL cannot see past the last finite edge and answers it.
        self.assertEqual(server_p95.quantile(0.95, {0.5: 80, 0.8: 90, INF: 100}), 0.8)

    def test_no_requests_is_no_value_not_zero(self):
        self.assertIsNone(server_p95.quantile(0.95, {0.05: 0, INF: 0}))

    def test_a_histogram_without_inf_is_refused(self):
        with self.assertRaises(ValueError):
            server_p95.quantile(0.95, {0.05: 1})


class SnapshotTest(unittest.TestCase):
    def test_sums_status_series_and_keeps_only_the_matching_uris(self):
        page = exposition(
            {0.05: 40, 0.8: 50, INF: 50}, tickets={0.05: 7, 0.8: 7, INF: 7}, other={0.05: 3, 0.8: 3, INF: 3}
        )
        found = server_p95.buckets(page, "^/api/v1/dashboard/")
        self.assertEqual(set(found), {"/api/v1/dashboard/fleet", "/api/v1/dashboard/tickets"})
        self.assertEqual(found["/api/v1/dashboard/fleet"], {0.05: 40, 0.8: 50, INF: 50})

    def test_the_window_is_the_increase_between_snapshots(self):
        before = server_p95.buckets(exposition({0.05: 10, 0.8: 10, INF: 10}), ".")
        after = server_p95.buckets(exposition({0.05: 30, 0.8: 50, INF: 50}), ".")
        self.assertEqual(server_p95.increase(before, after)["/api/v1/dashboard/fleet"], {0.05: 20, 0.8: 40, INF: 40})

    def test_a_counter_that_went_down_is_a_restart_and_is_refused(self):
        before = server_p95.buckets(exposition({0.05: 10, 0.8: 10, INF: 10}), ".")
        after = server_p95.buckets(exposition({0.05: 2, 0.8: 2, INF: 2}), ".")
        with self.assertRaises(ValueError):
            server_p95.increase(before, after)


class MainTest(unittest.TestCase):
    def run_main(self, before, after):
        with tempfile.TemporaryDirectory() as tmp:
            paths = []
            for name, text in (("before", before), ("after", after)):
                path = os.path.join(tmp, name)
                with open(path, "w", encoding="utf-8") as f:
                    f.write(text)
                paths.append(path)
            return server_p95.main(paths)

    def test_passes_when_every_endpoint_is_under_the_target(self):
        before = exposition({0.05: 0, 0.8: 0, INF: 0}, tickets={0.05: 0, 0.8: 0, INF: 0})
        after = exposition({0.05: 100, 0.8: 100, INF: 100}, tickets={0.05: 50, 0.8: 50, INF: 50})
        self.assertEqual(self.run_main(before, after), 0)

    def test_fails_when_an_endpoint_received_no_requests_in_the_window(self):
        before = exposition({0.05: 0, 0.8: 0, INF: 0}, tickets={0.05: 5, 0.8: 5, INF: 5})
        after = exposition({0.05: 100, 0.8: 100, INF: 100}, tickets={0.05: 5, 0.8: 5, INF: 5})
        self.assertEqual(self.run_main(before, after), 1)

    def test_fails_when_the_p95_is_at_or_over_the_target(self):
        before = exposition({0.05: 0, 0.8: 0, INF: 0})
        after = exposition({0.05: 10, 0.8: 20, INF: 100})
        self.assertEqual(self.run_main(before, after), 1)


if __name__ == "__main__":
    unittest.main()
