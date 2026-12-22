import { describe, expect, it } from "vitest";
import { pageOf } from "./paging";

const ids = Array.from({ length: 53 }, (_, i) => `bike-${String(i + 1).padStart(3, "0")}`);
const key = (s: string) => s;

describe("pageOf (WW-302 list paging)", () => {
  it("slices 25 rows per page and counts the pages", () => {
    const first = pageOf(ids, key, "", 0);
    expect(first.rows).toHaveLength(25);
    expect(first.rows[0]).toBe("bike-001");
    expect(first.pages).toBe(3);
    expect(pageOf(ids, key, "", 2).rows).toEqual(["bike-051", "bike-052", "bike-053"]);
  });

  it("filters case-insensitively before paging", () => {
    const view = pageOf(ids, key, "  BIKE-05 ", 0);
    expect(view.rows).toEqual(["bike-050", "bike-051", "bike-052", "bike-053"]);
    expect(view.matching).toBe(4);
    expect(view.pages).toBe(1);
  });

  it("clamps a page that no longer exists to the last one, and an empty list to one page", () => {
    expect(pageOf(ids, key, "", 9).page).toBe(2);
    expect(pageOf([], key, "", 3)).toEqual({ rows: [], matching: 0, page: 0, pages: 1 });
  });
});
