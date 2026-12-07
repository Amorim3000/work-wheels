import { useCallback, useEffect, useState } from "react";
import { api, ApiError } from "../api";
import {
  batteryReading,
  categoryLabel,
  formatDeadline,
  formatTimeLeft,
  groupByHub,
  hubLabel,
  KIND_LABEL,
  STATUS_LABEL,
  ticketErrorMessage,
  type BatteryInfo,
} from "./ticketFormat";

interface MyTicket {
  id: string;
  vehicleIdentifier: string | null;
  hub: string | null;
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
      />
      {openId && <Detail id={openId} onClose={() => setOpenId(null)} onGone={load} />}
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
}: {
  tickets: MyTicket[] | null;
  loadError: boolean;
  grouped: boolean;
  setGrouped: (value: boolean) => void;
  openId: string | null;
  setOpenId: (id: string) => void;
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
  return (
    <>
      <label className="check">
        <input type="checkbox" checked={grouped} onChange={(e) => setGrouped(e.target.checked)} />
        Group by hub
      </label>
      {grouped ? (
        groupByHub(tickets).map((group) => (
          <section key={group.hub ?? "unknown"} aria-label={`Hub ${hubLabel(group.hub)}`}>
            <h3>{hubLabel(group.hub)}</h3>
            <TicketCards tickets={group.tickets} openId={openId} onOpen={setOpenId} />
          </section>
        ))
      ) : (
        <TicketCards tickets={tickets} openId={openId} onOpen={setOpenId} />
      )}
    </>
  );
}

function TicketCards({
  tickets,
  openId,
  onOpen,
}: {
  tickets: MyTicket[];
  openId: string | null;
  onOpen: (id: string) => void;
}) {
  return (
    <ul className="ticket-cards" aria-label="Assigned tickets">
      {tickets.map((t) => {
        const vehicle = t.vehicleIdentifier ?? "Unknown vehicle";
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
              {hubLabel(t.hub)}. {formatTimeLeft(t.timeLeftSeconds)}
              {t.timeLeftSeconds >= 0 ? " left" : ""}
            </p>
            <button
              type="button"
              className="secondary"
              aria-label={`Details for ${vehicle}, ${t.priority}`}
              aria-expanded={openId === t.id}
              onClick={() => onOpen(t.id)}
            >
              Details
            </button>
          </li>
        );
      })}
    </ul>
  );
}

function Detail({ id, onClose, onGone }: { id: string; onClose: () => void; onGone: () => void }) {
  const [detail, setDetail] = useState<TicketDetail | null>(null);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    setDetail(null);
    setError(null);
    api<TicketDetail>(`/api/v1/technician/tickets/${id}`)
      .then(setDetail)
      .catch((e) => {
        const code = e instanceof ApiError ? e.code : undefined;
        setError(ticketErrorMessage(code));
        // A ticket that is no longer yours (reassigned) leaves the list on the next load.
        if (code === "TICKET_NOT_FOUND") onGone();
      });
  }, [id, onGone]);

  return (
    <section className="detail" aria-label="Ticket detail">
      <div className="detail-head">
        <h3>Ticket detail</h3>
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
      <dd>{hubLabel(detail.hub)}</dd>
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
