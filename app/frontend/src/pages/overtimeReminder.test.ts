import { describe, expect, it } from "vitest";
import {
  NO_REMINDER,
  OVERTIME_REMINDER_INTERVAL_MS,
  type ReminderState,
  type ReminderTrip,
  dismiss,
  loadReminderState,
  msUntilNextReminder,
  observeTrip,
  overtimeMinutes,
  saveReminderState,
  visibleReminder,
} from "./overtimeReminder";
// REQ_WW-118 (story association for traceability-matrix.py; criterion-level proof is the Gherkin @AC)

const RETURN_BY = "2026-12-17T10:10:00.000Z";
const plus = (minutes: number) => new Date(Date.parse(RETURN_BY) + minutes * 60_000).toISOString();

const trip = (id: string, overtimeAt?: string): ReminderTrip => ({
  id,
  warnings: [
    { code: "RETURN_BY", at: "2026-12-17T10:00:00.000Z", returnBy: RETURN_BY },
    ...(overtimeAt ? [{ code: "OVERTIME_RUNNING", at: overtimeAt, returnBy: RETURN_BY }] : []),
  ],
});

/** Feeds a sequence of server reads (and dismissals) and returns what the employee sees each time. */
function replay(steps: (ReminderTrip | null | "dismiss")[], start: ReminderState = NO_REMINDER) {
  let state = start;
  const seen: (string | null)[] = [];
  for (const step of steps) {
    state = step === "dismiss" ? dismiss(state) : observeTrip(state, step);
    seen.push(visibleReminder(state));
  }
  return { state, seen };
}

describe("overtime reminders (Q88-9: every 15 minutes, in the app only)", () => {
  it("show nothing before overtime, then the first reminder when overtime starts", () => {
    expect(replay([trip("t1"), trip("t1", RETURN_BY)]).seen).toEqual([null, RETURN_BY]);
  });

  it("show each reminder once: 30-second re-reads with the same reminder do not repeat a dismissed one", () => {
    const { seen } = replay([trip("t1", RETURN_BY), "dismiss", trip("t1", RETURN_BY), trip("t1", RETURN_BY)]);
    expect(seen).toEqual([RETURN_BY, null, null, null]);
  });

  it("come back for the next 15-minute reminder after a dismissal", () => {
    const { seen } = replay([trip("t1", RETURN_BY), "dismiss", trip("t1", plus(15)), "dismiss", trip("t1", plus(30))]);
    expect(seen).toEqual([RETURN_BY, null, plus(15), null, plus(30)]);
  });

  it("keep an undismissed reminder on screen and replace it with the newer one", () => {
    expect(replay([trip("t1", RETURN_BY), trip("t1", plus(15))]).seen).toEqual([RETURN_BY, plus(15)]);
  });

  it("ignore a read that arrives late with an older reminder", () => {
    const { seen, state } = replay([trip("t1", plus(15)), trip("t1", RETURN_BY)]);
    expect(seen).toEqual([plus(15), plus(15)]);
    expect(state.current).toBe(plus(15));
  });

  it("do not resurrect a dismissed reminder from a late, older read", () => {
    const { seen } = replay([trip("t1", plus(15)), "dismiss", trip("t1", RETURN_BY)]);
    expect(seen).toEqual([plus(15), null, null]);
  });

  it("are cleared when the trip ends, so the next trip starts afresh", () => {
    const { seen, state } = replay([trip("t1", plus(15)), "dismiss", null, trip("t2", plus(15))]);
    expect(seen).toEqual([plus(15), null, null, plus(15)]);
    expect(state).toEqual({ tripId: "t2", current: plus(15), dismissed: null });
  });

  it("are reset for another trip without carrying the previous dismissal", () => {
    const { seen } = replay([trip("t1", RETURN_BY), "dismiss", trip("t2", RETURN_BY)]);
    expect(seen).toEqual([RETURN_BY, null, RETURN_BY]);
  });

  it("are forgotten when overtime stops for the same trip", () => {
    const { state, seen } = replay([trip("t1", RETURN_BY), "dismiss", trip("t1")]);
    expect(seen).toEqual([RETURN_BY, null, null]);
    expect(state).toEqual({ tripId: "t1", current: null, dismissed: null });
  });

  it("leave the state untouched when dismissing with nothing to dismiss", () => {
    expect(dismiss(NO_REMINDER)).toBe(NO_REMINDER);
  });
});

describe("the re-read scheduled for the next reminder", () => {
  it("fires one second after the next 15-minute mark", () => {
    const now = Date.parse(RETURN_BY) + 60_000;
    expect(msUntilNextReminder(RETURN_BY, now)).toBe(OVERTIME_REMINDER_INTERVAL_MS - 60_000 + 1_000);
  });

  it("never fires sooner than one second, even when the mark already passed", () => {
    expect(msUntilNextReminder(RETURN_BY, Date.parse(plus(40)))).toBe(1_000);
  });
});

describe("the minutes of overtime in the reminder text", () => {
  it.each([
    [RETURN_BY, 0],
    [plus(15), 15],
    [plus(45), 45],
  ])("at %s are %i", (at, minutes) => {
    expect(overtimeMinutes(at, RETURN_BY)).toBe(minutes);
  });

  it("are zero without a return-by time", () => {
    expect(overtimeMinutes(plus(15), null)).toBe(0);
  });
});

describe("the dismissal kept across a page reload", () => {
  const memory = () => {
    const items = new Map<string, string>();
    return {
      getItem: (k: string) => items.get(k) ?? null,
      setItem: (k: string, v: string) => void items.set(k, v),
      removeItem: (k: string) => void items.delete(k),
      size: () => items.size,
    };
  };

  it("does not show the same reminder again after a reload, but shows the next one", () => {
    const storage = memory();
    const { state } = replay([trip("t1", plus(15)), "dismiss"]);
    saveReminderState(storage, state);

    const reloaded = loadReminderState(storage);
    expect(replay([trip("t1", plus(15)), trip("t1", plus(30))], reloaded).seen).toEqual([null, plus(30)]);
  });

  it("does not hide a reminder of another trip", () => {
    const storage = memory();
    saveReminderState(storage, replay([trip("t1", plus(15)), "dismiss"]).state);
    expect(replay([trip("t2", plus(15))], loadReminderState(storage)).seen).toEqual([plus(15)]);
  });

  it("is removed when no trip is active", () => {
    const storage = memory();
    saveReminderState(storage, replay([trip("t1", RETURN_BY), "dismiss"]).state);
    saveReminderState(storage, observeTrip(loadReminderState(storage), null));
    expect(storage.size()).toBe(0);
  });

  it.each([["not json"], ['{"tripId":1}'], ['{"tripId":"t1"}']])("ignores unreadable stored value %s", (raw) => {
    expect(loadReminderState({ getItem: () => raw })).toEqual(NO_REMINDER);
  });

  it("survives unavailable storage", () => {
    const broken = {
      getItem: () => {
        throw new Error("denied");
      },
      setItem: () => {
        throw new Error("quota");
      },
      removeItem: () => undefined,
    };
    expect(loadReminderState(broken)).toEqual(NO_REMINDER);
    expect(() => saveReminderState(broken, { tripId: "t1", current: RETURN_BY, dismissed: RETURN_BY })).not.toThrow();
    expect(loadReminderState(undefined)).toEqual(NO_REMINDER);
  });
});
