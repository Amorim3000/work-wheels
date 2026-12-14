import { describe, expect, it } from "vitest";
import { ApiError } from "../api";
import { bookingAlternatives, emptyReasonText, fieldErrorsOf, formatBookingError, formatSearchError } from "./Bookings";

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

describe("search helpers", () => {
  it("maps every 422 field next to its input", () => {
    const error = new ApiError(422, "VALIDATION_FAILED", [
      { field: "hubId", message: "must be a UUID" },
      { field: "start", message: "must not be in the past" },
    ]);

    expect(fieldErrorsOf(error)).toEqual({
      hubId: "must be a UUID",
      start: "must not be in the past",
    });
    expect(formatSearchError(error)).toContain("highlighted");
  });

  it("explains the two empty-search reasons differently", () => {
    expect(emptyReasonText("QUOTA_EXCEEDED")).toContain("quota");
    expect(emptyReasonText("NO_VEHICLE_AVAILABLE")).toContain("No eligible vehicle");
  });

  it("keeps the route errors readable", () => {
    expect(formatSearchError(new ApiError(404, "HUB_NOT_FOUND"))).toContain("hub");
    expect(formatSearchError(new ApiError(422, "MAX_DURATION"))).toContain("maximum");
    expect(formatSearchError(new Error("network"))).toContain("retry");
  });
});
