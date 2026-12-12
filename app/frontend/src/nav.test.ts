import { describe, expect, it } from "vitest";
import { within } from "./nav";

describe("within (area and sub-page matching)", () => {
  it.each([
    ["/app/fleet", true],
    ["/app/fleet/vehicles", true],
    ["/app/fleet/a/b", true],
    ["/app/fleetx", false], // a prefix is not enough
    ["/app/flee", false],
    ["/app/client", false],
  ])("%s within /app/fleet -> %s", (path, expected) => {
    expect(within(path, "/app/fleet")).toBe(expected);
  });
});
