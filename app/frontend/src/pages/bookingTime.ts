/** Date and time as the employee types them (dd/mm/yyyy, hh:mm, local time) and as the API takes them (ISO-8601). */

const pad = (n: number) => String(n).padStart(2, "0");

/** A real calendar day from "dd/mm/yyyy", or "ddmmyyyy" from a keypad without "/" (31/02 is refused), or null. */
export function parseDate(text: string): { y: number; m: number; d: number } | null {
  const match = /^(\d{1,2})\/(\d{1,2})\/(\d{4})$/.exec(text.trim()) ?? /^(\d{2})(\d{2})(\d{4})$/.exec(text.trim());
  if (!match) return null;
  const [d, m, y] = [Number(match[1]), Number(match[2]), Number(match[3])];
  const probe = new Date(y, m - 1, d);
  return probe.getFullYear() === y && probe.getMonth() === m - 1 && probe.getDate() === d ? { y, m, d } : null;
}

/** "hh:mm" on a 24-hour clock, or "hhmm" from a keypad without ":", or null. */
export function parseTime(text: string): { h: number; min: number } | null {
  const match = /^([01]?\d|2[0-3]):?([0-5]\d)$/.exec(text.trim());
  return match ? { h: Number(match[1]), min: Number(match[2]) } : null;
}

/** The local date and time as the instant the API expects (UTC), or null when either is not valid. */
export function toApiStart(date: string, time: string): string | null {
  const day = parseDate(date);
  const clock = parseTime(time);
  if (!day || !clock) return null;
  const at = new Date(day.y, day.m - 1, day.d, clock.h, clock.min);
  // A time the clock skips (spring forward) would silently move an hour later: refuse it instead.
  if (at.getHours() !== clock.h || at.getMinutes() !== clock.min) return null;
  return at.toISOString();
}

/** An instant as the form shows it, in local time. */
export function fromInstant(iso: string): { date: string; time: string } {
  const at = new Date(iso);
  return {
    date: `${pad(at.getDate())}/${pad(at.getMonth() + 1)}/${at.getFullYear()}`,
    time: `${pad(at.getHours())}:${pad(at.getMinutes())}`,
  };
}

/** "yyyy-mm-dd" of a dd/mm/yyyy date, for the native calendar; "" when the text is not a date. */
export function toIsoDay(date: string): string {
  const day = parseDate(date);
  return day ? `${day.y}-${pad(day.m)}-${pad(day.d)}` : "";
}

/** dd/mm/yyyy of the native calendar's "yyyy-mm-dd". */
export function fromIsoDay(value: string): string {
  const [y, m, d] = value.split("-");
  return y && m && d ? `${d}/${m}/${y}` : "";
}

/** The default scheduled start: the next quarter hour at least 15 minutes from now, in local time. */
export function defaultScheduled(nowMs: number): { date: string; time: string } {
  const quarter = 15 * 60_000;
  return fromInstant(new Date(Math.ceil((nowMs + quarter) / quarter) * quarter).toISOString());
}

/** "22/12/2026, 20:03" in local time. */
export function dayTime(iso: string): string {
  const { date, time } = fromInstant(iso);
  return `${date}, ${time}`;
}

export type StartWindow = "not-open" | "open" | "closed";

/**
 * Where a booking stands against its start window (BR21): from the start (inclusive) to the no-show deadline the server
 * sent (exclusive). Without a deadline the window never closes here: the server still refuses a late start.
 */
export function startWindow(b: { start: string; noShowDeadline?: string | null }, nowMs: number): StartWindow {
  if (nowMs < Date.parse(b.start)) return "not-open";
  return b.noShowDeadline && nowMs >= Date.parse(b.noShowDeadline) ? "closed" : "open";
}

/** Milliseconds until the next window of these bookings opens or closes, or null when none will. */
export function msUntilNextBoundary(
  bookings: { start: string; noShowDeadline?: string | null }[],
  nowMs: number,
): number | null {
  const next = bookings
    .flatMap((b) => [Date.parse(b.start), b.noShowDeadline ? Date.parse(b.noShowDeadline) : NaN])
    .filter((t) => t > nowMs)
    .sort((a, b) => a - b)[0];
  return next === undefined ? null : next - nowMs;
}
