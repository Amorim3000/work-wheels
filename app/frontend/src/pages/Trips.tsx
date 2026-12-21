import { useCallback, useEffect, useRef, useState } from "react";
import { ApiError, api } from "../api";
import {
  dismiss,
  loadReminderState,
  msUntilNextReminder,
  observeTrip,
  overtimeMinutes,
  saveReminderState,
  visibleReminder,
} from "./overtimeReminder";

interface Hub {
  id: string;
  name: string;
}
interface Booking {
  id: string;
  status: string;
  start: string;
  end: string;
  hubId: string;
  vehicle: { identifier: string };
}
interface TripWarning {
  code: string;
  at: string;
  returnBy: string | null;
}
interface Trip {
  id: string;
  bookingId: string;
  status: string;
  vehicleIdentifier: string;
  plannedEnd: string;
  returnBy: string | null;
  warnings: TripWarning[];
}
interface Alternative {
  hubId: string;
  name: string;
  freePlaces: number;
  distanceMeters: number;
}

const sessionStore = () => (typeof window === "undefined" ? undefined : window.sessionStorage);

const localTime = (instant: string) =>
  new Intl.DateTimeFormat(undefined, { hour: "2-digit", minute: "2-digit" }).format(new Date(instant));

export function Trips() {
  const [hubs, setHubs] = useState<Hub[]>([]);
  const [bookings, setBookings] = useState<Booking[]>([]);
  const [trip, setTrip] = useState<Trip | null>(null);
  const [hubId, setHubId] = useState("");
  const [alternatives, setAlternatives] = useState<Alternative[]>([]);
  const [confirmingEnd, setConfirmingEnd] = useState(false);
  const [message, setMessage] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  const [reminder, setReminder] = useState(() => loadReminderState(sessionStore()));
  // One key per request the employee means: repeating it resumes the same booking and deposit.
  const immediateKey = useRef<string | null>(null);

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

  const load = useCallback(async () => {
    try {
      const [hubRows, bookingRows, active] = await Promise.all([
        api<Hub[]>("/api/v1/hubs"),
        api<{ items: Booking[] }>("/api/v1/bookings"),
        api<Trip | null>("/api/v1/trips/active"),
      ]);
      setHubs(hubRows);
      setBookings(bookingRows.items.filter((b) => b.status === "CONFIRMED"));
      applyTrip(active);
      if (hubRows.length && !hubId) setHubId(hubRows[0].id);
    } catch {
      setError("Could not load trips and hubs.");
    }
  }, [hubId, applyTrip]);

  useEffect(() => {
    void load();
  }, [load]);

  useEffect(() => {
    const timer = window.setInterval(refreshTrip, 30_000);
    return () => window.clearInterval(timer);
  }, [refreshTrip]);

  // Re-read when the next 15-minute reminder is due rather than up to 30 seconds later.
  useEffect(() => {
    if (reminder.current === null) return;
    const timer = window.setTimeout(refreshTrip, msUntilNextReminder(reminder.current, Date.now()));
    return () => window.clearTimeout(timer);
  }, [reminder.current, refreshTrip]);

  useEffect(() => saveReminderState(sessionStore(), reminder), [reminder]);

  async function start(bookingId: string) {
    setBusy(true);
    setError(null);
    setMessage(null);
    try {
      const started = await api<Trip>(`/api/v1/bookings/${bookingId}/trip`, { method: "POST" });
      applyTrip(started);
    } catch (e) {
      setError(e instanceof ApiError ? startMessage(e.code) : "Could not start the trip.");
    } finally {
      setBusy(false);
    }
  }

  async function immediate(e: React.FormEvent<HTMLFormElement>) {
    e.preventDefault();
    if (!hubId) return;
    const form = new FormData(e.currentTarget);
    setBusy(true);
    setError(null);
    setMessage(null);
    try {
      const result = await api<Trip>("/api/v1/trips", {
        method: "POST",
        headers: { "Idempotency-Key": (immediateKey.current ??= crypto.randomUUID()) },
        body: { hubId, type: form.get("type"), durationMinutes: Number(form.get("duration")) },
      });
      immediateKey.current = null;
      applyTrip(result);
    } catch (err) {
      if (!keepImmediateKey(err)) immediateKey.current = null;
      setError(err instanceof ApiError ? startMessage(err.code) : "Could not start immediate use.");
    } finally {
      setBusy(false);
    }
  }

  async function end() {
    if (!trip || !hubId) return;
    setBusy(true);
    setError(null);
    setAlternatives([]);
    setMessage(null);
    try {
      await api<Trip>(`/api/v1/trips/${trip.id}/end`, { method: "POST", body: { hubId } });
      setConfirmingEnd(false);
      applyTrip(null);
      setMessage("Trip completed. Your deposit release is being processed.");
      await load();
    } catch (e) {
      setConfirmingEnd(false);
      if (e instanceof ApiError && e.code === "HUB_FULL") {
        const options = e.problem.alternatives;
        setAlternatives(Array.isArray(options) ? (options as Alternative[]) : []);
        setError(
          `This hub is full. Return by ${typeof e.problem.returnBy === "string" ? localTime(e.problem.returnBy) : "as soon as possible"}.`,
        );
      } else setError(e instanceof ApiError ? endMessage(e.code) : "Could not end the trip.");
    } finally {
      setBusy(false);
    }
  }

  const shownReminder = trip ? visibleReminder(reminder) : null;

  return (
    <section className="panel" aria-label="Trips">
      <h2>Trips</h2>
      {message && (
        <p className="ok" role="status">
          {message}
        </p>
      )}
      {error && (
        <p className="error" role="alert">
          {error}
        </p>
      )}
      {trip ? (
        <div className="stack">
          <h3>Trip in progress</h3>
          <p>
            Vehicle {trip.vehicleIdentifier}. Planned end {localTime(trip.plannedEnd)}.
          </p>
          {shownReminder && (
            <div className="trip-warning overtime-reminder" role="alert">
              <p>
                {overtimeMinutes(shownReminder, trip.returnBy) === 0
                  ? `Overtime has started: your return was due at ${trip.returnBy ? localTime(trip.returnBy) : localTime(trip.plannedEnd)}.`
                  : `Overtime reminder: your return was due at ${trip.returnBy ? localTime(trip.returnBy) : localTime(trip.plannedEnd)}, ${overtimeMinutes(shownReminder, trip.returnBy)} minutes ago.`}{" "}
                Please return the vehicle as soon as possible.
              </p>
              <button type="button" className="secondary" onClick={() => setReminder(dismiss)}>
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
          <label>
            Return hub
            <select value={hubId} onChange={(e) => setHubId(e.target.value)}>
              {hubs.map((hub) => (
                <option value={hub.id} key={hub.id}>
                  {hub.name}
                </option>
              ))}
            </select>
          </label>
          <button type="button" onClick={() => setConfirmingEnd(true)} disabled={busy || !hubId}>
            {busy ? "Ending…" : "End trip"}
          </button>
          {confirmingEnd && (
            <div
              role="alertdialog"
              aria-modal="true"
              aria-labelledby="end-trip-title"
              aria-describedby="end-trip-description"
            >
              <h3 id="end-trip-title">End trip</h3>
              <p id="end-trip-description">
                Return vehicle {trip.vehicleIdentifier} to{" "}
                {hubs.find((hub) => hub.id === hubId)?.name ?? "the selected hub"}?
              </p>
              <button type="button" onClick={() => void end()} disabled={busy}>
                {busy ? "Ending…" : "Confirm return"}
              </button>
              <button type="button" autoFocus onClick={() => setConfirmingEnd(false)} disabled={busy}>
                Cancel
              </button>
            </div>
          )}
          {alternatives.length > 0 && (
            <div aria-label="Nearby hubs with space">
              <h3>Nearby hubs with space</h3>
              <ul>
                {alternatives.map((hub) => (
                  <li key={hub.hubId}>
                    <button className="secondary" type="button" onClick={() => setHubId(hub.hubId)}>
                      {hub.name} — {hub.freePlaces} places, {hub.distanceMeters} m
                    </button>
                  </li>
                ))}
              </ul>
            </div>
          )}
        </div>
      ) : (
        <>
          <h3>Start a booked trip</h3>
          {bookings.length === 0 ? (
            <p className="muted">No confirmed bookings are ready to start.</p>
          ) : (
            <ul>
              {bookings.map((booking) => (
                <li key={booking.id} className="trip-booking">
                  {booking.vehicle.identifier} at {localTime(booking.start)}
                  <button type="button" onClick={() => void start(booking.id)} disabled={busy}>
                    Start trip
                  </button>
                </li>
              ))}
            </ul>
          )}
          <h3>Use a vehicle now</h3>
          <form
            className="stack"
            onSubmit={(e) => void immediate(e)}
            onChange={() => {
              immediateKey.current = null;
            }}
          >
            <div className="field-row">
              <label>
                Hub
                <select value={hubId} onChange={(e) => setHubId(e.target.value)}>
                  {hubs.map((hub) => (
                    <option value={hub.id} key={hub.id}>
                      {hub.name}
                    </option>
                  ))}
                </select>
              </label>
              <label>
                Vehicle type
                <select name="type">
                  <option value="ELECTRIC_BIKE">Electric bike</option>
                  <option value="CARGO_BIKE">Cargo bike</option>
                </select>
              </label>
              <label>
                Duration in minutes
                <input name="duration" type="number" min="1" defaultValue="30" required />
              </label>
            </div>
            <button type="submit" disabled={busy || !hubId}>
              {busy ? "Starting…" : "Start immediate use"}
            </button>
          </form>
        </>
      )}
    </section>
  );
}

/** A refused payment keeps the booking, so the same immediate-use key must be reused for retry. */
export function keepImmediateKey(error: unknown) {
  return outcomeUnknown(error) || (error instanceof ApiError && error.code === "PAYMENT_REFUSED");
}

/** The server may have booked or charged: only a repeat with the same key is safe. */
export function outcomeUnknown(error: unknown) {
  return (
    !(error instanceof ApiError) || error.code === "PAYMENT_PENDING" || error.status === 429 || error.status >= 500
  );
}

function startMessage(code: string) {
  switch (code) {
    case "START_WINDOW_NOT_OPEN":
      return "Your booking is not open yet.";
    case "PAYMENT_REFUSED":
      return "The deposit was refused. You can retry before the no-show deadline.";
    case "PAYMENT_PENDING":
      return "Deposit status is still pending. Retry shortly.";
    case "VEHICLE_UNAVAILABLE":
      return "No eligible vehicle is available at this hub.";
    case "BOOKING_RELEASED":
      return "This booking has expired.";
    default:
      return `Trip start refused (${code}).`;
  }
}
function endMessage(code: string) {
  switch (code) {
    case "TRIP_NOT_ACTIVE":
      return "This trip is no longer active.";
    case "TRIP_COMPLETED_AT_OTHER_HUB":
      return "This trip was already completed at another hub.";
    case "HUB_NOT_FOUND":
      return "That hub is unavailable.";
    default:
      return `Trip end refused (${code}).`;
  }
}
