import { useCallback, useEffect, useState } from "react";
import { ApiError, api } from "../api";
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
  new Intl.DateTimeFormat(undefined, { hour: "2-digit", minute: "2-digit" }).format(new Date(iso));
const dateTime = (iso: string) =>
  new Intl.DateTimeFormat(undefined, { day: "numeric", month: "short", hour: "2-digit", minute: "2-digit" }).format(
    new Date(iso),
  );
const hubName = (name: string | null) => name ?? "Unknown hub";

/** WW-89 "My mobility": my active trip, my upcoming bookings and my past trips with what they cost my department. */
export function MyMobility() {
  const [data, setData] = useState<Mobility | null>(null);
  const [history, setHistory] = useState<TripLine[]>([]);
  const [cursor, setCursor] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [loadingMore, setLoadingMore] = useState(false);
  const [now, setNow] = useState(() => Date.now());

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

  // The elapsed time moves once a minute; the polite live region announces at most that often.
  useEffect(() => {
    const timer = window.setInterval(() => setNow(Date.now()), 60_000);
    return () => window.clearInterval(timer);
  }, []);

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

  const active = data?.activeTrip ?? null;
  const nothing = data && !active && data.upcoming.length === 0 && history.length === 0;

  return (
    <section className="panel" aria-labelledby="my-mobility-title">
      <h2 id="my-mobility-title">My trips and charges</h2>
      {error && (
        <p role="alert" className="error">
          {error}
        </p>
      )}
      {!data && !error && <p className="muted">Loading…</p>}
      {nothing && (
        <p>
          You have no trips or bookings yet. <a href="#availability">Find a vehicle</a>.
        </p>
      )}
      {data && !nothing && (
        <>
          <h3>Active trip</h3>
          {active ? (
            <ul className="ticket-cards" aria-label="Active trip">
              <li className={active.status === "OVERDUE" ? "overdue" : undefined}>
                <p className="ticket-title">
                  {active.vehicleIdentifier ?? "Vehicle"}
                  {active.status === "OVERDUE" && <strong> · Overdue</strong>}
                </p>
                <p>
                  From {hubName(active.startHubName)} at {time(active.actualStart)}
                </p>
                <p aria-live="polite">Elapsed: {elapsed(active.actualStart, now)}</p>
                {active.returnBy && <p>Return by {time(active.returnBy)}</p>}
                {active.status === "OVERDUE" ? (
                  <p>Your return is overdue. Please return the vehicle now.</p>
                ) : (
                  active.latestWarning && <p>{warningText(active.latestWarning.code)}</p>
                )}
              </li>
            </ul>
          ) : (
            <p className="muted">No trip in progress.</p>
          )}

          <h3>Upcoming bookings</h3>
          {data.upcoming.length === 0 ? (
            <p className="muted">No upcoming bookings.</p>
          ) : (
            <ul className="ticket-cards" aria-label="Upcoming bookings">
              {data.upcoming.map((b) => (
                <li key={b.id}>
                  <p className="ticket-title">{vehicleTypeLabel(b.vehicleType)}</p>
                  <p>
                    {hubName(b.hubName)}, {dateTime(b.start)} to {time(b.end)}
                  </p>
                </li>
              ))}
            </ul>
          )}

          <h3>Past trips</h3>
          {history.length === 0 ? (
            <p className="muted">No past trips yet.</p>
          ) : (
            <ul className="ticket-cards" aria-label="Past trips">
              {history.map((t) => (
                <li key={t.id}>
                  <p className="ticket-title">{dateTime(t.actualStart)}</p>
                  <p>
                    {hubName(t.startHubName)} →{" "}
                    {t.status === "RECOVERED" ? "Closed by the operator" : hubName(t.endHubName)}
                    {t.actualEnd && t.status !== "RECOVERED" ? `, ${time(t.actualEnd)}` : ""}
                  </p>
                  {chargeTexts(t.charges).map((text) => (
                    <p key={text}>{text}</p>
                  ))}
                </li>
              ))}
            </ul>
          )}
          {cursor && (
            <button type="button" className="secondary" onClick={() => void loadMore()} disabled={loadingMore}>
              {loadingMore ? "Loading…" : "Load more trips"}
            </button>
          )}
        </>
      )}
    </section>
  );
}
