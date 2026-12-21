import { ListFilter, Pager, usePagedList } from "./paging";
import { useEffect, useId, useRef, useState, type FormEvent } from "react";
import { InfoTip } from "../InfoTip";
import { api, ApiError, type FieldError } from "../api";

// Fleet inventory (US05 / WW-25): Fleet Managers register, edit and list vehicles; Client Managers only list the vehicles
// of their organization (the backend scopes the list). The rules (identifier, type, attributes, version) are the
// backend's; the form mirrors them only to give early feedback.

export interface Vehicle {
  id: string;
  identifier: string;
  type: string;
  state: string;
  active: boolean;
  attributes: Record<string, string>;
  organizationId: string | null;
  currentHubId?: string | null;
  version: number;
}

export const VEHICLE_TYPES: Record<string, string> = { ELECTRIC_BIKE: "Electric bike", CARGO_BIKE: "Cargo bike" };
const MODEL = "model";
const MAX_ATTRIBUTES = 20;

/**
 * Browser-side format rules, spread onto the inputs. They mirror the backend (vehicle contract H5, H6) for early feedback and
 * must never be looser than it; they are stricter only on purpose (surrounding spaces, which the backend trims, are
 * refused). `Vehicles.test.ts` checks both directions against the contract.
 */
export const INPUT_RULES = {
  identifier: {
    minLength: 3,
    maxLength: 64,
    pattern: "[A-Za-z0-9][A-Za-z0-9._\\-]*",
    title: "3 to 64 characters: letters, digits, '.', '_' or '-', starting with a letter or digit",
  },
  detailName: {
    maxLength: 32,
    pattern: "[a-z][a-z0-9_]*",
    title: "Lowercase letters, digits or '_', starting with a letter (at most 32)",
  },
};

/** Common optional details, offered as name suggestions; the value is the example shown as placeholder. */
export const COMMON_DETAILS: Record<string, string> = {
  colour: "teal",
  battery_wh: "500",
  serial_number: "WB-2026-00042",
  frame_size: "M",
  max_load_kg: "100",
  purchase_date: "2026-03-15",
};

const MESSAGES: Record<string, string> = {
  VEHICLE_IDENTIFIER_TAKEN: "A vehicle with this identifier already exists.",
  VALIDATION_FAILED: "Check the form:",
  VEHICLE_VERSION_CONFLICT: "Someone else changed this vehicle in the meantime. The list was reloaded; open it again.",
  VEHICLE_TYPE_LOCKED: "The type can only change while the vehicle is available.",
  VEHICLE_NOT_EDITABLE: "Retired vehicles cannot be edited.",
  VEHICLE_NOT_FOUND: "This vehicle no longer exists.",
  VEHICLE_HAS_UNRESOLVED_TICKETS:
    "This vehicle still has unresolved maintenance tickets. Resolve them before confirming the removal.",
  ACCESS_DENIED: "You are not allowed to change vehicles.",
};
const LOAD_MESSAGES: Record<string, string> = {
  ACCESS_DENIED: "You are not allowed to see vehicles: your account has no fleet or client organization role.",
};

/** A table entry only when the key is the table's own: names such as `constructor` must not reach the prototype. */
const own = <T,>(table: Record<string, T>, key: string): T | undefined =>
  Object.hasOwn(table, key) ? table[key] : undefined;

const label = (text: string) => text.charAt(0) + text.slice(1).toLowerCase().replace(/_/g, " ");

/**
 * The lifecycle operations (WW-91). `allowed` mirrors the backend's matrix so that no button leads to a certain refusal;
 * the backend stays the authority.
 */
const ACTIONS = [
  {
    path: "activate",
    button: "Activate",
    done: "activated",
    explain: "Its state does not change: a vehicle in maintenance stays in maintenance.",
    allowed: (v: Vehicle) => v.state !== "RETIRED" && !v.active,
  },
  {
    path: "deactivate",
    button: "Deactivate",
    done: "deactivated",
    explain: "It is taken out of service. Its state, organization and hub do not change.",
    allowed: (v: Vehicle) => v.state !== "RETIRED" && v.state !== "IN_USE" && v.active,
  },
  {
    path: "retire",
    button: "Retire",
    done: "retired",
    explain:
      "Retiring cannot be undone. The vehicle keeps its organization and hub until its physical removal is confirmed.",
    allowed: (v: Vehicle) => v.state === "AVAILABLE" || v.state === "MAINTENANCE",
  },
  {
    path: "confirm-removal",
    button: "Confirm removal",
    done: "removed from its organization",
    explain:
      "Confirm only after the vehicle has physically left. It loses its organization and hub and frees its place.",
    allowed: (v: Vehicle) => v.state === "RETIRED" && !!(v.organizationId || v.currentHubId),
  },
] as const;
type Action = (typeof ACTIONS)[number];

function refusal(e: unknown): string {
  const code = e instanceof ApiError ? e.code : "ERROR";
  if (e instanceof ApiError && code === "VEHICLE_LIFECYCLE_CONFLICT") {
    const state = String(e.problem.currentState ?? "")
      .toLowerCase()
      .replace(/_/g, " ");
    return `Not possible: it is ${state} and ${e.problem.active ? "active" : "inactive"}.`;
  }
  return own(MESSAGES, code) ?? "The vehicle could not be changed.";
}

function ConfirmAction({
  vehicle,
  action,
  busy,
  onConfirm,
  onCancel,
}: {
  vehicle: Vehicle;
  action: Action;
  busy: boolean;
  onConfirm: () => void;
  onCancel: () => void;
}) {
  const heading = useRef<HTMLHeadingElement>(null);
  const id = useId();
  useEffect(() => heading.current?.focus(), []);
  const title = `${action.button} ${vehicle.identifier}?`;
  return (
    <div className="panel" role="group" aria-labelledby={id}>
      <h2 id={id} ref={heading} tabIndex={-1}>
        {title}
      </h2>
      <p>{action.explain}</p>
      <div className="actions">
        {/* Retiring cannot be undone: its confirmation reads as destructive. */}
        <button className={action.path === "retire" ? "danger" : undefined} onClick={onConfirm} disabled={busy}>
          {action.button}
        </button>
        <button type="button" className="secondary" onClick={onCancel} disabled={busy}>
          Cancel
        </button>
      </div>
    </div>
  );
}

type Row = { id: number; key: string; value: string };
let nextRowId = 0;
const newRow = (key = "", value = ""): Row => ({ id: nextRowId++, key, value });
/** Backend codes that mean the vehicle changed on the server since the form opened: the editor is stale. */
const STALE = new Set(["VEHICLE_VERSION_CONFLICT", "VEHICLE_NOT_FOUND", "VEHICLE_TYPE_LOCKED", "VEHICLE_NOT_EDITABLE"]);

/** The extra attributes (everything except the required model) as editable rows. */
const rowsOf = (attributes: Record<string, string>): Row[] =>
  Object.entries(attributes)
    .filter(([k]) => k !== MODEL)
    .map(([key, value]) => newRow(key, value));

/** Client-side checks the inputs cannot express: duplicate names and the reserved `model`. */
function rowProblems(rows: Row[]): string[] {
  const seen = new Set<string>();
  const problems: string[] = [];
  for (const { key } of rows) {
    if (key === MODEL) problems.push("The model has its own field; do not add it as an additional detail.");
    else if (seen.has(key)) problems.push(`The detail "${key}" appears more than once.`);
    seen.add(key);
  }
  return problems;
}

function VehicleForm({
  vehicle,
  knownDetails = [],
  onSaved,
  onCancel,
  onConflict,
  onSubmitStart,
  onBusyChange,
}: {
  vehicle?: Vehicle;
  knownDetails?: string[];
  onSaved: (v: Vehicle, created: boolean) => void;
  onCancel?: () => void;
  onConflict?: (v: Vehicle, message: string) => void;
  onSubmitStart?: () => void;
  /** Told when a save starts and when it ends (also if the form goes away), so the page can hold other editors meanwhile. */
  onBusyChange?: (busy: boolean) => void;
}) {
  const editing = !!vehicle;
  const [identifier, setIdentifier] = useState(vehicle?.identifier ?? "");
  const [type, setType] = useState(vehicle?.type ?? Object.keys(VEHICLE_TYPES)[0]);
  const [model, setModel] = useState(vehicle?.attributes[MODEL] ?? "");
  const [rows, setRows] = useState<Row[]>(vehicle ? rowsOf(vehicle.attributes) : []);
  const [error, setError] = useState<{ text: string; fields: FieldError[] } | null>(null);
  const [busy, setBusy] = useState(false);
  const typeLocked = editing && vehicle.state !== "AVAILABLE";
  const heading = useRef<HTMLHeadingElement>(null);
  const suggestionsId = useId();
  // Common names first, then any other name already used in the fleet; names already in the form are not offered again.
  const suggestions = [...new Set([...Object.keys(COMMON_DETAILS), ...knownDetails])].filter(
    (name) => name !== MODEL && !rows.some((r) => r.key === name),
  );
  // An opened editor takes the focus, so keyboard and screen-reader users know where it appeared.
  useEffect(() => {
    if (editing) heading.current?.focus();
  }, [editing]);
  useEffect(() => {
    if (!busy) return;
    onBusyChange?.(true);
    return () => onBusyChange?.(false);
  }, [busy]); // only the save starts and ends the busy period, not a new callback identity

  const setRow = (id: number, change: Partial<Row>) =>
    setRows((current) => current.map((r) => (r.id === id ? { ...r, ...change } : r)));

  async function submit(event: FormEvent) {
    event.preventDefault();
    onSubmitStart?.();
    const problems = rowProblems(rows);
    if (problems.length) {
      setError({ text: MESSAGES.VALIDATION_FAILED, fields: problems.map((message) => ({ field: "", message })) });
      return;
    }
    setError(null);
    setBusy(true);
    const attributes = Object.fromEntries([[MODEL, model], ...rows.map((r) => [r.key, r.value])]);
    try {
      const saved = editing
        ? await api<Vehicle>(`/api/v1/vehicles/${vehicle.id}`, {
            method: "PUT",
            body: { type, attributes, version: vehicle.version },
          })
        : await api<Vehicle>("/api/v1/vehicles", { method: "POST", body: { identifier, type, attributes } });
      onSaved(saved, !editing);
      if (!editing) {
        setIdentifier("");
        setType(Object.keys(VEHICLE_TYPES)[0]);
        setModel("");
        setRows([]);
      }
    } catch (e) {
      const code = e instanceof ApiError ? e.code : "ERROR";
      const text = own(MESSAGES, code) ?? "The vehicle could not be saved.";
      if (editing && STALE.has(code)) onConflict?.(vehicle, text);
      else setError({ text, fields: e instanceof ApiError ? e.fields : [] });
    } finally {
      setBusy(false);
    }
  }

  const title = editing ? `Edit ${vehicle.identifier}` : "Register a vehicle";
  return (
    <form className="panel" onSubmit={submit} aria-label={title}>
      <h2 ref={heading} tabIndex={-1}>
        {title}
      </h2>
      <label>
        Identifier
        <input
          value={identifier}
          onChange={(e) => setIdentifier(e.target.value)}
          disabled={editing}
          required
          {...INPUT_RULES.identifier}
        />
      </label>
      {editing && <p className="muted hint">The identifier cannot be changed.</p>}
      <label>
        Type
        <select value={type} onChange={(e) => setType(e.target.value)} disabled={typeLocked}>
          {Object.entries(VEHICLE_TYPES).map(([value, text]) => (
            <option key={value} value={value}>
              {text}
            </option>
          ))}
        </select>
      </label>
      {typeLocked && <p className="muted hint">The type can only change while the vehicle is available.</p>}
      <label>
        Model
        <input value={model} onChange={(e) => setModel(e.target.value)} required maxLength={80} />
      </label>
      <fieldset className="attributes">
        <legend>Additional details (optional)</legend>
        <p className="muted hint-block">
          Extra information as name and value, for example <code>colour</code> → <code>teal</code>,{" "}
          <code>battery_wh</code> → <code>500</code>, <code>serial_number</code> → <code>WB-2026-00042</code> or{" "}
          <code>max_load_kg</code> → <code>100</code>. Start typing a name to see suggestions.
        </p>
        <datalist id={suggestionsId}>
          {suggestions.map((name) => (
            <option key={name} value={name} />
          ))}
        </datalist>
        {rows.map((row, i) => (
          <div className="attribute" key={row.id}>
            <label>
              Name
              <input
                value={row.key}
                list={suggestionsId}
                placeholder="e.g. colour"
                onChange={(e) => setRow(row.id, { key: e.target.value })}
                required
                {...INPUT_RULES.detailName}
              />
            </label>
            <label>
              Value
              <input
                value={row.value}
                placeholder={own(COMMON_DETAILS, row.key) ? `e.g. ${own(COMMON_DETAILS, row.key)}` : undefined}
                onChange={(e) => setRow(row.id, { value: e.target.value })}
                maxLength={120}
              />
            </label>
            <button
              type="button"
              className="secondary"
              aria-label={`Remove detail ${row.key || i + 1}`}
              onClick={() => setRows(rows.filter((r) => r.id !== row.id))}
            >
              Remove
            </button>
          </div>
        ))}
        <button
          type="button"
          className="secondary"
          disabled={rows.length >= MAX_ATTRIBUTES - 1}
          onClick={() => setRows([...rows, newRow()])}
        >
          Add detail
        </button>
      </fieldset>
      {error && (
        <div role="alert" className="error">
          <p>{error.text}</p>
          {error.fields.length > 0 && (
            <ul className="errors">
              {error.fields.map((f, i) => (
                <li key={i}>{f.field ? `${f.field.replace(/^attributes\./, "")}: ${f.message}` : f.message}</li>
              ))}
            </ul>
          )}
        </div>
      )}
      <div className="actions">
        <button disabled={busy}>{editing ? "Save changes" : "Save vehicle"}</button>
        {onCancel && (
          <button type="button" className="secondary" onClick={onCancel} disabled={busy}>
            Cancel
          </button>
        )}
      </div>
    </form>
  );
}

function VehicleTable({
  vehicles,
  orgName,
  onEdit,
  onAction,
  editLocked = false,
}: {
  vehicles: Vehicle[];
  orgName?: (id: string | null) => string;
  onEdit?: (v: Vehicle) => void;
  onAction?: (v: Vehicle, action: Action) => void;
  editLocked?: boolean;
}) {
  const list = usePagedList(vehicles, (v) => v.identifier);
  if (vehicles.length === 0) return <p className="muted">No vehicles yet.</p>;
  return (
    <>
      <ListFilter label="Filter by identifier" value={list.query} onChange={list.setQuery} />
      {list.matching === 0 && <p className="muted">No vehicle matches this identifier.</p>}
      {list.matching > 0 && (
        <div className="table-wrap">
          {/* WW-243: below 520 px each row is a card. display:block drops table semantics in some browsers, so the roles are explicit. */}
          <table className="table stack-table" role="table">
            <thead role="rowgroup">
              <tr role="row">
                <th role="columnheader">Identifier</th>
                <th role="columnheader">Type</th>
                <th role="columnheader">Model</th>
                <th role="columnheader">State</th>
                <th role="columnheader">Activation status</th>
                {orgName && <th role="columnheader">Organization</th>}
                {onEdit && (
                  <th role="columnheader">
                    <span className="sr-only">Actions</span>
                  </th>
                )}
              </tr>
            </thead>
            <tbody role="rowgroup">
              {list.rows.map((v) => (
                <tr key={v.id} role="row">
                  <td role="cell" className="stack-title">
                    {v.identifier}
                  </td>
                  <td role="cell" data-label="Type">
                    {own(VEHICLE_TYPES, v.type) ?? label(v.type)}
                  </td>
                  <td role="cell" data-label="Model" className="can-wrap">
                    {v.attributes[MODEL]}
                  </td>
                  <td role="cell" data-label="State">
                    <span className={`badge state-${v.state.toLowerCase()}`}>{label(v.state)}</span>
                  </td>
                  <td role="cell" data-label="Activation status">
                    {v.active ? "Active" : "Inactive"}
                  </td>
                  {orgName && (
                    <td role="cell" data-label="Organization" className="can-wrap">
                      {orgName(v.organizationId)}
                    </td>
                  )}
                  {onEdit && (
                    <td role="cell" className="stack-actions">
                      <div className="row-actions">
                        {v.state !== "RETIRED" && (
                          <button
                            className="secondary small"
                            aria-label={`Edit ${v.identifier}`}
                            onClick={() => onEdit(v)}
                            disabled={editLocked}
                          >
                            Edit
                          </button>
                        )}
                        {ACTIONS.filter((action) => action.allowed(v)).map((action) => (
                          <button
                            key={action.path}
                            className={action.path === "retire" ? "secondary small danger-text" : "secondary small"}
                            aria-label={`${action.button} ${v.identifier}`}
                            onClick={() => onAction?.(v, action)}
                            disabled={editLocked}
                          >
                            {action.button}
                          </button>
                        ))}
                      </div>
                    </td>
                  )}
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
      <Pager
        label="Vehicle pages"
        page={list.page}
        pages={list.pages}
        total={list.matching}
        noun="vehicles"
        onChange={list.setPage}
      />
    </>
  );
}

/** Vehicle inventory panel. `canManage` adds registration and editing (Fleet Manager); without it the list is read-only. */
export function VehicleInventory({
  canManage = false,
  orgs = [],
  orgsError = null,
  onSavingChange,
}: {
  canManage?: boolean;
  orgs?: { id: string; name: string }[];
  /** Set when the organization list could not be read: allocated vehicles then show `Unavailable`, not a guess. */
  orgsError?: string | null;
  /** Told when the first save starts and when the last one ends, so the page can hold its navigation meanwhile. */
  onSavingChange?: (saving: boolean) => void;
}) {
  const [vehicles, setVehicles] = useState<Vehicle[] | null>(null);
  const [loadError, setLoadError] = useState<string | null>(null);
  const [editing, setEditing] = useState<Vehicle | null>(null);
  const [notice, setNotice] = useState<{ ok: boolean; text: string } | null>(null);
  const [registering, setRegistering] = useState(false);
  // Saves in flight. While one runs, no editor can be switched or cancelled, so its answer (saved, conflict or error)
  // always reaches a form that is still on screen.
  const [saving, setSaving] = useState(0);
  const busyChange = (busy: boolean) => setSaving((n) => n + (busy ? 1 : -1));
  const [pending, setPending] = useState<{ vehicle: Vehicle; action: Action } | null>(null);
  const isSaving = saving > 0;
  useEffect(() => {
    if (!isSaving) return;
    onSavingChange?.(true);
    return () => onSavingChange?.(false);
  }, [isSaving]); // only the saves start and end the period, not a new callback identity

  const reload = () => {
    api<Vehicle[]>("/api/v1/vehicles")
      .then((list) => {
        setVehicles(list); // already ordered by identifier (vehicle contract)
        setLoadError(null);
      })
      .catch((e) => {
        const code = e instanceof ApiError ? e.code : "NETWORK_ERROR";
        setLoadError(own(LOAD_MESSAGES, code) ?? `The vehicle list is unavailable (${code}).`);
      });
  };
  useEffect(reload, []);

  const knownDetails = [...new Set((vehicles ?? []).flatMap((v) => Object.keys(v.attributes)))].sort();
  const orgName = (id: string | null) =>
    !id ? "Unallocated" : orgsError ? "Unavailable" : (orgs.find((o) => o.id === id)?.name ?? "Allocated");

  // Only the editor of the saved vehicle closes: a registration can finish while another vehicle is being edited.
  const closeEditorOf = (vehicleId: string) => setEditing((current) => (current?.id === vehicleId ? null : current));

  function saved(v: Vehicle, created: boolean) {
    closeEditorOf(v.id);
    if (created) setRegistering(false);
    // The answer is the stored vehicle (new version included): show it at once, so editing it again before the reload
    // lands neither shows the old data nor sends the old version.
    else setVehicles((list) => list && list.map((x) => (x.id === v.id ? v : x)));
    setNotice({
      ok: true,
      text: created ? `Vehicle ${v.identifier} registered (inactive).` : `Vehicle ${v.identifier} updated.`,
    });
    reload();
  }
  function conflict(v: Vehicle, text: string) {
    closeEditorOf(v.id);
    setNotice({ ok: false, text: `${v.identifier}: ${text}` });
    reload();
  }

  async function run({ vehicle, action }: { vehicle: Vehicle; action: Action }) {
    busyChange(true);
    try {
      const changed = await api<Vehicle>(`/api/v1/vehicles/${vehicle.id}/${action.path}`, {
        method: "POST",
        body: { version: vehicle.version },
      });
      setVehicles((list) => list && list.map((x) => (x.id === changed.id ? changed : x)));
      setNotice({ ok: true, text: `Vehicle ${vehicle.identifier} ${action.done}.` });
    } catch (e) {
      setNotice({ ok: false, text: `${vehicle.identifier}: ${refusal(e)}` });
    } finally {
      // An editor of this vehicle now holds an old version.
      closeEditorOf(vehicle.id);
      setPending(null);
      busyChange(false);
      reload();
    }
  }

  return (
    <>
      {/* Kept mounted while hidden or while a vehicle is edited, so a half-filled registration is not lost. */}
      {canManage && (
        <div hidden={!registering}>
          <VehicleForm
            knownDetails={knownDetails}
            onSaved={saved}
            onCancel={() => setRegistering(false)}
            onSubmitStart={() => setNotice(null)}
            onBusyChange={busyChange}
          />
        </div>
      )}
      <section className="panel" aria-label="Vehicles">
        <div className="panel-head">
          <div className="head-title">
            <h2>Inventory{vehicles ? ` (${vehicles.length})` : ""}</h2>
            {canManage && (
              <InfoTip label="About new vehicles">
                New vehicles are registered inactive. Activate them when they are ready, and allocate them to client
                organizations in Allocation.
              </InfoTip>
            )}
          </div>
          {canManage && !registering && (
            <button
              onClick={() => {
                setNotice(null);
                setRegistering(true);
              }}
            >
              Register vehicle
            </button>
          )}
        </div>
        {loadError && (
          <p role="alert" className="error">
            {loadError}
          </p>
        )}
        {notice && (
          <p role={notice.ok ? "status" : "alert"} className={notice.ok ? "ok" : "error"}>
            {notice.text}
          </p>
        )}
        {vehicles && (
          <VehicleTable
            vehicles={vehicles}
            orgName={canManage ? orgName : undefined}
            onEdit={
              canManage
                ? (v) => {
                    setNotice(null);
                    setEditing(v);
                  }
                : undefined
            }
            onAction={(vehicle, action) => {
              setNotice(null);
              setPending({ vehicle, action });
            }}
            editLocked={isSaving}
          />
        )}
      </section>
      {canManage && pending && (
        <ConfirmAction
          key={`${pending.vehicle.id}-${pending.action.path}`}
          vehicle={pending.vehicle}
          action={pending.action}
          busy={isSaving}
          onConfirm={() => run(pending)}
          onCancel={() => setPending(null)}
        />
      )}
      {canManage && editing && (
        <VehicleForm
          knownDetails={knownDetails}
          key={editing.id}
          vehicle={editing}
          onSaved={saved}
          onCancel={() => setEditing(null)}
          onConflict={conflict}
          onSubmitStart={() => setNotice(null)}
          onBusyChange={busyChange}
        />
      )}
    </>
  );
}
