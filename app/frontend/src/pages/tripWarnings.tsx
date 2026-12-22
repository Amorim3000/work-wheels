import { useCallback, useEffect, useState } from "react";
import { api } from "../api";
import {
  dismiss,
  loadReminderState,
  msUntilNextReminder,
  observeTrip,
  overtimeMinutes,
  saveReminderState,
  visibleReminder,
} from "./overtimeReminder";

interface TripWarning {
  code: string;
  at: string;
  returnBy: string | null;
}
export interface Trip {
  id: string;
  bookingId: string;
  status: string;
  vehicleIdentifier: string;
  plannedEnd: string;
  returnBy: string | null;
  warnings: TripWarning[];
}
/** How often an open page reads the active trip again. */
export const TRIP_REFRESH_MS = 30_000;

const sessionStore = () => (typeof window === "undefined" ? undefined : window.sessionStorage);

export const localTime = (instant: string) =>
  new Intl.DateTimeFormat(undefined, { hour: "2-digit", minute: "2-digit", hourCycle: "h23" }).format(
    new Date(instant),
  );

/** The active trip and its overtime reminder, read again while the page is open. The caller does the first read. */
export function useActiveTrip() {
  const [trip, setTrip] = useState<Trip | null>(null);
  const [state, setReminder] = useState(() => loadReminderState(sessionStore()));

  /** Every server read of the active trip goes through here, so reminders follow the same data. */
  const applyTrip = useCallback((next: Trip | null) => {
    setTrip(next);
    setReminder((state) => observeTrip(state, next));
  }, []);

  const refreshTrip = useCallback(() => {
    void api<Trip | null>("/api/v1/trips/active")
      .then(applyTrip)
      .catch(() => undefined);
  }, [applyTrip]);

  useEffect(() => {
    const timer = window.setInterval(refreshTrip, TRIP_REFRESH_MS);
    return () => window.clearInterval(timer);
  }, [refreshTrip]);

  // Re-read when the next 15-minute reminder is due rather than up to 30 seconds later.
  useEffect(() => {
    if (state.current === null) return;
    const timer = window.setTimeout(refreshTrip, msUntilNextReminder(state.current, Date.now()));
    return () => window.clearTimeout(timer);
  }, [state.current, refreshTrip]);

  useEffect(() => saveReminderState(sessionStore(), state), [state]);

  return {
    trip,
    applyTrip,
    refreshTrip,
    reminder: trip ? visibleReminder(state) : null,
    dismissReminder: () => setReminder(dismiss),
  };
}

/** The overtime reminder in force, if any, and the trip's warnings. */
export function TripWarnings({
  trip,
  reminder,
  onDismiss,
}: {
  trip: Trip;
  reminder: string | null;
  onDismiss: () => void;
}) {
  return (
    <>
      {reminder && (
        <div className="trip-warning overtime-reminder" role="alert">
          <p>
            {overtimeMinutes(reminder, trip.returnBy) === 0
              ? `Overtime has started: your return was due at ${trip.returnBy ? localTime(trip.returnBy) : localTime(trip.plannedEnd)}.`
              : `Overtime reminder: your return was due at ${trip.returnBy ? localTime(trip.returnBy) : localTime(trip.plannedEnd)}, ${overtimeMinutes(reminder, trip.returnBy)} minutes ago.`}{" "}
            Please return the vehicle as soon as possible.
          </p>
          <button type="button" className="secondary small" onClick={onDismiss}>
            Dismiss reminder
          </button>
        </div>
      )}
      {trip.warnings.map((warning) => (
        <p key={warning.code} className="trip-warning" role="status" aria-live="polite">
          {warning.code === "END_APPROACHING"
            ? `Your trip ends soon, at ${localTime(trip.plannedEnd)}.`
            : warning.code === "RETURN_BY"
              ? `Return by ${warning.returnBy ? localTime(warning.returnBy) : localTime(trip.plannedEnd)}.`
              : "Your return is overdue. Please return the vehicle now."}
        </p>
      ))}
    </>
  );
}

/**
 * The same warnings on the employee's other pages: overtime reminders are in-app, not tied to the Trips page (BR13, PO
 * decision Q88-9). `reminderOnly` is for the Overview, whose own panel already shows the trip's latest warning.
 */
export function TripNotices({ reminderOnly = false }: { reminderOnly?: boolean }) {
  const { trip, refreshTrip, reminder, dismissReminder } = useActiveTrip();
  useEffect(refreshTrip, [refreshTrip]);
  if (!trip) return null;
  return (
    <TripWarnings
      trip={reminderOnly ? { ...trip, warnings: [] } : trip}
      reminder={reminder}
      onDismiss={dismissReminder}
    />
  );
}
