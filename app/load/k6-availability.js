// SLO2: p95 of GET /api/v1/availability below 300 ms with 50 concurrent users, 60 vehicles and 10 000 bookings.
// Mix of performance-slo2-design.md (WW-29): 65 % found, 15 % "now", 10 % empty with alternatives, 5 % invalid, 5 % foreign hub,
// with quota refusals among the found share when the user's department is full. Every answer is compared with the one
// the dataset generator computed, so a fast wrong answer fails the run.
//   DATA=/data/workload.json BASE_URL=http://localhost:8080 k6 run app/load/k6-availability.js
//   ONLY=empty THINK=0 ...   every user repeats searches that need the alternatives (the connection-use regression)
// DATA comes from app/load/local/rehearse.py. A run on a developer machine is a local rehearsal, not the WW-84 measurement.
import http from "k6/http";
import exec from "k6/execution";
import { check, sleep } from "k6";
import { SharedArray } from "k6/data";
import { Counter, Rate } from "k6/metrics";
import { alternativesOf, listed, validProblem, validSearch } from "./lib/availability.js";

const BASE = __ENV.BASE_URL || "http://localhost:8080";
const ONLY = __ENV.ONLY || "";
const THINK = Number(__ENV.THINK === undefined ? 2 : __ENV.THINK);
const users = new SharedArray("users", () =>
  JSON.parse(open(__ENV.DATA)).users.filter((user) => !ONLY || user.requests.some((r) => r.kind === ONLY)),
);
const CORRECT = new Rate("search_correct");
const WRONG = new Counter("search_wrong");
const KINDS = ["found", "now", "empty", "quota", "invalid", "foreign"];

const thresholds = {
  "http_req_duration{name:search}": ["p(95)<300"],
  "http_reqs{name:search}": ["count>0"],
  search_correct: ["rate==1"],
};
for (const kind of KINDS) {
  // Reported per kind; the limit is the official one, so that a slow minority cannot hide in the total.
  thresholds[`http_req_duration{kind:${kind}}`] = ["p(95)<300"];
}

export const options = {
  scenarios: {
    warm_up: {
      executor: "constant-vus",
      vus: Number(__ENV.VUS || 50),
      duration: __ENV.WARM_UP || "60s",
      gracefulStop: "5s",
      env: { PHASE: "warm-up" },
    },
    search: {
      executor: "constant-vus",
      vus: Number(__ENV.VUS || 50),
      duration: __ENV.DURATION || "5m",
      startTime: __ENV.WARM_UP || "60s",
      env: { PHASE: "search" },
    },
  },
  thresholds,
  summaryTrendStats: ["count", "avg", "med", "p(95)", "p(99)", "max"],
};

// 404 and 422 are the right answer to some requests; correctness is judged by search_correct, not by the status class.
http.setResponseCallback(http.expectedStatuses(200, 404, 422));

function pick(user, share) {
  let kind = "found";
  if (ONLY) kind = ONLY;
  else if (share < 0.05) kind = "invalid";
  else if (share < 0.1) kind = "foreign";
  else if (share < 0.2) kind = "empty";
  else if (share < 0.35) kind = "now";
  else if (share < 0.45) kind = "quota";
  const pool = user.requests.filter((r) => r.kind === kind);
  const usable = pool.length ? pool : user.requests.filter((r) => r.kind === "found");
  return usable[Math.floor(Math.random() * usable.length)];
}

function isCorrect(response, request) {
  if (request.kind === "invalid") return validProblem(response, 422, request.expected.code);
  if (request.kind === "foreign") return validProblem(response, 404, "HUB_NOT_FOUND");
  if (!validSearch(response, request)) return false;
  // "now" moves with the clock, so only its structure is compared.
  if (request.kind === "now") return true;
  if (JSON.stringify(listed(response).sort()) !== JSON.stringify(request.expected.vehicles)) return false;
  if (request.kind !== "empty") return true;
  const alternatives = alternativesOf(response);
  // null: the 150 ms budget for alternatives ran out, which the contract allows; a wrong start is never allowed.
  return (
    alternatives.nextFreeStart === null ||
    Date.parse(alternatives.nextFreeStart.start) === Date.parse(request.expected.nextFreeStart)
  );
}

const CUT = new Rate("alternatives_missing");

export default function () {
  const user = users[(exec.vu.idInTest - 1) % users.length];
  const request = pick(user, Math.random());
  const query = ["hubId", "type", "start", "durationMinutes"]
    .map((name) => `${name}=${encodeURIComponent(request[name])}`)
    .join("&");
  const measured = __ENV.PHASE === "search";
  const response = http.get(`${BASE}/api/v1/availability?${query}`, {
    headers: { Authorization: `Bearer ${user.token}` },
    tags: measured ? { name: "search", kind: request.kind } : { name: "warm-up" },
  });
  const correct = isCorrect(response, request);
  if (!correct) {
    WRONG.add(1, { kind: request.kind, status: String(response.status) });
    if (Math.random() < 0.05)
      console.error(`${request.kind} ${response.status} ${String(response.body).slice(0, 300)}`);
  }
  if (request.kind === "empty" && response.status === 200 && measured) {
    CUT.add(alternativesOf(response) === null || alternativesOf(response).nextFreeStart === null);
  }
  CORRECT.add(correct);
  check(response, { "search answered correctly": () => correct });
  if (THINK > 0) sleep(THINK * (0.5 + Math.random()));
}
