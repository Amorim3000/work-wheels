import { describe, expect, it, vi } from "vitest";
import {
  defaultScheduled,
  fromInstant,
  fromIsoDay,
  msUntilNextBoundary,
  parseDate,
  parseTime,
  startWindow,
  toApiStart,
  toIsoDay,
} from "./bookingTime";

describe("dd/mm/yyyy and hh:mm", () => {
  it("accepts real days only", () => {
    expect(parseDate("22/12/2026")).toEqual({ y: 2026, m: 12, d: 22 });
    expect(parseDate("1/2/2027")).toEqual({ y: 2027, m: 2, d: 1 });
    expect(parseDate("31/02/2027")).toBeNull();
    expect(parseDate("2026-12-22")).toBeNull();
    expect(parseDate("12/22/2026")).toBeNull();
  });

  it("accepts a 24-hour clock", () => {
    expect(parseTime("09:05")).toEqual({ h: 9, min: 5 });
    expect(parseTime("23:59")).toEqual({ h: 23, min: 59 });
    expect(parseTime("24:00")).toBeNull();
    expect(parseTime("9.05")).toBeNull();
  });

  // A phone's numeric keypad may have no ":" or "/" (iOS), so the digits alone are enough.
  it("accepts the digits alone, as typed on a numeric keypad", () => {
    expect(parseTime("1430")).toEqual({ h: 14, min: 30 });
    expect(parseTime("905")).toEqual({ h: 9, min: 5 });
    expect(parseTime("2460")).toBeNull();
    expect(parseDate("16022027")).toEqual({ y: 2027, m: 2, d: 16 });
    expect(parseDate("31022027")).toBeNull();
    expect(parseDate("1622027")).toBeNull();
  });

  it("refuses a local time that the clock skips (spring forward), instead of shifting it", () => {
    vi.stubEnv("TZ", "Europe/Lisbon");
    try {
      expect(toApiStart("28/03/2027", "01:30")).toBeNull();
      expect(toApiStart("28/03/2027", "02:30")).toBe("2027-03-28T01:30:00.000Z");
    } finally {
      vi.unstubAllEnvs();
    }
  });

  it("sends the local date and time as the same instant in UTC", () => {
    const sent = toApiStart("22/12/2026", "14:30")!;
    expect(sent).toMatch(/Z$/);
    expect(new Date(sent).getTime()).toBe(new Date(2026, 11, 22, 14, 30).getTime());
    expect(toApiStart("31/02/2027", "14:30")).toBeNull();
    expect(toApiStart("22/12/2026", "")).toBeNull();
  });

  it("shows an instant back in the form's format, round trip", () => {
    const iso = new Date(2026, 0, 5, 7, 45).toISOString();
    expect(fromInstant(iso)).toEqual({ date: "05/01/2026", time: "07:45" });
    const { date, time } = fromInstant(iso);
    expect(toApiStart(date, time)).toBe(iso);
  });

  it("converts to and from the native calendar's value", () => {
    expect(toIsoDay("05/01/2026")).toBe("2026-01-05");
    expect(toIsoDay("nope")).toBe("");
    expect(fromIsoDay("2026-01-05")).toBe("05/01/2026");
    expect(fromIsoDay("")).toBe("");
  });

  it("proposes the next quarter hour at least 15 minutes ahead", () => {
    const now = new Date(2026, 11, 22, 14, 1).getTime();
    expect(defaultScheduled(now)).toEqual({ date: "22/12/2026", time: "14:30" });
    expect(defaultScheduled(new Date(2026, 11, 22, 14, 0).getTime())).toEqual({ date: "22/12/2026", time: "14:15" });
  });
});

describe("start window (BR21)", () => {
  const b = { start: "2026-12-22T10:00:00Z", noShowDeadline: "2026-12-22T10:15:00Z" };
  const t = (iso: string) => Date.parse(iso);

  it("opens at the start, inclusive, and closes at the server's deadline, exclusive", () => {
    expect(startWindow(b, t("2026-12-22T09:59:59Z"))).toBe("not-open");
    expect(startWindow(b, t("2026-12-22T10:00:00Z"))).toBe("open");
    expect(startWindow(b, t("2026-12-22T10:14:59Z"))).toBe("open");
    expect(startWindow(b, t("2026-12-22T10:15:00Z"))).toBe("closed");
  });

  it("uses the deadline it is given, not a fixed 15 minutes", () => {
    const short = { start: b.start, noShowDeadline: "2026-12-22T10:05:00Z" };
    expect(startWindow(short, t("2026-12-22T10:06:00Z"))).toBe("closed");
    const long = { start: b.start, noShowDeadline: "2026-12-22T10:30:00Z" };
    expect(startWindow(long, t("2026-12-22T10:20:00Z"))).toBe("open");
  });

  it("without a deadline leaves the close to the server", () => {
    expect(startWindow({ start: b.start }, t("2026-12-23T10:00:00Z"))).toBe("open");
  });

  it("wakes at the next opening or closing", () => {
    expect(msUntilNextBoundary([b], t("2026-12-22T09:59:00Z"))).toBe(60_000);
    expect(msUntilNextBoundary([b], t("2026-12-22T10:10:00Z"))).toBe(5 * 60_000);
    expect(msUntilNextBoundary([b], t("2026-12-22T10:20:00Z"))).toBeNull();
    expect(msUntilNextBoundary([], 0)).toBeNull();
  });
});
