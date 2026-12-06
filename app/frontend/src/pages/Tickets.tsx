import { useCallback, useEffect, useState, type FormEvent } from "react";
import { api, ApiError } from "../api";
import { formatTimeLeft, KIND_LABEL, REPAIR_CATEGORIES, STATUS_LABEL, ticketErrorMessage } from "./ticketFormat";

interface Ticket {
  id: string;
  vehicleId: string;
  vehicleIdentifier: string | null;
  kind: string;
  priority: string;
  blocking: boolean;
  faultCategory: string;
  description: string;
  status: string;
  assignee: string | null;
  deadline: string;
  timeLeftSeconds: number | null;
  nearDeadline: boolean | null;
  version: number;
}
interface Vehicle {
  id: string;
  identifier: string;
  state: string;
}
interface Technician {
  subject: string;
  department: string | null;
}

const technicianLabel = (t: Technician) => (t.department ? `${t.department}: ${t.subject}` : t.subject);

/** Operator view of WW-116 (the Maintenance section of the Fleet area): open a ticket and see the unresolved ones, most urgent first, with the time left. */
export function MaintenanceTickets() {
  const [tickets, setTickets] = useState<Ticket[] | null>(null);
  const [loadError, setLoadError] = useState(false);
  const [vehicles, setVehicles] = useState<Vehicle[]>([]);
  const [technicians, setTechnicians] = useState<Technician[]>([]);

  const reload = useCallback(() => {
    api<Ticket[]>("/api/v1/tickets")
      .then((list) => {
        setTickets(list);
        setLoadError(false);
      })
      .catch(() => setLoadError(true));
  }, []);
  useEffect(() => {
    reload();
    api<Vehicle[]>("/api/v1/vehicles")
      .then(setVehicles)
      .catch(() => setVehicles([]));
    api<Technician[]>("/api/v1/technicians")
      .then(setTechnicians)
      .catch(() => setTechnicians([]));
  }, [reload]);

  return (
    <>
      <section className="panel">
        <OpenTicketForm vehicles={vehicles} existing={tickets ?? []} onChanged={reload} />
      </section>
      <section className="panel" aria-labelledby="ticket-list-heading">
        <h2 id="ticket-list-heading">Open tickets</h2>
        <TicketList tickets={tickets} loadError={loadError} technicians={technicians} onChanged={reload} />
      </section>
    </>
  );
}

function OpenTicketForm({
  vehicles,
  existing,
  onChanged,
}: {
  vehicles: Vehicle[];
  existing: Ticket[];
  onChanged: () => void;
}) {
  const [vehicleId, setVehicleId] = useState("");
  const [kind, setKind] = useState("REPAIR");
  const [priority, setPriority] = useState("P2");
  const [category, setCategory] = useState("BRAKES");
  const [blocking, setBlocking] = useState(false);
  const [description, setDescription] = useState("");
  const [message, setMessage] = useState<{ text: string; failed: boolean } | null>(null);

  async function submit(event: FormEvent) {
    event.preventDefault();
    setMessage(null);
    if (!description.trim()) {
      setMessage({ text: "Description is required.", failed: true });
      return;
    }
    try {
      const ticket = await api<Ticket>("/api/v1/tickets", {
        method: "POST",
        body: {
          vehicleId,
          kind,
          priority,
          blocking,
          faultCategory: kind === "REPAIR" ? category : kind,
          description,
        },
      });
      const alreadyKnown = existing.some((t) => t.id === ticket.id);
      setMessage({
        text: alreadyKnown
          ? "This vehicle already has an open ticket for that fault category; the existing ticket is shown."
          : "Ticket opened.",
        failed: false,
      });
      if (!alreadyKnown) setDescription("");
      onChanged();
    } catch (e) {
      setMessage({ text: ticketErrorMessage(e instanceof ApiError ? e.code : undefined), failed: true });
    }
  }

  return (
    <form onSubmit={submit} aria-label="Open a ticket">
      <h2>Open a ticket</h2>
      <div className="form-grid">
        <label>
          Vehicle
          <select value={vehicleId} onChange={(e) => setVehicleId(e.target.value)} required>
            <option value="">Select a vehicle</option>
            {vehicles
              .filter((v) => v.state !== "RETIRED")
              .map((v) => (
                <option key={v.id} value={v.id}>
                  {v.identifier}
                </option>
              ))}
          </select>
        </label>
        <label>
          Kind
          <select value={kind} onChange={(e) => setKind(e.target.value)}>
            {Object.entries(KIND_LABEL).map(([key, label]) => (
              <option key={key} value={key}>
                {label}
              </option>
            ))}
          </select>
        </label>
        <label>
          Priority
          <select value={priority} onChange={(e) => setPriority(e.target.value)}>
            <option value="P1">P1: most urgent</option>
            <option value="P2">P2</option>
            <option value="P3">P3: least urgent</option>
          </select>
        </label>
        {kind === "REPAIR" && (
          <label>
            Fault category
            <select value={category} onChange={(e) => setCategory(e.target.value)}>
              {REPAIR_CATEGORIES.map((c) => (
                <option key={c.key} value={c.key}>
                  {c.label}
                </option>
              ))}
            </select>
          </label>
        )}
      </div>
      <label className="check">
        <input
          type="checkbox"
          checked={blocking}
          onChange={(e) => setBlocking(e.target.checked)}
          aria-describedby="blocking-hint"
        />
        Blocking
      </label>
      <p id="blocking-hint" className="muted hint">
        A blocking ticket takes an available vehicle out of service until it is resolved.
      </p>
      <label>
        Description
        <textarea value={description} onChange={(e) => setDescription(e.target.value)} rows={3} maxLength={2000} />
      </label>
      {message && (
        <p role={message.failed ? "alert" : "status"} className={message.failed ? "error" : "ok"}>
          {message.text}
        </p>
      )}
      <button>Open ticket</button>
    </form>
  );
}

function TicketList({
  tickets,
  loadError,
  technicians,
  onChanged,
}: {
  tickets: Ticket[] | null;
  loadError: boolean;
  technicians: Technician[];
  onChanged: () => void;
}) {
  if (loadError)
    return (
      <p role="alert" className="error">
        The ticket list could not be loaded. Reload the page to try again.
      </p>
    );
  if (tickets === null)
    return (
      <p className="muted" role="status">
        Loading tickets…
      </p>
    );
  if (tickets.length === 0) return <p className="empty">No open tickets</p>;
  return (
    <div className="table-wrap">
      <table aria-label="Open tickets">
        <thead>
          <tr>
            <th scope="col">Vehicle</th>
            <th scope="col">Priority</th>
            <th scope="col">Kind</th>
            <th scope="col">Status</th>
            <th scope="col">Time left</th>
            <th scope="col">Assignee</th>
          </tr>
        </thead>
        <tbody>
          {tickets.map((t) => (
            <TicketRow key={t.id} ticket={t} technicians={technicians} onChanged={onChanged} />
          ))}
        </tbody>
      </table>
    </div>
  );
}

function TicketRow({
  ticket,
  technicians,
  onChanged,
}: {
  ticket: Ticket;
  technicians: Technician[];
  onChanged: () => void;
}) {
  const [technician, setTechnician] = useState("");
  const [error, setError] = useState<string | null>(null);
  const assignable = ticket.status === "OPEN" || ticket.status === "ASSIGNED";

  async function assign() {
    setError(null);
    try {
      await api(`/api/v1/tickets/${ticket.id}/assignee`, {
        method: "PUT",
        body: { technician, version: ticket.version },
      });
      onChanged();
    } catch (e) {
      setError(ticketErrorMessage(e instanceof ApiError ? e.code : undefined));
    }
  }

  return (
    <tr className={ticket.nearDeadline ? "near-deadline" : undefined}>
      <td className="nowrap">{ticket.vehicleIdentifier ?? ticket.vehicleId}</td>
      <td className="nowrap">
        <div className="badges">
          <span className={`badge priority-${ticket.priority.toLowerCase()}`}>{ticket.priority}</span>
          {ticket.blocking && <span className="badge blocking">Blocking</span>}
        </div>
      </td>
      <td>{KIND_LABEL[ticket.kind] ?? ticket.kind}</td>
      <td>{STATUS_LABEL[ticket.status] ?? ticket.status}</td>
      <td data-testid="time-left" className="nowrap">
        {ticket.timeLeftSeconds === null ? "n/a" : formatTimeLeft(ticket.timeLeftSeconds)}
        {ticket.nearDeadline && (
          <div className="badges">
            <span className="badge warn">Near deadline</span>
          </div>
        )}
      </td>
      <td>
        {ticket.assignee && <p className="assignee">{ticket.assignee}</p>}
        {assignable && (
          <div className="assign">
            <select aria-label="Technician" value={technician} onChange={(e) => setTechnician(e.target.value)}>
              <option value="">Select a technician</option>
              {technicians.map((t) => (
                <option key={t.subject} value={t.subject}>
                  {technicianLabel(t)}
                </option>
              ))}
            </select>
            <button type="button" className="secondary" disabled={!technician} onClick={assign}>
              Assign
            </button>
          </div>
        )}
        {error && (
          <p role="alert" className="error">
            {error}
          </p>
        )}
      </td>
    </tr>
  );
}
