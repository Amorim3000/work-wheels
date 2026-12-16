// SLO1 booking creation and SLO2 availability search workload. Run against the WW-84 synthetic staging dataset.
// Example:
// BASE_URL=https://staging.example TOKENS=orgA,orgB,orgC HUB_IDS='hubA|hubA2,hubB,hubC' \
//   k6 run --summary-export=k6-booking-summary.json app/load/k6-booking-flow.js
import http from "k6/http";
import exec from "k6/execution";
import { check, sleep } from "k6";
import { Rate } from "k6/metrics";
import { validSearch } from "./lib/availability.js";

const BASE = __ENV.BASE_URL || "http://localhost:8080";
const TOKENS = (__ENV.TOKENS || "").split(",").filter(Boolean);
const MIN_ORGS = Number(__ENV.MIN_ORGS || 3);
const HUB_IDS = (__ENV.HUB_IDS || "")
  .split(",")
  .map((org) => org.split("|").filter(Boolean));
const TYPE = __ENV.VEHICLE_TYPE || "ELECTRIC_BIKE";
const TECHNICAL_FAILURE = new Rate("booking_technical_failure");
const SEARCH_TECHNICAL_FAILURE = new Rate("search_technical_failure");
const headersFor = (token) => ({
  Authorization: `Bearer ${token}`,
  "Content-Type": "application/json",
});
const HOUR = 3600 * 1000;

export const options = {
  scenarios: {
    booking_flow: {
      executor: "constant-vus",
      vus: Number(__ENV.VUS || 50),
      duration: __ENV.DURATION || "5m",
    },
  },
  thresholds: {
    "http_req_duration{name:book}": ["p(95)<500"],
    "http_req_duration{name:search}": ["p(95)<300"],
    "http_reqs{name:search}": ["count>0"],
    search_technical_failure: ["rate<0.01"],
    "http_reqs{name:book}": ["count>0"],
    booking_technical_failure: ["rate<0.01"],
    checks: ["rate>0.99"],
  },
};

// Business outcomes under contention are expected; 5xx, network and unexpected statuses are technical failures.
http.setResponseCallback(http.expectedStatuses(200, 201, 409, 422));

export function setup() {
  if (TOKENS.length < MIN_ORGS) {
    exec.test.abort(
      `TOKENS must contain at least ${MIN_ORGS} synthetic organization tokens. No measurement taken.`,
    );
  }
  const hubsByToken = TOKENS.map((token, i) => {
    if (__ENV.HUB_IDS) return HUB_IDS[i] || [];
    const response = http.get(`${BASE}/api/v1/hubs`, {
      headers: headersFor(token),
      tags: { name: "probe" },
    });
    return response.status === 200 && Array.isArray(response.json())
      ? response.json().map((h) => String(h.id))
      : [];
  });
  const emptyIndex = hubsByToken.findIndex((hubs) => hubs.length === 0);
  if (emptyIndex >= 0) {
    exec.test.abort(
      `No synthetic hubs for token ${emptyIndex + 1}; provide HUB_IDS or verify GET /api/v1/hubs. No measurement taken.`,
    );
  }
  const probe = http.get(`${BASE}/api/v1/bookings`, {
    headers: headersFor(TOKENS[0]),
    tags: { name: "probe" },
  });
  if (probe.status !== 200) {
    exec.test.abort(
      `Booking API probe returned ${probe.status}; no SLO measurement taken.`,
    );
  }
  const probeStart = new Date(Date.now() + 24 * HOUR).toISOString();
  const searchProbe = http.get(
    `${BASE}/api/v1/availability?hubId=${encodeURIComponent(hubsByToken[0][0])}&type=${encodeURIComponent(TYPE)}&start=${encodeURIComponent(probeStart)}&durationMinutes=60`,
    { headers: headersFor(TOKENS[0]), tags: { name: "probe" } },
  );
  const searchProbeRequest = {
    hubId: hubsByToken[0][0],
    type: TYPE,
    start: probeStart,
    durationMinutes: 60,
  };
  if (!validSearch(searchProbe, searchProbeRequest)) {
    exec.test.abort(
      `Availability API probe returned ${searchProbe.status} without a valid result; no SLO2 measurement taken.`,
    );
  }
  return { hubsByToken };
}

export default function (data) {
  const tokenIndex = (exec.vu.idInTest - 1) % TOKENS.length;
  const headers = headersFor(TOKENS[tokenIndex]);
  const iteration = exec.scenario.iterationInTest;
  const start = new Date(
    Date.now() + (24 + ((exec.vu.idInTest * 7 + iteration) % 672)) * HOUR,
  ).toISOString();
  const hubs = data.hubsByToken[tokenIndex];
  const hubId = hubs[(exec.vu.idInTest + iteration) % hubs.length];
  const query = `hubId=${encodeURIComponent(hubId)}&type=${encodeURIComponent(TYPE)}&start=${encodeURIComponent(start)}&durationMinutes=60`;
  const search = http.get(`${BASE}/api/v1/availability?${query}`, {
    headers,
    tags: { name: "search" },
  });
  // The hub, type, start and duration are always valid here, so only a well-formed 200 is a success.
  const searchValid = validSearch(search, {
    hubId,
    type: TYPE,
    start,
    durationMinutes: 60,
  });
  SEARCH_TECHNICAL_FAILURE.add(!searchValid);
  check(search, { "search returned a valid result": () => searchValid });
  const response = http.post(
    `${BASE}/api/v1/bookings`,
    JSON.stringify({ hubId, type: TYPE, start, durationMinutes: 60 }),
    { headers, tags: { name: "book" } },
  );
  const expected = [201, 409, 422].includes(response.status);
  TECHNICAL_FAILURE.add(!expected);
  check(response, {
    "booking returned a defined business outcome": () => expected,
  });
  sleep(1);
}
