// PREPARED, NOT EXECUTED (2026-11-19). The search and booking endpoints do not exist on main yet.
// Critical flow for SLO1 (booking) and SLO2 (search) of the product specification (agreed by the
// Product Owner on 2026-11-25, ADR 0017). See doc/content/qa/slo-and-load.md.
// Endpoints follow the product specification (section 5) and ADR 0010: the user asks for a hub, a vehicle
// type, a start and a duration; the system assigns the vehicle. GET /api/v1/vehicles, POST /api/v1/bookings.
// Hubs come from HUB_IDS (comma-separated) or, when unset, from GET /api/v1/hubs; VEHICLE_TYPE defaults to e-bike.
// Run (needs a deployed instance with synthetic seed data and one bearer token per seeded organization):
//   BASE_URL=https://staging.example TOKENS=tokenOrgA,tokenOrgB,tokenOrgC HUB_IDS=hub1,hub2 k6 run --summary-export=k6-summary.json app/load/k6-booking-flow.js
import http from 'k6/http';
import exec from 'k6/execution';
import { check, sleep } from 'k6';

const BASE = __ENV.BASE_URL || 'http://localhost:8080';
const TOKENS = (__ENV.TOKENS || '').split(',').filter((t) => t);
const MIN_ORGS = Number(__ENV.MIN_ORGS || 3); // SLO1 load is mixed across the 3 seeded organizations
const headersFor = (token) => ({ Authorization: `Bearer ${token}`, 'Content-Type': 'application/json' });
const HOUR = 3600 * 1000;
const HUB_IDS = (__ENV.HUB_IDS || '').split(',').filter((h) => h);
const TYPE = __ENV.VEHICLE_TYPE || 'e-bike';
const DURATION_MIN = 60; // within the 2-hour maximum (BR3)
const availabilityQuery = (hub, start) => `hub=${encodeURIComponent(hub)}&type=${encodeURIComponent(TYPE)}&start=${start}&duration=${DURATION_MIN}`;

export const options = {
  scenarios: {
    booking_flow: {
      executor: 'constant-vus',
      vus: Number(__ENV.VUS || 50), // SLO1: 50 concurrent virtual users
      duration: __ENV.DURATION || '5m', // SLO1: 5 minutes
    },
  },
  thresholds: {
    // SLO1: p95 of POST /api/v1/bookings below 500 ms, error rate below 1 percent
    'http_req_duration{name:book}': [{ threshold: 'p(95)<500', abortOnFail: false }],
    // SLO2: p95 of GET /api/v1/vehicles below 300 ms (agreed 2026-11-25, ADR 0017)
    'http_req_duration{name:search}': [{ threshold: 'p(95)<300', abortOnFail: false }],
    // Without samples a latency threshold passes vacuously: require that bookings and searches really happened.
    'http_reqs{name:book}': ['count>0'],
    'http_reqs{name:search}': ['count>0'],
    http_req_failed: ['rate<0.01'],
    checks: ['rate>0.99'],
  },
};

// 201 created, 409 and 422 are legitimate business refusals under contention (overlap, quota); anything else counts as failed.
http.setResponseCallback(http.expectedStatuses(200, 201, 409, 422));

// Refuses to run against a target without the critical flow, so a missing endpoint can never produce a passing result.
export function setup() {
  if (TOKENS.length < MIN_ORGS) {
    exec.test.abort(`TOKENS must hold at least ${MIN_ORGS} comma-separated bearer tokens (one per seeded organization); got ${TOKENS.length}. No measurement taken.`);
  }
  let hubs = HUB_IDS;
  if (hubs.length === 0) {
    const list = http.get(`${BASE}/api/v1/hubs`, { headers: headersFor(TOKENS[0]), tags: { name: 'probe' } });
    hubs = list.status === 200 && Array.isArray(list.json()) ? list.json().map((h) => String(h.id)) : [];
  }
  if (hubs.length === 0) {
    exec.test.abort('No hubs: set HUB_IDS or seed hubs readable at GET /api/v1/hubs. No measurement taken.');
  }
  const probe = http.get(`${BASE}/api/v1/vehicles?${availabilityQuery(hubs[0], new Date(Date.now() + 24 * HOUR).toISOString())}`, { headers: headersFor(TOKENS[0]), tags: { name: 'probe' } });
  if (probe.status !== 200) {
    exec.test.abort(`Critical flow not available: GET /api/v1/vehicles returned ${probe.status}. No measurement taken.`);
  }
  return { hubs };
}

export default function (data) {
  const headers = headersFor(TOKENS[(exec.vu.idInTest - 1) % TOKENS.length]);
  // Spread one-hour starts per VU and iteration over 1..29 days ahead (horizon 30 days, BR26),
  // so refusals stay realistic rather than guaranteed.
  const start = new Date(Date.now() + (24 + ((exec.vu.idInTest * 7 + exec.scenario.iterationInTest) % 672)) * HOUR).toISOString();
  const hubId = data.hubs[(exec.vu.idInTest + exec.scenario.iterationInTest) % data.hubs.length];

  const search = http.get(`${BASE}/api/v1/vehicles?${availabilityQuery(hubId, start)}`, { headers, tags: { name: 'search' } });
  const found = check(search, { 'search 200': (r) => r.status === 200 });
  const vehicles = found ? search.json() : [];
  if (Array.isArray(vehicles) && vehicles.length > 0) {
    // The system assigns the vehicle (ADR 0010): the request names hub, type, start and duration, never a vehicle.
    const booking = http.post(`${BASE}/api/v1/bookings`, JSON.stringify({ hubId, type: TYPE, start, durationMinutes: DURATION_MIN }), { headers, tags: { name: 'book' } });
    check(booking, { 'booking accepted or refused with a reason': (r) => [201, 409, 422].includes(r.status) });
  }
  sleep(1);
}
