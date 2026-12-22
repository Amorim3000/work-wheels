import { describe, expect, it } from "vitest";
import { ApiError } from "../api";
import { bookingAlternatives, formatBookingError } from "./Bookings";
// REQ_WW-30 (story association for traceability-matrix.py; criterion-level proof is the Gherkin @AC)

describe("formatBookingError", () => {
  it("maps booking refusal codes to clear messages", () => {
    expect(formatBookingError(new ApiError(409, "QUOTA_EXCEEDED"))).toContain("quota");
    expect(formatBookingError(new ApiError(409, "OVERLAP"))).toContain("overlap");
    expect(formatBookingError(new ApiError(409, "VEHICLE_UNAVAILABLE"))).toContain("eligible");
    expect(formatBookingError(new ApiError(422, "MAX_DURATION"))).toContain("maximum");
    expect(formatBookingError(new ApiError(503, "BOOKING_BUSY"))).toContain("busy");
  });
});

describe("bookingAlternatives", () => {
  it("reads the next free start and other hubs from the refusal problem", () => {
    const error = new ApiError(409, "OVERLAP", [], {
      alternatives: {
        nextFreeStart: { start: "2026-12-15T15:10:00Z", end: "2026-12-15T16:10:00Z", vehicleCount: 1 },
        otherHubs: [{ hubId: "hub-2", name: "Main Building", distanceMeters: 850, vehicleCount: 2 }],
      },
    });

    expect(bookingAlternatives(error)).toEqual({
      nextFreeStart: { start: "2026-12-15T15:10:00Z", end: "2026-12-15T16:10:00Z", vehicleCount: 1 },
      otherHubs: [{ hubId: "hub-2", name: "Main Building", distanceMeters: 850, vehicleCount: 2 }],
    });
  });

  it("returns null for a problem without usable alternatives", () => {
    expect(bookingAlternatives(new ApiError(409, "QUOTA_EXCEEDED"))).toBeNull();
    expect(bookingAlternatives(new ApiError(409, "OVERLAP", [], { alternatives: {} }))).toBeNull();
  });
});
