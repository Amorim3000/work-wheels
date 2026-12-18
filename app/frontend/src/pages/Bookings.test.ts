import { describe, expect, it } from "vitest";
import { ApiError } from "../api";
import { formatBookingError } from "./Bookings";

describe("formatBookingError", () => {
  it("maps booking refusal codes to clear messages", () => {
    expect(formatBookingError(new ApiError(409, "QUOTA_EXCEEDED"))).toContain("quota");
    expect(formatBookingError(new ApiError(409, "OVERLAP"))).toContain("overlap");
    expect(formatBookingError(new ApiError(409, "VEHICLE_UNAVAILABLE"))).toContain("eligible");
    expect(formatBookingError(new ApiError(422, "MAX_DURATION"))).toContain("maximum");
    expect(formatBookingError(new ApiError(503, "BOOKING_BUSY"))).toContain("busy");
  });
});
