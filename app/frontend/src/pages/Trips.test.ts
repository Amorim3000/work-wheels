import { describe, expect, it } from "vitest";
import { ApiError } from "../api";
import { outcomeUnknown } from "./Trips";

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

  it.each([
    ["PAYMENT_REFUSED", 409],
    ["VEHICLE_UNAVAILABLE", 409],
    ["MAX_DURATION", 422],
  ])("is replaced after the definitive refusal %s", (code, status) => {
    expect(outcomeUnknown(refused(status, code))).toBe(false);
  });
});
