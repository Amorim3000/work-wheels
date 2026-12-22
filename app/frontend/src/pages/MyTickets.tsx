import { useCallback, useEffect, useRef, useState } from "react";
import { api, ApiError } from "../api";
import {
  batteryReading,
  categoryLabel,
  formatDeadline,
  formatTimeLeft,
  groupByHub,
  historyLine,
  locationLabel,
  KIND_LABEL,
  nextAction,
  releaseMessage,
  reloadsListAfter,
  STATUS_LABEL,
  ticketErrorMessage,
  type BatteryInfo,
  type HistoryEntry,
} from "./ticketFormat";
import { relocationLocation, routeText, useRelocations, type Relocation } from "./relocation";

interface MyTicket {
  id: string;
  vehicleIdentifier: string | null;
  hub: string | null;
  locationStale: boolean;
  locationAgeSeconds: number | null;
  kind: string;
  priority: string;
  blocking: boolean;
  faultCategory: string;
  status: string;
  deadline: string;
  timeLeftSeconds: number;
  version: number;
}
interface Fault {
  code: string;
  category: string;
  blocking: boolean;
}
interface TicketDetail extends MyTicket {
  description: string;
  faults: Fault[];
  battery: BatteryInfo | null;
  version: number;
}
interface StatusAnswer {
  ticket: { status: string; version: number };
  vehicleRelease: string | null;
  vehicleActive: boolean | null;
}

/** WW-34: the technician's own tickets, most urgent first (the server orders), optionally grouped by hub. Phone first. */
export function MyTickets() {
  const [tickets, setTickets] = useState<MyTicket[] | null>(null);
  const [loadError, setLoadError] = useState(false);
  const [grouped, setGrouped] = useState(false);
  const [openId, setOpenId] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);
  const [problem, setProblem] = useState<string | null>(null);
  // WW-33: the relocation just completed stays readable after it left the list.
  const [completed, setCompleted] = useState<Relocation | null>(null);
  const noticeRef = useRef<HTMLParagraphElement>(null);
  const problemRef = useRef<HTMLParagraphElement>(null);

  const load = useCallback(() => {
    api<MyTicket[]>("/api/v1/technician/tickets")
      .then((list) => {
        setTickets(list);
        setLoadError(false);
      })
      .catch(() => setLoadError(true));
  }, []);
  useEffect(load, [load]);

  // WW-35: a resolved ticket leaves the list, so the outcome is announced above it and takes the focus.
  const onResolved = useCallback(
    (message: string, relocation?: Relocation) => {
      setOpenId(null);
      setCompleted(relocation ?? null);
      setNotice(message);
      load();
    },
    [load],
  );
  useEffect(() => {
    if (notice) noticeRef.current?.focus();
  }, [notice]);
  useEffect(() => {
    if (problem) problemRef.current?.focus();
  }, [problem]);
  // Starting work from a card keeps the ticket in the list (now "In progress"), so only the notice and a reload are needed.
  const onStarted = useCallback(
    (message: string) => {
      setOpenId(null); // an open panel would still hold the old version of the ticket
      setProblem(null);
      setNotice(message);
      load();
    },
    [load],
  );
  // A refusal is shown above the list, not on the card: the reload may remove the card (a ticket resolved or reassigned elsewhere).
  const onStartFailed = useCallback(
    (message: string, reload: boolean) => {
      setNotice(null);
      setProblem(message);
      if (reload) load();
    },
    [load],
  );

  return (
    <section className="tech-tickets" aria-label="My tickets">
      {notice && (
        <p role="status" className="ok" tabIndex={-1} ref={noticeRef}>
          {notice}
        </p>
      )}
      {problem && (
        <p role="alert" className="error" tabIndex={-1} ref={problemRef}>
          {problem}
        </p>
      )}
      {completed && (
        <section className="detail" aria-label="Completed relocation">
          <h3>Completed relocation</h3>
          <dl className="facts">
            <dt>Vehicle</dt>
            <dd>{completed.vehicleIdentifier ?? "Unknown vehicle"}</dd>
            <dt>Route</dt>
            <dd>{routeText(completed)}</dd>
            <dt>Current location</dt>
            <dd>{relocationLocation(completed)}</dd>
          </dl>
        </section>
      )}
      <Body
        tickets={tickets}
        loadError={loadError}
        grouped={grouped}
        setGrouped={setGrouped}
        openId={openId}
        setOpenId={setOpenId}
        onStale={load}
        onResolved={onResolved}
        onStarted={onStarted}
        onStartFailed={onStartFailed}
      />
    </section>
  );
}

function Body({
  tickets,
  loadError,
  grouped,
  setGrouped,
  openId,
  setOpenId,
  onStale,
  onResolved,
  onStarted,
  onStartFailed,
}: {
  tickets: MyTicket[] | null;
  loadError: boolean;
  grouped: boolean;
  setGrouped: (value: boolean) => void;
  openId: string | null;
  setOpenId: (id: string | null) => void;
  /** Reloads the list: the ticket left it, or changed while staying in it. */
  onStale: () => void;
  onResolved: (message: string, relocation?: Relocation) => void;
  onStarted: (message: string) => void;
  onStartFailed: (message: string, reload: boolean) => void;
}) {
  const relocations = useRelocations(tickets);
  if (loadError)
    return (
      <p role="alert" className="error">
        Your tickets could not be loaded. Reload the page to try again.
      </p>
    );
  if (tickets === null)
    return (
      <p className="muted" role="status">
        Loading your tickets…
      </p>
    );
  if (tickets.length === 0) return <p className="empty">No tickets assigned to you</p>;
  const cards = (list: MyTicket[]) => (
    <TicketCards
      tickets={list}
      openId={openId}
      relocations={relocations}
      setOpenId={setOpenId}
      onStale={onStale}
      onResolved={onResolved}
      onStarted={onStarted}
      onStartFailed={onStartFailed}
    />
  );
  // A relocation is grouped by where fleet has the vehicle, or by where it is being taken.
  const placed = tickets.map((t) => {
    const r = relocations[t.id];
    return r ? { ...t, hub: r.currentHubName ?? r.destinationHubName } : t;
  });
  return (
    <>
      <div className="tech-toolbar">
        <Summary tickets={tickets} />
        <label className="check">
          <input type="checkbox" checked={grouped} onChange={(e) => setGrouped(e.target.checked)} />
          Group by hub
        </label>
      </div>
      {grouped
        ? groupByHub(placed).map((group) => (
            <section key={group.hub ?? "unknown"} aria-label={`Hub ${group.hub ?? "unknown location"}`}>
              <h3>{group.hub ?? "Unknown location"}</h3>
              {cards(group.tickets)}
            </section>
          ))
        : cards(tickets)}
    </>
  );
}

/** What needs the technician first, counted from the list they already have. */
function Summary({ tickets }: { tickets: MyTicket[] }) {
  const overdue = tickets.filter((t) => t.timeLeftSeconds < 0).length;
  const blocking = tickets.filter((t) => t.blocking).length;
  const started = tickets.filter((t) => t.status === "IN_PROGRESS").length;
  return (
    <ul className="tech-summary" aria-label="Ticket summary">
      <li>
        <strong>{tickets.length}</strong> open
      </li>
      {overdue > 0 && (
        <li className="late">
          <strong>{overdue}</strong> overdue
        </li>
      )}
      {blocking > 0 && (
        <li>
          <strong>{blocking}</strong> blocking
        </li>
      )}
      {started > 0 && (
        <li>
          <strong>{started}</strong> in progress
        </li>
      )}
    </ul>
  );
}

/** The card's edge colour: late first, then a blocking or top-priority ticket, then the rest. */
const urgency = (t: MyTicket) =>
  t.timeLeftSeconds < 0 ? "overdue" : t.blocking || t.priority === "P1" ? "urgent" : undefined;

function TicketCards({
  tickets,
  relocations,
  openId,
  setOpenId,
  onStale,
  onResolved,
  onStarted,
  onStartFailed,
}: {
  tickets: MyTicket[];
  relocations: Record<string, Relocation | null>;
  openId: string | null;
  setOpenId: (id: string | null) => void;
  /** Reloads the list: the ticket left it, or changed while staying in it. */
  onStale: () => void;
  onResolved: (message: string, relocation?: Relocation) => void;
  onStarted: (message: string) => void;
  onStartFailed: (message: string, reload: boolean) => void;
}) {
  return (
    <ul className="ticket-cards" aria-label="Assigned tickets">
      {tickets.map((t) => {
        const vehicle = t.vehicleIdentifier ?? "Unknown vehicle";
        const open = openId === t.id;
        const relocation = relocations[t.id];
        return (
          <li key={t.id} className={urgency(t)}>
            <div className="tk-head">
              <div>
                <p className="ticket-title">{vehicle}</p>
                <p className="muted">
                  {KIND_LABEL[t.kind] ?? t.kind}
                  {t.kind === "REPAIR" ? `: ${categoryLabel(t.faultCategory)}` : ""}
                </p>
              </div>
              <p className="tk-time">
                {formatTimeLeft(t.timeLeftSeconds)}
                {t.timeLeftSeconds >= 0 ? " left" : ""}
              </p>
            </div>
            <div className="badges">
              <span className={`badge priority-${t.priority.toLowerCase()}`}>{t.priority}</span>
              {t.blocking && <span className="badge blocking">Blocking</span>}
              {t.timeLeftSeconds < 0 && <span className="badge warn">Overdue</span>}
              {t.status === "IN_PROGRESS" && <span className="badge">{STATUS_LABEL.IN_PROGRESS ?? "In progress"}</span>}
            </div>
            {relocation && <p>{routeText(relocation)}</p>}
            <p className="tk-where">
              {t.kind === "RELOCATION"
                ? relocation
                  ? relocationLocation(relocation)
                  : "Route not loaded"
                : locationLabel(t.hub, t.locationStale, t.locationAgeSeconds)}
            </p>
            <div className="card-actions">
              {/* While the details are open they offer the same button; one at a time. */}
              {t.status === "ASSIGNED" && !open && (
                <StartWork ticket={t} vehicle={vehicle} onStarted={onStarted} onFailed={onStartFailed} />
              )}
              <button
                type="button"
                id={`details-${t.id}`}
                className="secondary"
                aria-label={`Details for ${vehicle}, ${t.priority}`}
                aria-expanded={open}
                aria-controls={open ? `detail-${t.id}` : undefined}
                onClick={() => setOpenId(open ? null : t.id)}
              >
                Details
              </button>
            </div>
            {open && (
              <Detail
                id={t.id}
                onClose={() => {
                  setOpenId(null);
                  // The card stays on screen, so keyboard and screen-reader users land back on their button.
                  document.getElementById(`details-${t.id}`)?.focus();
                }}
                onStale={onStale}
                onResolved={onResolved}
              />
            )}
          </li>
        );
      })}
    </ul>
  );
}

/**
 * "Start work" on the card, so a technician who already knows the ticket does not have to open its details first.
 * It sends the version the list showed, like the detail panel does, so a ticket changed elsewhere is refused, not overwritten.
 * Same rules as in the panel: one request at a time, the button is aria-disabled (not disabled) while it runs, no offline queue.
 */
function StartWork({
  ticket,
  vehicle,
  onStarted,
  onFailed,
}: {
  ticket: MyTicket;
  vehicle: string;
  onStarted: (message: string) => void;
  onFailed: (message: string, reload: boolean) => void;
}) {
  const [busy, setBusy] = useState(false);
  const start = async () => {
    if (busy) return;
    setBusy(true);
    try {
      await api<StatusAnswer>(`/api/v1/technician/tickets/${ticket.id}/status`, {
        method: "PUT",
        body: { status: "IN_PROGRESS", version: ticket.version },
      });
      onStarted(
        ticket.kind === "RELOCATION" ? `Relocation started. ${vehicle} is in transit.` : `Work started on ${vehicle}.`,
      );
    } catch (e) {
      const code = e instanceof ApiError ? e.code : undefined;
      // The list is stale (changed or reassigned elsewhere): it is reloaded so the next try uses the current version.
      onFailed(
        `${vehicle}: ${ticketErrorMessage(code, "technician")}`,
        code === "TICKET_NOT_FOUND" || reloadsListAfter(code),
      );
    } finally {
      setBusy(false);
    }
  };
  const label = ticket.kind === "RELOCATION" ? "Start relocation" : "Start work";
  return (
    <button type="button" aria-disabled={busy} aria-label={`${label}: ${vehicle}`} onClick={start}>
      {busy ? "Saving…" : label}
    </button>
  );
}

function Detail({
  id,
  onClose,
  onStale,
  onResolved,
}: {
  id: string;
  onClose: () => void;
  /** Reloads the list: the ticket left it, or changed while staying in it. */
  onStale: () => void;
  onResolved: (message: string, relocation?: Relocation) => void;
}) {
  const [detail, setDetail] = useState<TicketDetail | null>(null);
  const [history, setHistory] = useState<HistoryEntry[] | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  const [reloads, setReloads] = useState(0);
  const [relocation, setRelocation] = useState<Relocation | null>(null);
  const heading = useRef<HTMLHeadingElement>(null);
  const outcome = useRef<HTMLParagraphElement>(null);
  const failure = useRef<HTMLParagraphElement>(null);

  // A different ticket starts empty; a reload of the same ticket keeps it on screen (and the focused button mounted) until
  // the new answer arrives (review L2).
  useEffect(() => {
    setDetail(null);
    setHistory(null);
    setRelocation(null);
  }, [id]);

  useEffect(() => {
    // A slow answer for a ticket that is no longer open must not fill this panel.
    let current = true;
    api<TicketDetail>(`/api/v1/technician/tickets/${id}`)
      .then((d) => {
        if (!current) return;
        setDetail(d);
        if (d.kind !== "RELOCATION") return;
        api<Relocation>(`/api/v1/relocations/${id}`)
          .then((r) => {
            if (current) setRelocation(r);
          })
          .catch(() => {
            if (current) setError("The route could not be loaded. Close the details and open them again.");
          });
      })
      .catch((e) => {
        if (!current) return;
        const code = e instanceof ApiError ? e.code : undefined;
        setError(ticketErrorMessage(code, "technician"));
        // A ticket that is no longer yours (reassigned) leaves the list on the next load.
        if (code === "TICKET_NOT_FOUND") onStale();
      });
    // WW-35 AC5: the history is secondary; if it cannot be loaded the panel says so and stays usable.
    api<HistoryEntry[]>(`/api/v1/technician/tickets/${id}/history`)
      .then((h) => {
        if (current) setHistory(h);
      })
      .catch(() => {
        if (current) setHistory([]);
      });
    return () => {
      current = false;
    };
  }, [id, onStale, reloads]);

  // WW-35: start work or resolve. While the request runs the button is aria-disabled and change() ignores taps (a
  // disabled button would drop the keyboard focus), so a double tap sends one request; after a
  // conflict the ticket is reloaded so the next try uses the current version. No offline queue (D-11).
  const change = async (status: "IN_PROGRESS" | "RESOLVED") => {
    if (!detail || busy) return;
    setBusy(true);
    setError(null);
    setNotice(null);
    try {
      const answer = await api<StatusAnswer>(`/api/v1/technician/tickets/${id}/status`, {
        method: "PUT",
        body: { status, version: detail.version },
      });
      if (answer.ticket.status === "RESOLVED") {
        if (detail.kind !== "RELOCATION") {
          onResolved(releaseMessage(answer.vehicleRelease, answer.vehicleActive));
          return;
        }
        // The relocation is saved; a failed re-read only loses the summary.
        const done = await api<Relocation>(`/api/v1/relocations/${id}`).catch(() => undefined);
        onResolved(
          done
            ? `Relocation completed. ${done.vehicleIdentifier ?? "The vehicle"} is at ${done.destinationHubName}.`
            : "Relocation completed.",
          done,
        );
        return;
      }
      setNotice(detail.kind === "RELOCATION" ? "Relocation started. The vehicle is in transit." : "Work started.");
      stale.current = true;
      setReloads((n) => n + 1);
    } catch (e) {
      const code = e instanceof ApiError ? e.code : undefined;
      setError(ticketErrorMessage(code, "technician"));
      // A ticket that is no longer yours leaves the list; any other conflict reloads this ticket in place (it keeps its
      // message on screen, even when the ticket was resolved elsewhere) so the next try uses the current version.
      if (code === "TICKET_NOT_FOUND") onStale();
      else if (reloadsListAfter(code)) {
        stale.current = true;
        setReloads((n) => n + 1);
      }
    } finally {
      setBusy(false);
    }
  };

  // The card behind this panel is out of date after a change, but reloading the list now could move the card to another
  // group or drop it, taking the panel and its message with it. So the list is read again when the panel closes.
  const stale = useRef(false);
  useEffect(
    () => () => {
      if (stale.current) onStale();
    },
    [onStale],
  );

  // The panel opens inside the tapped card: move the reading position to it.
  useEffect(() => {
    heading.current?.focus();
  }, []);

  // After a status change the outcome (or the refusal) takes the focus, so it is read out and the keyboard position is not
  // lost while the ticket reloads (review L2).
  useEffect(() => {
    if (notice) outcome.current?.focus();
  }, [notice]);
  useEffect(() => {
    if (error && detail) failure.current?.focus();
    // Only a new message moves the focus, not the reload that follows it.
  }, [error]);

  return (
    <section className="detail" id={`detail-${id}`} aria-labelledby={`detail-heading-${id}`}>
      <div className="detail-head">
        <h3 id={`detail-heading-${id}`} ref={heading} tabIndex={-1}>
          Ticket detail
        </h3>
        <button type="button" className="secondary" onClick={onClose}>
          Close
        </button>
      </div>
      {error && (
        <p role="alert" className="error" tabIndex={-1} ref={failure}>
          {error}
        </p>
      )}
      {!detail && !error && (
        <p className="muted" role="status">
          Loading the ticket…
        </p>
      )}
      {notice && (
        <p role="status" className="ok" tabIndex={-1} ref={outcome}>
          {notice}
        </p>
      )}
      {detail && <DetailBody detail={detail} relocation={relocation} missing={error ? "Unavailable" : "Loading…"} />}
      {detail && <Actions detail={detail} busy={busy} onChange={change} />}
      <History entries={history} />
    </section>
  );
}

function DetailBody({
  detail,
  relocation,
  missing,
}: {
  detail: TicketDetail;
  relocation: Relocation | null;
  missing: string;
}) {
  const battery = batteryReading(detail.battery);
  return (
    <dl className="facts">
      <dt>Vehicle</dt>
      <dd>{detail.vehicleIdentifier ?? "Unknown vehicle"}</dd>
      {detail.kind === "RELOCATION" ? (
        <>
          <dt>Origin</dt>
          <dd>{relocation?.originHubName ?? missing}</dd>
          <dt>Destination</dt>
          <dd>{relocation?.destinationHubName ?? missing}</dd>
          <dt>Current location</dt>
          <dd>{relocation ? relocationLocation(relocation) : missing}</dd>
        </>
      ) : (
        <>
          <dt>Location</dt>
          <dd>
            {locationLabel(detail.hub, detail.locationStale, detail.locationAgeSeconds)}
            {detail.locationStale && <span className="badge warn stale">Stale reading</span>}
          </dd>
        </>
      )}
      <dt>{detail.kind === "REPAIR" ? "Fault" : "Kind"}</dt>
      <dd>
        {KIND_LABEL[detail.kind] ?? detail.kind}
        {detail.kind === "REPAIR" ? `: ${categoryLabel(detail.faultCategory)}` : ""}
        {detail.faults.length > 0 && (
          <ul className="fault-codes" aria-label="Reported fault codes">
            {detail.faults.map((f) => (
              <li key={f.code}>
                {f.code}: {categoryLabel(f.category)}
                {f.blocking ? " (blocking)" : ""}
              </li>
            ))}
          </ul>
        )}
      </dd>
      <dt>Battery</dt>
      <dd>
        {battery.text}
        {battery.stale && <span className="badge warn stale">Stale reading</span>}
      </dd>
      <dt>Priority</dt>
      <dd>{detail.priority}</dd>
      <dt>Status</dt>
      <dd>{STATUS_LABEL[detail.status] ?? detail.status}</dd>
      <dt>SLA deadline</dt>
      <dd>
        <time dateTime={detail.deadline}>{formatDeadline(detail.deadline)}</time>
        {" ("}
        {formatTimeLeft(detail.timeLeftSeconds)}
        {detail.timeLeftSeconds >= 0 ? " left" : ""}
        {")"}
      </dd>
      <dt>Description</dt>
      <dd>{detail.description}</dd>
    </dl>
  );
}

function Actions({
  detail,
  busy,
  onChange,
}: {
  detail: TicketDetail;
  busy: boolean;
  onChange: (status: "IN_PROGRESS" | "RESOLVED") => void;
}) {
  const action = nextAction(detail.status, detail.kind);
  if (!action) return null;
  const vehicle = detail.vehicleIdentifier ?? "this vehicle";
  return (
    <div className="ticket-actions">
      <button
        type="button"
        aria-disabled={busy}
        aria-label={`${busy ? "Saving…" : action.label}: ${vehicle}`}
        onClick={() => onChange(action.status)}
      >
        {busy ? "Saving…" : action.label}
      </button>
    </div>
  );
}

function History({ entries }: { entries: HistoryEntry[] | null }) {
  return (
    <section className="history" aria-label="Ticket history">
      <h4>History</h4>
      {entries === null ? (
        <p className="muted">Loading the history…</p>
      ) : entries.length === 0 ? (
        <p className="muted">No history available.</p>
      ) : (
        <ol>
          {entries.map((e) => (
            <li key={e.version}>
              <time dateTime={e.occurredAt}>{formatDeadline(e.occurredAt)}</time> {historyLine(e)}
            </li>
          ))}
        </ol>
      )}
    </section>
  );
}
