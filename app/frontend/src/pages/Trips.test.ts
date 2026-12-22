import { describe, expect, it } from "vitest";
import { ApiError } from "../api";
import { keepImmediateKey, outcomeUnknown } from "./Trips";
// REQ_WW-87 (story association for traceability-matrix.py; criterion-level proof is the Gherkin @AC)

const refused = (status: number, code: string) => new ApiError(status, code);

describe("the key of an immediate use", () => {
  it.each([
    ["a lost answer", new TypeError("Failed to fetch")],
    ["a pending deposit", refused(409, "PAYMENT_PENDING")],
    ["a busy server", refused(503, "BOOKING_BUSY")],
    ["too many requests", refused(429, "RATE_LIMITED")],
  ])("is kept after %s, so a repeat cannot book or charge twice", (_, error) => {
    expect(outcomeUnknown(error)).toBe(true);
  });

  it("keeps the key after a refused payment so a retry uses the same booking", () => {
    expect(keepImmediateKey(refused(409, "PAYMENT_REFUSED"))).toBe(true);
    expect(outcomeUnknown(refused(409, "PAYMENT_REFUSED"))).toBe(false);
  });

  it.each([
    ["VEHICLE_UNAVAILABLE", 409],
    ["MAX_DURATION", 422],
  ])("is replaced after the definitive refusal %s", (code, status) => {
    expect(outcomeUnknown(refused(status, code))).toBe(false);
  });
});
