import { useCallback, useEffect, useState } from "react";
import { ApiError, api } from "../api";
import { RouteLink } from "../RouteLink";
import { fromInstant } from "./bookingTime";
import { TRIP_REFRESH_MS } from "./tripWarnings";
import { chargeTexts, elapsed, vehicleTypeLabel, warningText, type ChargeLine } from "./mobilityFormat";

interface Warning {
  code: string;
  at: string;
  returnBy: string | null;
}
interface ActiveTrip {
  id: string;
  status: string;
  vehicleIdentifier: string | null;
  startHubName: string | null;
  actualStart: string;
  plannedEnd: string;
  returnBy: string | null;
  latestWarning: Warning | null;
}
interface Upcoming {
  id: string;
  hubName: string | null;
  vehicleType: string;
  start: string;
  end: string;
}
interface TripLine {
  id: string;
  status: string;
  startHubName: string | null;
  endHubName: string | null;
  actualStart: string;
  actualEnd: string | null;
  charges: ChargeLine[];
}
interface History {
  items: TripLine[];
  nextCursor: string | null;
}
interface Mobility {
  activeTrip: ActiveTrip | null;
  upcoming: Upcoming[];
  history: History;
}

const time = (iso: string) =>
  new Intl.DateTimeFormat(undefined, { hour: "2-digit", minute: "2-digit", hourCycle: "h23" }).format(new Date(iso));
const day = (iso: string) => fromInstant(iso).date;
const hubName = (name: string | null) => name ?? "Unknown hub";
const route = (t: TripLine) =>
  `${hubName(t.startHubName)} → ${t.status === "RECOVERED" ? "Closed by the operator" : hubName(t.endHubName)}`;

/** WW-89: my active trip, my upcoming bookings and my past trips with what they cost my department. */
function useMobility() {
  const [data, setData] = useState<Mobility | null>(null);
  const [history, setHistory] = useState<TripLine[]>([]);
  const [cursor, setCursor] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [loadingMore, setLoadingMore] = useState(false);

  const load = useCallback(async () => {
    try {
      const mobility = await api<Mobility>("/api/v1/me/mobility");
      setData(mobility);
      setHistory(mobility.history.items);
      setCursor(mobility.history.nextCursor);
      setError(null);
    } catch {
      setError("Your trips and bookings could not be loaded. Try again later.");
    }
  }, []);

  useEffect(() => {
    void load();
  }, [load]);

  async function loadMore() {
    if (!cursor) return;
    setLoadingMore(true);
    try {
      const page = await api<History>(`/api/v1/me/trips?cursor=${encodeURIComponent(cursor)}`);
      setHistory((shown) => [...shown, ...page.items]);
      setCursor(page.nextCursor);
    } catch (e) {
      setError(
        e instanceof ApiError && e.code === "INVALID_CURSOR"
          ? "The list changed. Reload the page to see your trips."
          : "More trips could not be loaded. Try again later.",
      );
    } finally {
      setLoadingMore(false);
    }
  }
  return { data, history, cursor, error, loadingMore, load, loadMore };
}

/** The elapsed time moves once a minute; the polite live region announces at most that often. */
function useMinute() {
  const [now, setNow] = useState(() => Date.now());
  useEffect(() => {
    const timer = window.setInterval(() => setNow(Date.now()), 60_000);
    return () => window.clearInterval(timer);
  }, []);
  return now;
}

// The mobility read returns the first 10 upcoming bookings only (WW-89 FR-001): at the cap the total is unknown.
const UPCOMING_CAP = 10;

/**
 * Trips started in the last 30 days, from the trips already loaded (newest first). When the loaded page ends inside the
 * 30 days and more pages exist, the count is a lower bound and says so ("20+").
 */
export function lastMonth(history: { actualStart: string }[], cursor: string | null, nowMs: number): string {
  const since = nowMs - 30 * 86_400_000;
  const count = history.filter((t) => Date.parse(t.actualStart) >= since).length;
  const truncated = cursor !== null && count === history.length && count > 0;
  return truncated ? `${count}+` : String(count);
}

function Charges({ lines }: { lines: ChargeLine[] }) {
  const texts = chargeTexts(lines);
  return (
    <ul className="charge-lines">
      {texts.map((text) => (
        <li key={text} className={text === "No charge" ? "muted" : undefined}>
          {text}
        </li>
      ))}
    </ul>
  );
}

/** The employee's landing page: what needs attention now (the trip in progress or the next booking) and recent trips. */
export function EmployeeOverview() {
  const { data, history, cursor, error, load } = useMobility();
  // The landing page stays open during a trip: its warnings and overdue state must not wait for a reload.
  useEffect(() => {
    const timer = window.setInterval(() => void load(), TRIP_REFRESH_MS);
    return () => window.clearInterval(timer);
  }, [load]);
  const now = useMinute();
  const active = data?.activeTrip ?? null;
  const next = data?.upcoming[0] ?? null;
  const recent = history.slice(0, 3);
  const nothing = data && !active && !next && history.length === 0;

  return (
    <div className="employee-overview" aria-label="Overview" role="region">
      {error && (
        <p role="alert" className="callout danger">
          {error}
        </p>
      )}
      {!data && !error && (
        <p className="muted loading" role="status">
          Loading…
        </p>
      )}
      {nothing && (
        <section className="panel empty-state" aria-labelledby="focus-title">
          <h2 id="focus-title">No trips or bookings yet</h2>
          <p className="muted">You have no trips or bookings yet.</p>
          <div className="actions">
            <RouteLink to="/app/employee/book" className="button">
              Book a vehicle
            </RouteLink>
            <RouteLink to="/app/employee/trips" className="button secondary">
              Use a vehicle now
            </RouteLink>
          </div>
        </section>
      )}
      {active && (
        <section
          className={`panel focus${active.status === "OVERDUE" ? " overdue" : ""}`}
          aria-labelledby="focus-title"
        >
          <div className="panel-head">
            <h2 id="focus-title">Trip in progress</h2>
            <RouteLink to="/app/employee/trips" className="button small">
              Manage trip
            </RouteLink>
          </div>
          {active.status === "OVERDUE" ? (
            <p className="callout danger" role="alert">
              <strong>Overdue.</strong> Your return is overdue. Please return the vehicle now.
            </p>
          ) : (
            active.latestWarning && <p className="callout warn">{warningText(active.latestWarning.code)}</p>
          )}
          <dl className="details inline">
            <div>
              <dt>Vehicle</dt>
              <dd className="code">{active.vehicleIdentifier ?? "Vehicle"}</dd>
            </div>
            <div>
              <dt>From</dt>
              <dd>
                {hubName(active.startHubName)}, {time(active.actualStart)}
              </dd>
            </div>
            <div>
              <dt>Elapsed</dt>
              <dd aria-live="polite">{elapsed(active.actualStart, now)}</dd>
            </div>
            {active.returnBy && (
              <div>
                <dt>Return by</dt>
                <dd>{time(active.returnBy)}</dd>
              </div>
            )}
          </dl>
        </section>
      )}
      {next && (
        <section className={active ? "panel" : "panel focus"} aria-labelledby="next-title">
          <div className="panel-head">
            <h2 id="next-title">Next booking</h2>
            {!active && (
              <RouteLink to="/app/employee/trips" className="button small secondary">
                Open trips
              </RouteLink>
            )}
          </div>
          <dl className="details inline">
            <div>
              <dt>Date</dt>
              <dd>{day(next.start)}</dd>
            </div>
            <div>
              <dt>Time</dt>
              <dd>
                {time(next.start)}–{time(next.end)}
              </dd>
            </div>
            <div>
              <dt>Hub</dt>
              <dd>{hubName(next.hubName)}</dd>
            </div>
            <div>
              <dt>Vehicle</dt>
              <dd>{vehicleTypeLabel(next.vehicleType)}</dd>
            </div>
          </dl>
          {data!.upcoming.length > 1 && (
            <p className="panel-note">
              <RouteLink to="/app/employee/trips">
                {data!.upcoming.length >= UPCOMING_CAP
                  ? "More bookings"
                  : `${data!.upcoming.length - 1} more ${data!.upcoming.length === 2 ? "booking" : "bookings"}`}
              </RouteLink>
            </p>
          )}
        </section>
      )}
      {data && !active && !next && !nothing && (
        <section className="panel focus" aria-labelledby="focus-title">
          <h2 id="focus-title">Nothing booked</h2>
          <p className="muted">No trip in progress and no upcoming booking.</p>
          <div className="actions">
            <RouteLink to="/app/employee/book" className="button">
              Book a vehicle
            </RouteLink>
            <RouteLink to="/app/employee/trips" className="button secondary">
              Use a vehicle now
            </RouteLink>
          </div>
        </section>
      )}
      {data && !nothing && (
        <section className="panel" aria-labelledby="recent-title">
          <div className="panel-head">
            <h2 id="recent-title">Recent activity</h2>
            {recent.length > 0 && <RouteLink to="/app/employee/history">All trips</RouteLink>}
          </div>
          <dl className="stats">
            <div>
              <dt>Upcoming bookings</dt>
              <dd>{data.upcoming.length >= UPCOMING_CAP ? `${UPCOMING_CAP}+` : data.upcoming.length}</dd>
            </div>
            <div>
              <dt>Trips in the last 30 days</dt>
              <dd>{lastMonth(history, cursor, now)}</dd>
            </div>
            <div>
              <dt>Last trip</dt>
              <dd>{history[0] ? day(history[0].actualStart) : "None yet"}</dd>
            </div>
          </dl>
          {recent.length > 0 ? (
            <TripTable trips={recent} label="Recent trips" />
          ) : (
            <p className="muted empty-line">No past trips yet.</p>
          )}
        </section>
      )}
    </div>
  );
}

function TripTable({ trips, label }: { trips: TripLine[]; label: string }) {
  return (
    <div className="table-wrap">
      <table className="table stack-table" role="table" aria-label={label}>
        <thead role="rowgroup">
          <tr role="row">
            <th role="columnheader">Date</th>
            <th role="columnheader">Route</th>
            <th role="columnheader">Time</th>
            <th role="columnheader">Charges</th>
          </tr>
        </thead>
        <tbody role="rowgroup">
          {trips.map((t) => (
            <tr key={t.id} role="row">
              <td role="cell" className="stack-title nowrap">
                {day(t.actualStart)}
              </td>
              <td role="cell" data-label="Route">
                {route(t)}
              </td>
              <td role="cell" data-label="Time" className="nowrap">
                {time(t.actualStart)}
                {t.actualEnd && t.status !== "RECOVERED" ? `–${time(t.actualEnd)}` : ""}
              </td>
              <td role="cell" data-label="Charges">
                <Charges lines={t.charges} />
              </td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}

/** WW-89: every past trip and what it cost, newest first, a page at a time (the server's cursor). */
export function TripHistory() {
  const { data, history, cursor, error, loadingMore, loadMore } = useMobility();
  return (
    <section className="panel" aria-label="Trip history">
      {error && (
        <p role="alert" className="callout danger">
          {error}
        </p>
      )}
      {!data && !error && (
        <p className="muted loading" role="status">
          Loading…
        </p>
      )}
      {data && history.length === 0 && (
        <p className="muted empty-line">
          No past trips yet. <RouteLink to="/app/employee/book">Book a vehicle</RouteLink>
        </p>
      )}
      {history.length > 0 && <TripTable trips={history} label="Past trips" />}
      {cursor && (
        <button type="button" className="secondary load-more" onClick={() => void loadMore()} disabled={loadingMore}>
          {loadingMore ? "Loading…" : "Load more trips"}
        </button>
      )}
    </section>
  );
}
