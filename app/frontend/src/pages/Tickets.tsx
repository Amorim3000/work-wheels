import { ListFilter, Pager, usePagedList } from "./paging";
import { useCallback, useEffect, useState, type FormEvent } from "react";
import { api, ApiError } from "../api";
import { InfoTip } from "../InfoTip";
import {
  assigneeLabel,
  blockingDefault,
  categoryLabel,
  formatDeadline,
  formatTimeLeft,
  KIND_LABEL,
  OPENABLE_KINDS,
  openOutcomeMessage,
  reloadsListAfter,
  rowName,
  selectableVehicles,
  STATUS_LABEL,
  technicianLabel,
  ticketErrorMessage,
} from "./ticketFormat";
import { RecoveryClose, recoveryTripId } from "./recoveryClosure";
import { RelocationForm, relocationLocation, routeText, useRelocations, type Relocation } from "./relocation";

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
  outcome?: string;
  /** WW-118: the overdue trip of a recovery ticket opened by the overdue job. */
  tripId?: string | null;
}
interface Vehicle {
  id: string;
  identifier: string;
  state: string;
}
interface Technician {
  subject: string;
  name: string | null;
  department: string | null;
}
interface Category {
  category: string;
  blocking: boolean;
}

/** Operator view of WW-116 (the Maintenance section of the Fleet area): open a ticket and see the unresolved ones, most urgent first, with the time left. */
export function MaintenanceTickets() {
  const [tickets, setTickets] = useState<Ticket[] | null>(null);
  const [loadError, setLoadError] = useState(false);
  const [vehicles, setVehicles] = useState<Vehicle[]>([]);
  const [technicians, setTechnicians] = useState<Technician[]>([]);
  const [categories, setCategories] = useState<Category[]>([]);
  const [categoriesFailed, setCategoriesFailed] = useState(false);
  const [vehiclesFailed, setVehiclesFailed] = useState(false);
  const [techniciansFailed, setTechniciansFailed] = useState(false);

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
      .then((list) => {
        setVehicles(list);
        setVehiclesFailed(false);
      })
      .catch(() => setVehiclesFailed(true));
    api<Technician[]>("/api/v1/technicians")
      .then((list) => {
        setTechnicians(list);
        setTechniciansFailed(false);
      })
      .catch(() => setTechniciansFailed(true));
    api<Category[]>("/api/v1/tickets/categories")
      .then((list) => {
        setCategories(list);
        setCategoriesFailed(false);
      })
      .catch(() => setCategoriesFailed(true));
  }, [reload]);

  return (
    <>
      <section className="panel" aria-labelledby="ticket-list-heading">
        <h2 id="ticket-list-heading">Open tickets</h2>
        <TicketList
          tickets={tickets}
          loadError={loadError}
          technicians={technicians}
          techniciansFailed={techniciansFailed}
          onChanged={reload}
        />
      </section>
      <div className="split ops-forms">
        <section className="panel">
          <OpenTicketForm
            vehicles={vehicles}
            categories={categories}
            categoriesFailed={categoriesFailed}
            vehiclesFailed={vehiclesFailed}
            onChanged={reload}
          />
        </section>
        <section className="panel">
          <RelocationForm onChanged={reload} />
        </section>
      </div>
    </>
  );
}

function OpenTicketForm({
  vehicles,
  categories,
  categoriesFailed,
  vehiclesFailed,
  onChanged,
}: {
  vehicles: Vehicle[];
  categories: Category[];
  categoriesFailed: boolean;
  vehiclesFailed: boolean;
  onChanged: () => void;
}) {
  const [vehicleId, setVehicleId] = useState("");
  const [kind, setKind] = useState("REPAIR");
  const [priority, setPriority] = useState("P2");
  const [category, setCategory] = useState("");
  const [blockingChoice, setBlockingChoice] = useState<boolean | null>(null);
  const [submitting, setSubmitting] = useState(false);
  const [description, setDescription] = useState("");
  const [message, setMessage] = useState<{ text: string; failed: boolean } | null>(null);

  const effectiveCategory = category || categories[0]?.category || "";
  // The category suggests Blocking; the operator's choice stays until the category or kind changes or a ticket is saved.
  const blocking = blockingChoice ?? blockingDefault(kind, effectiveCategory, categories);

  async function submit(event: FormEvent) {
    event.preventDefault();
    if (submitting) return;
    setMessage(null);
    if (!description.trim()) {
      setMessage({ text: "Description is required.", failed: true });
      return;
    }
    setSubmitting(true);
    try {
      const ticket = await api<Ticket>("/api/v1/tickets", {
        method: "POST",
        body: {
          vehicleId,
          kind,
          priority,
          blocking,
          faultCategory: kind === "REPAIR" ? effectiveCategory : kind,
          description,
        },
      });
      setMessage({ text: openOutcomeMessage(ticket.outcome), failed: false });
      if (ticket.outcome !== "EXISTING") setDescription("");
      // The next ticket starts from the category's default again, not from this ticket's choice.
      setBlockingChoice(null);
      onChanged();
    } catch (e) {
      const code = e instanceof ApiError ? e.code : undefined;
      setMessage({ text: ticketErrorMessage(code), failed: true });
      // The ticket is stored even when the vehicle could not be blocked, so the list must show it.
      if (reloadsListAfter(code)) onChanged();
    } finally {
      setSubmitting(false);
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
            {selectableVehicles(vehicles).map((v) => (
              <option key={v.id} value={v.id}>
                {v.identifier}
              </option>
            ))}
          </select>
        </label>
        <label>
          Kind
          <select
            value={kind}
            onChange={(e) => {
              setKind(e.target.value);
              setBlockingChoice(null);
            }}
          >
            {OPENABLE_KINDS.map((key) => (
              <option key={key} value={key}>
                {KIND_LABEL[key]}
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
            <select
              value={category || categories[0]?.category || ""}
              onChange={(e) => {
                setCategory(e.target.value);
                setBlockingChoice(null);
              }}
            >
              {categories.map((c) => (
                <option key={c.category} value={c.category}>
                  {categoryLabel(c.category)}
                </option>
              ))}
            </select>
          </label>
        )}
      </div>
      <div className="label-row">
        <label className="check">
          <input type="checkbox" checked={blocking} onChange={(e) => setBlockingChoice(e.target.checked)} />
          Blocking
        </label>
        <InfoTip label="About out-of-service tickets">
          A blocking ticket takes an available vehicle out of service until it is resolved.
        </InfoTip>
      </div>
      <label>
        Description
        <textarea value={description} onChange={(e) => setDescription(e.target.value)} rows={3} maxLength={2000} />
      </label>
      {vehiclesFailed && (
        <p role="alert" className="error">
          The vehicles could not be loaded. Reload the page to try again.
        </p>
      )}
      {categoriesFailed && kind === "REPAIR" && (
        <p role="alert" className="error">
          The fault categories could not be loaded. Reload the page to try again.
        </p>
      )}
      {message && (
        <p role={message.failed ? "alert" : "status"} className={message.failed ? "error" : "ok"}>
          {message.text}
        </p>
      )}
      <button disabled={submitting || (kind === "REPAIR" && categories.length === 0)}>Open ticket</button>
    </form>
  );
}

function TicketList({
  tickets,
  loadError,
  technicians,
  techniciansFailed,
  onChanged,
}: {
  tickets: Ticket[] | null;
  loadError: boolean;
  technicians: Technician[];
  techniciansFailed: boolean;
  onChanged: () => void;
}) {
  const relocations = useRelocations(tickets);
  const list = usePagedList(tickets ?? [], (t) => t.vehicleIdentifier ?? t.vehicleId);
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
    <>
      {techniciansFailed && (
        <p role="alert" className="error">
          The technicians could not be loaded, so tickets cannot be assigned. Reload the page to try again.
        </p>
      )}
      <ListFilter label="Filter by vehicle" value={list.query} onChange={list.setQuery} />
      {list.matching === 0 && <p className="muted">No ticket matches this vehicle.</p>}
      {list.matching > 0 && (
        <div className="table-wrap">
          {/* WW-243: below 520 px each row is a card; the roles keep it a table for screen readers. */}
          <table aria-label="Open tickets" className="stack-table" role="table">
            <thead role="rowgroup">
              <tr role="row">
                <th scope="col" role="columnheader">
                  Vehicle
                </th>
                <th scope="col" role="columnheader">
                  Priority
                </th>
                <th scope="col" role="columnheader">
                  Kind
                </th>
                <th scope="col" role="columnheader">
                  Status
                </th>
                <th scope="col" role="columnheader">
                  Deadline
                </th>
                <th scope="col" role="columnheader">
                  Time left
                </th>
                <th scope="col" role="columnheader">
                  Assignee
                </th>
              </tr>
            </thead>
            <tbody role="rowgroup">
              {list.rows.map((t) => (
                <TicketRow
                  key={t.id}
                  ticket={t}
                  relocation={relocations[t.id]}
                  technicians={technicians}
                  onChanged={onChanged}
                />
              ))}
            </tbody>
          </table>
        </div>
      )}
      <Pager
        label="Ticket pages"
        page={list.page}
        pages={list.pages}
        total={list.matching}
        noun="tickets"
        onChange={list.setPage}
      />
    </>
  );
}

function TicketRow({
  ticket,
  relocation,
  technicians,
  onChanged,
}: {
  ticket: Ticket;
  relocation?: Relocation | null;
  technicians: Technician[];
  onChanged: () => void;
}) {
  const [technician, setTechnician] = useState("");
  const [error, setError] = useState<string | null>(null);
  const [assigning, setAssigning] = useState(false);
  const assignable = ticket.status === "OPEN" || ticket.status === "ASSIGNED";
  const name = rowName(ticket.vehicleIdentifier ?? ticket.vehicleId, ticket.kind, ticket.faultCategory);
  const overdueTrip = recoveryTripId(ticket.kind, ticket.tripId);

  async function assign() {
    if (assigning) return;
    setError(null);
    setAssigning(true);
    try {
      await api(`/api/v1/tickets/${ticket.id}/assignee`, {
        method: "PUT",
        body: { technician, version: ticket.version },
      });
      onChanged();
    } catch (e) {
      const code = e instanceof ApiError ? e.code : undefined;
      setError(ticketErrorMessage(code));
      // The row holds the version it was loaded with: reload so the next try is not refused again.
      if (reloadsListAfter(code)) onChanged();
    } finally {
      setAssigning(false);
    }
  }

  return (
    <tr className={ticket.nearDeadline ? "near-deadline" : undefined} role="row">
      <td className="nowrap stack-title" role="cell">
        {ticket.vehicleIdentifier ?? ticket.vehicleId}
      </td>
      <td className="nowrap" role="cell" data-label="Priority">
        <div className="badges">
          <span className={`badge priority-${ticket.priority.toLowerCase()}`}>{ticket.priority}</span>
          {ticket.blocking && <span className="badge blocking">Blocking</span>}
        </div>
      </td>
      <td role="cell" data-label="Kind">
        {KIND_LABEL[ticket.kind] ?? ticket.kind}
        {ticket.kind === "REPAIR" && <div className="muted">{categoryLabel(ticket.faultCategory)}</div>}
        {relocation && (
          <div className="muted">
            {routeText(relocation)}
            <br />
            {relocationLocation(relocation)}
          </div>
        )}
        {overdueTrip && (
          <RecoveryClose
            tripId={overdueTrip}
            vehicleName={ticket.vehicleIdentifier ?? ticket.vehicleId}
            onClosed={onChanged}
          />
        )}
      </td>
      <td role="cell" data-label="Status">
        {STATUS_LABEL[ticket.status] ?? ticket.status}
      </td>
      <td className="nowrap" role="cell" data-label="Deadline">
        <time dateTime={ticket.deadline}>{formatDeadline(ticket.deadline)}</time>
      </td>
      <td data-testid="time-left" className="nowrap" role="cell" data-label="Time left">
        {ticket.timeLeftSeconds === null ? "n/a" : formatTimeLeft(ticket.timeLeftSeconds)}
        {ticket.nearDeadline && (
          <div className="badges">
            <span className="badge warn">Near deadline</span>
          </div>
        )}
      </td>
      <td role="cell" data-label="Assignee">
        {ticket.assignee && <p className="assignee">{assigneeLabel(ticket.assignee, technicians)}</p>}
        {assignable && (
          <div className="assign">
            <select
              aria-label={`Technician for ${name}`}
              value={technician}
              onChange={(e) => setTechnician(e.target.value)}
            >
              <option value="">Select a technician</option>
              {technicians.map((t) => (
                <option key={t.subject} value={t.subject}>
                  {technicianLabel(t)}
                </option>
              ))}
            </select>
            <button
              type="button"
              className="secondary"
              aria-label={`Assign technician to ${name}`}
              disabled={!technician || assigning}
              onClick={assign}
            >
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
