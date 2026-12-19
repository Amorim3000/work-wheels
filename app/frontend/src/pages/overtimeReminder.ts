/**
 * In-app overtime reminders (BR13, PO decision Q88-9 of 2026-12-17: every 15 minutes while overtime
 * runs, no push or e-mail in the MVP). The server decides each reminder: the `OVERTIME_RUNNING`
 * warning's `at` is the reminder in force, so this module only shows each one once.
 */
export const OVERTIME_REMINDER_INTERVAL_MS = 15 * 60_000;

export interface ReminderTrip {
  id: string;
  warnings: { code: string; at: string; returnBy: string | null }[];
}

export interface ReminderState {
  /** The trip the reminders belong to; another trip starts afresh. */
  tripId: string | null;
  /** The latest reminder the server reported for this trip. */
  current: string | null;
  /** The latest reminder the employee dismissed. */
  dismissed: string | null;
}

export const NO_REMINDER: ReminderState = { tripId: null, current: null, dismissed: null };

const time = (instant: string | null) => (instant === null ? Number.NaN : Date.parse(instant));

/** Folds a fresh read of the active trip into the reminder state. */
export function observeTrip(state: ReminderState, trip: ReminderTrip | null): ReminderState {
  if (trip === null) return NO_REMINDER;
  const overtime = trip.warnings.find((warning) => warning.code === "OVERTIME_RUNNING");
  if (trip.id !== state.tripId) return { tripId: trip.id, current: overtime?.at ?? null, dismissed: null };
  if (!overtime) {
    // Overtime no longer runs for this trip (for example a later return-by): forget its reminders.
    return state.current === null && state.dismissed === null ? state : { ...state, current: null, dismissed: null };
  }
  // Reads can arrive out of order: an older reminder never replaces a newer one.
  if (state.current !== null && !(time(overtime.at) > time(state.current))) return state;
  return { ...state, current: overtime.at };
}

/** The reminder to show now, or null when it was already dismissed or there is none. */
export function visibleReminder(state: ReminderState): string | null {
  if (state.current === null) return null;
  if (state.dismissed !== null && !(time(state.current) > time(state.dismissed))) return null;
  return state.current;
}

export function dismiss(state: ReminderState): ReminderState {
  return state.current === null ? state : { ...state, dismissed: state.current };
}

/** Milliseconds until the next reminder is due, so the page re-reads the trip right then. */
export function msUntilNextReminder(current: string, nowMs: number): number {
  return Math.max(1_000, time(current) + OVERTIME_REMINDER_INTERVAL_MS - nowMs + 1_000);
}

/** Whole minutes of overtime at the reminder, counted from the return-by time. */
export function overtimeMinutes(reminderAt: string, returnBy: string | null): number {
  if (returnBy === null) return 0;
  return Math.max(0, Math.round((time(reminderAt) - time(returnBy)) / 60_000));
}

const STORAGE_KEY = "workwheels.overtimeReminder";

/** The dismissal survives a reload of the page, so the same reminder is not shown twice. */
export function loadReminderState(storage: Pick<Storage, "getItem"> | undefined): ReminderState {
  try {
    const raw = storage?.getItem(STORAGE_KEY);
    if (!raw) return NO_REMINDER;
    const parsed = JSON.parse(raw) as Partial<ReminderState>;
    if (typeof parsed.tripId !== "string" || typeof parsed.dismissed !== "string") return NO_REMINDER;
    return { tripId: parsed.tripId, current: parsed.dismissed, dismissed: parsed.dismissed };
  } catch {
    return NO_REMINDER;
  }
}

export function saveReminderState(
  storage: Pick<Storage, "setItem" | "removeItem"> | undefined,
  state: ReminderState,
): void {
  try {
    if (state.tripId === null || state.dismissed === null) storage?.removeItem(STORAGE_KEY);
    else storage?.setItem(STORAGE_KEY, JSON.stringify({ tripId: state.tripId, dismissed: state.dismissed }));
  } catch {
    // Storage may be unavailable (private mode, quota): reminders still work for this page.
  }
}
