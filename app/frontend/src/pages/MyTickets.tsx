import { useCallback, useEffect, useRef, useState } from "react";
import { api, ApiError } from "../api";
import {
  batteryReading,
  categoryLabel,
  formatDeadline,
  formatTimeLeft,
  groupByHub,
  locationLabel,
  KIND_LABEL,
  STATUS_LABEL,
  ticketErrorMessage,
  type BatteryInfo,
} from "./ticketFormat";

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
}

/** WW-34: the technician's own tickets, most urgent first (the server orders), optionally grouped by hub. Phone first. */
export function MyTickets() {
  const [tickets, setTickets] = useState<MyTicket[] | null>(null);
  const [loadError, setLoadError] = useState(false);
  const [grouped, setGrouped] = useState(false);
  const [openId, setOpenId] = useState<string | null>(null);

  const load = useCallback(() => {
    api<MyTicket[]>("/api/v1/technician/tickets")
      .then((list) => {
        setTickets(list);
        setLoadError(false);
      })
      .catch(() => setLoadError(true));
  }, []);
  useEffect(load, [load]);

  return (
    <section className="panel" aria-labelledby="my-tickets-heading">
      <h2 id="my-tickets-heading">My tickets</h2>
      <Body
        tickets={tickets}
        loadError={loadError}
        grouped={grouped}
        setGrouped={setGrouped}
        openId={openId}
        setOpenId={setOpenId}
        onGone={load}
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
  onGone,
}: {
  tickets: MyTicket[] | null;
  loadError: boolean;
  grouped: boolean;
  setGrouped: (value: boolean) => void;
  openId: string | null;
  setOpenId: (id: string | null) => void;
  onGone: () => void;
}) {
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
    <TicketCards tickets={list} openId={openId} setOpenId={setOpenId} onGone={onGone} />
  );
  return (
    <>
      <label className="check">
        <input type="checkbox" checked={grouped} onChange={(e) => setGrouped(e.target.checked)} />
        Group by hub
      </label>
      {grouped
        ? groupByHub(tickets).map((group) => (
            <section key={group.hub ?? "unknown"} aria-label={`Hub ${group.hub ?? "unknown location"}`}>
              <h3>{group.hub ?? "Unknown location"}</h3>
              {cards(group.tickets)}
            </section>
          ))
        : cards(tickets)}
    </>
  );
}

function TicketCards({
  tickets,
  openId,
  setOpenId,
  onGone,
}: {
  tickets: MyTicket[];
  openId: string | null;
  setOpenId: (id: string | null) => void;
  onGone: () => void;
}) {
  return (
    <ul className="ticket-cards" aria-label="Assigned tickets">
      {tickets.map((t) => {
        const vehicle = t.vehicleIdentifier ?? "Unknown vehicle";
        const open = openId === t.id;
        return (
          <li key={t.id} className={t.timeLeftSeconds < 0 ? "overdue" : undefined}>
            <div className="badges">
              <span className={`badge priority-${t.priority.toLowerCase()}`}>{t.priority}</span>
              {t.blocking && <span className="badge blocking">Blocking</span>}
              {t.timeLeftSeconds < 0 && <span className="badge warn">Overdue</span>}
            </div>
            <p className="ticket-title">{vehicle}</p>
            <p className="muted">
              {KIND_LABEL[t.kind] ?? t.kind}
              {t.kind === "REPAIR" ? `: ${categoryLabel(t.faultCategory)}` : ""}
            </p>
            <p>
              {locationLabel(t.hub, t.locationStale, t.locationAgeSeconds)}. {formatTimeLeft(t.timeLeftSeconds)}
              {t.timeLeftSeconds >= 0 ? " left" : ""}
            </p>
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
            {open && (
              <Detail
                id={t.id}
                onClose={() => {
                  setOpenId(null);
                  // The card stays on screen, so keyboard and screen-reader users land back on their button.
                  document.getElementById(`details-${t.id}`)?.focus();
                }}
                onGone={onGone}
              />
            )}
          </li>
        );
      })}
    </ul>
  );
}

function Detail({ id, onClose, onGone }: { id: string; onClose: () => void; onGone: () => void }) {
  const [detail, setDetail] = useState<TicketDetail | null>(null);
  const [error, setError] = useState<string | null>(null);
  const heading = useRef<HTMLHeadingElement>(null);

  useEffect(() => {
    // A slow answer for a ticket that is no longer open must not fill this panel.
    let current = true;
    setDetail(null);
    setError(null);
    api<TicketDetail>(`/api/v1/technician/tickets/${id}`)
      .then((d) => {
        if (current) setDetail(d);
      })
      .catch((e) => {
        if (!current) return;
        const code = e instanceof ApiError ? e.code : undefined;
        setError(ticketErrorMessage(code));
        // A ticket that is no longer yours (reassigned) leaves the list on the next load.
        if (code === "TICKET_NOT_FOUND") onGone();
      });
    return () => {
      current = false;
    };
  }, [id, onGone]);

  // The panel opens inside the tapped card: move the reading position to it.
  useEffect(() => {
    heading.current?.focus();
  }, []);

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
        <p role="alert" className="error">
          {error}
        </p>
      )}
      {!detail && !error && (
        <p className="muted" role="status">
          Loading the ticket…
        </p>
      )}
      {detail && <DetailBody detail={detail} />}
    </section>
  );
}

function DetailBody({ detail }: { detail: TicketDetail }) {
  const battery = batteryReading(detail.battery);
  return (
    <dl className="facts">
      <dt>Vehicle</dt>
      <dd>{detail.vehicleIdentifier ?? "Unknown vehicle"}</dd>
      <dt>Location</dt>
      <dd>
        {locationLabel(detail.hub, detail.locationStale, detail.locationAgeSeconds)}
        {detail.locationStale && <span className="badge warn stale">Stale reading</span>}
      </dd>
      <dt>Fault</dt>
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
