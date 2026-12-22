import { useCallback, useEffect, useRef, useState } from "react";
import { ApiError, api } from "../api";
import { InfoTip } from "../InfoTip";
import { fromInstant, msUntilNextBoundary, startWindow } from "./bookingTime";
import { vehicleTypeLabel } from "./mobilityFormat";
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
  type?: string;
  vehicle: { identifier: string };
  warnings?: string[];
  /** End of the start window (BR21); older answers may lack it. */
  noShowDeadline?: string | null;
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
  new Intl.DateTimeFormat(undefined, { hour: "2-digit", minute: "2-digit", hourCycle: "h23" }).format(
    new Date(instant),
  );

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
  const [now, setNow] = useState(() => Date.now());
  // The booking whose start answered with an unknown outcome (e.g. PAYMENT_PENDING): its retry stays offered.
  const [pendingStart, setPendingStart] = useState<string | null>(null);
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
      setBookings(
        bookingRows.items
          .filter((b) => b.status === "CONFIRMED")
          .sort((a, b) => Date.parse(a.start) - Date.parse(b.start)),
      );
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

  // Start trip appears when a booking's window opens and goes when it closes, without a reload.
  useEffect(() => {
    const current = Date.now();
    // The bookings may arrive well after `now` was read: re-evaluate the windows from the real clock first.
    if (current - now > 1_000) {
      setNow(current);
      return;
    }
    const wait = msUntilNextBoundary(bookings, current);
    if (wait === null) return;
    const timer = window.setTimeout(() => setNow(Date.now()), Math.min(wait + 50, 2 ** 31 - 1));
    return () => window.clearTimeout(timer);
  }, [bookings, now]);

  async function start(bookingId: string) {
    setBusy(true);
    setError(null);
    setMessage(null);
    try {
      const started = await api<Trip>(`/api/v1/bookings/${bookingId}/trip`, { method: "POST" });
      setPendingStart(null);
      applyTrip(started);
    } catch (e) {
      // A start begun inside the window keeps its server grace (WW-87 Q-04), so its retry outlives the deadline.
      setPendingStart(outcomeUnknown(e) ? bookingId : null);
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
  const hubName = (id: string) => hubs.find((h) => h.id === id)?.name ?? "Unknown hub";

  return (
    <section className="trips" aria-label="Trips">
      {message && (
        <p className="callout ok" role="status">
          {message}
        </p>
      )}
      {error && (
        <p className="callout danger" role="alert">
          {error}
        </p>
      )}
      {trip ? (
        <section
          className={`panel trip-active${trip.status === "OVERDUE" ? " overdue" : ""}`}
          aria-label="Trip in progress"
        >
          <div className="panel-head">
            <h2>Trip in progress</h2>
            <span className="badge status status-started">{trip.status === "OVERDUE" ? "Overdue" : "In use"}</span>
          </div>
          <p className="trip-line">
            Vehicle <strong className="code">{trip.vehicleIdentifier}</strong>. Planned end{" "}
            <strong>{localTime(trip.plannedEnd)}</strong>.
            {trip.returnBy && (
              <>
                {" "}
                Return by <strong>{localTime(trip.returnBy)}</strong>.
              </>
            )}
          </p>
          {shownReminder && (
            <div className="trip-warning overtime-reminder" role="alert">
              <p>
                {overtimeMinutes(shownReminder, trip.returnBy) === 0
                  ? `Overtime has started: your return was due at ${trip.returnBy ? localTime(trip.returnBy) : localTime(trip.plannedEnd)}.`
                  : `Overtime reminder: your return was due at ${trip.returnBy ? localTime(trip.returnBy) : localTime(trip.plannedEnd)}, ${overtimeMinutes(shownReminder, trip.returnBy)} minutes ago.`}{" "}
                Please return the vehicle as soon as possible.
              </p>
              <button type="button" className="secondary small" onClick={() => setReminder(dismiss)}>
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
          <div className="end-trip">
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
          </div>
          {confirmingEnd && (
            <div
              className="confirm"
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
              <div className="actions">
                <button type="button" onClick={() => void end()} disabled={busy}>
                  {busy ? "Ending…" : "Confirm return"}
                </button>
                <button
                  type="button"
                  className="secondary"
                  autoFocus
                  onClick={() => setConfirmingEnd(false)}
                  disabled={busy}
                >
                  Cancel
                </button>
              </div>
            </div>
          )}
          {alternatives.length > 0 && (
            <div aria-label="Nearby hubs with space" role="group">
              <h3>Nearby hubs with space</h3>
              <div className="actions">
                {alternatives.map((hub) => (
                  <button key={hub.hubId} className="secondary small" type="button" onClick={() => setHubId(hub.hubId)}>
                    {hub.name} — {hub.freePlaces} places, {hub.distanceMeters} m
                  </button>
                ))}
              </div>
            </div>
          )}
        </section>
      ) : (
        <form
          className="panel use-now"
          aria-label="Use a vehicle now"
          onSubmit={(e) => void immediate(e)}
          onChange={() => {
            immediateKey.current = null;
          }}
        >
          <h2 className="label-row">
            Use a vehicle now
            <InfoTip label="About immediate use">
              Takes a free vehicle at the hub straight away; the deposit is held when the trip starts.
            </InfoTip>
          </h2>
          <div className="use-now-row">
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
            <button type="submit" disabled={busy || !hubId}>
              {busy ? "Starting…" : "Start immediate use"}
            </button>
          </div>
        </form>
      )}
      <section className="panel" aria-labelledby="upcoming-title">
        <h2 id="upcoming-title">Upcoming bookings</h2>
        {bookings.length === 0 ? (
          <p className="muted empty-line">No confirmed bookings.</p>
        ) : (
          <div className="table-wrap">
            <table className="table stack-table" role="table" aria-labelledby="upcoming-title">
              <thead role="rowgroup">
                <tr role="row">
                  <th role="columnheader">Date</th>
                  <th role="columnheader">Time</th>
                  <th role="columnheader">Hub</th>
                  <th role="columnheader">Vehicle</th>
                  <th role="columnheader">Status</th>
                  <th role="columnheader">
                    <span className="sr-only">Action</span>
                  </th>
                </tr>
              </thead>
              <tbody role="rowgroup">
                {bookings.map((booking) => {
                  const window = startWindow(booking, now);
                  return (
                    <tr key={booking.id} role="row">
                      <td role="cell" className="stack-title">
                        {fromInstant(booking.start).date}
                      </td>
                      <td role="cell" data-label="Time">
                        {localTime(booking.start)}–{localTime(booking.end)}
                      </td>
                      <td role="cell" data-label="Hub">
                        {hubName(booking.hubId)}
                      </td>
                      <td role="cell" data-label="Vehicle">
                        <span className="code">{booking.vehicle.identifier}</span>
                        {booking.type && <span className="muted"> · {vehicleTypeLabel(booking.type)}</span>}
                      </td>
                      <td role="cell" data-label="Status">
                        {booking.warnings?.includes("VEHICLE_WITHDRAWN") ? (
                          <span className="error">Vehicle withdrawn, a replacement is being searched</span>
                        ) : window === "open" ? (
                          <span className="badge status status-confirmed">Ready to start</span>
                        ) : window === "closed" ? (
                          <span className="badge">Start window closed</span>
                        ) : (
                          <span className="muted">Confirmed</span>
                        )}
                      </td>
                      <td role="cell" className="row-action">
                        {(window === "open" || pendingStart === booking.id) && !trip && (
                          <button
                            type="button"
                            className="small"
                            onClick={() => void start(booking.id)}
                            disabled={busy}
                          >
                            Start trip
                          </button>
                        )}
                      </td>
                    </tr>
                  );
                })}
              </tbody>
            </table>
          </div>
        )}
      </section>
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
