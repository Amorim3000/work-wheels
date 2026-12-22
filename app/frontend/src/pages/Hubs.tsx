import { useCallback, useEffect, useState, type FormEvent } from "react";
import { api, ApiError, type FieldError } from "../api";
import { useBusy } from "../useBusy";
import { InfoTip } from "../InfoTip";

/** One hub as the operator API returns it (WW-105, contracts/hubs-rest-api.md). */
export interface Hub {
  id: string;
  organizationId: string;
  name: string;
  location: string;
  latitude: number;
  longitude: number;
  physicalCapacity: number;
  ruleCapacity: number | null;
  effectiveCapacity: number;
  currentCount: number;
  version: number;
  warnings: { code: string; detail: string; sumEffectiveCapacity: number; allocatedVehicles: number }[];
}

interface Org {
  id: string;
  name: string;
  kind: string;
}

const FIELD_LABELS: Record<string, string> = {
  organizationId: "Organization",
  name: "Name",
  location: "Location",
  latitude: "Latitude",
  longitude: "Longitude",
  physicalCapacity: "Physical capacity",
  version: "Version",
};

/** Text for every refusal the hub API can return; the code is kept in brackets for support. */
export function refusalText(code: string): string {
  const text: Record<string, string> = {
    HUB_NAME_TAKEN: "This organization already has a hub with that name.",
    HUB_CAPACITY_BELOW_FLEET: "Refused: the organization's hubs would have fewer places than its allocated vehicles.",
    HUB_CAPACITY_BELOW_OCCUPANCY: "Refused: more vehicles are parked at this hub than the new capacity.",
    HUB_CAPACITY_BELOW_RULE: "Refused: the client's rule capacity for this hub is higher than the new capacity.",
    HUB_VERSION_CONFLICT: "Someone else changed this hub. The list was reloaded: check it and try again.",
    HUB_NOT_FOUND: "This hub no longer exists or is not visible to you.",
    ACCESS_DENIED: "Your role cannot change hubs.",
  };
  return `${text[code] ?? "The request could not be completed."} (${code})`;
}

/** The HUB_MARGIN_LOW warning as text: the change was saved. */
export function warningText(hub: Hub): string | null {
  const w = hub.warnings?.find((x) => x.code === "HUB_MARGIN_LOW");
  return w
    ? `Saved with a warning (HUB_MARGIN_LOW): ${w.sumEffectiveCapacity} places for ${w.allocatedVehicles} allocated vehicles leaves less than the safety margin free.`
    : null;
}

type Result = { ok: boolean; text: string; fields?: FieldError[] };

function failure(e: unknown): Result {
  if (e instanceof ApiError && e.code === "VALIDATION_FAILED")
    return { ok: false, text: "Check the highlighted fields.", fields: e.fields };
  return { ok: false, text: refusalText(e instanceof ApiError ? e.code : "ERROR") };
}

function Message({ result }: { result: Result | null }) {
  if (!result) return null;
  return (
    <div role={result.ok ? "status" : "alert"} className={result.ok ? "ok" : "error"}>
      <p>{result.text}</p>
      {result.fields && result.fields.length > 0 && (
        <ul className="errors">
          {result.fields.map((f) => (
            <li key={f.field + f.message}>
              {FIELD_LABELS[f.field] ?? f.field}: {f.message}
            </li>
          ))}
        </ul>
      )}
    </div>
  );
}

function RegisterHub({
  orgs,
  onSaved,
  initialOrganizationId,
}: {
  orgs: Org[];
  onSaved: () => void;
  initialOrganizationId: string;
}) {
  const empty = { organizationId: "", name: "", location: "", latitude: "", longitude: "", physicalCapacity: "" };
  const [form, setForm] = useState({ ...empty, organizationId: initialOrganizationId });
  const [result, setResult] = useState<Result | null>(null);
  const set = (k: keyof typeof empty) => (e: { target: { value: string } }) =>
    setForm({ ...form, [k]: e.target.value });
  const invalid = (field: string) => result?.fields?.some((f) => f.field === field) || undefined;
  const num = (v: string) => (v.trim() === "" ? undefined : Number(v));
  const [busy, run] = useBusy();

  async function submit(event: FormEvent) {
    event.preventDefault();
    await run(register);
  }

  async function register() {
    setResult(null);
    try {
      const hub = await api<Hub>("/api/v1/hubs", {
        method: "POST",
        body: {
          organizationId: form.organizationId || undefined,
          name: form.name,
          location: form.location,
          latitude: num(form.latitude),
          longitude: num(form.longitude),
          physicalCapacity: num(form.physicalCapacity),
        },
      });
      setResult({ ok: true, text: warningText(hub) ?? `Hub ${hub.name} registered.` });
      setForm(empty);
      onSaved();
    } catch (e) {
      setResult(failure(e));
    }
  }

  return (
    <form className="panel" onSubmit={submit} aria-label="Register a hub" noValidate>
      <h2>Register a hub</h2>
      <label>
        Organization
        <select value={form.organizationId} onChange={set("organizationId")} aria-invalid={invalid("organizationId")}>
          <option value="">Select…</option>
          {orgs
            .filter((o) => o.kind === "CLIENT")
            .map((o) => (
              <option key={o.id} value={o.id}>
                {o.name}
              </option>
            ))}
        </select>
      </label>
      <label>
        Name
        <input value={form.name} onChange={set("name")} aria-invalid={invalid("name")} />
      </label>
      <label>
        Location
        <input value={form.location} onChange={set("location")} aria-invalid={invalid("location")} />
      </label>
      <label>
        Latitude
        <input
          inputMode="decimal"
          value={form.latitude}
          onChange={set("latitude")}
          aria-invalid={invalid("latitude")}
        />
      </label>
      <label>
        Longitude
        <input
          inputMode="decimal"
          value={form.longitude}
          onChange={set("longitude")}
          aria-invalid={invalid("longitude")}
        />
      </label>
      <label>
        Physical capacity
        <input
          inputMode="numeric"
          value={form.physicalCapacity}
          onChange={set("physicalCapacity")}
          aria-invalid={invalid("physicalCapacity")}
        />
      </label>
      <Message result={result} />
      <button aria-disabled={busy}>Register hub</button>
    </form>
  );
}

function CapacityForm({ hub, onSaved }: { hub: Hub; onSaved: () => void }) {
  const [value, setValue] = useState(String(hub.physicalCapacity));
  const [result, setResult] = useState<Result | null>(null);
  // A saved change reloads the list with a new version: show the new capacity, keep the message.
  useEffect(() => setValue(String(hub.physicalCapacity)), [hub.physicalCapacity, hub.version]);
  const [busy, run] = useBusy();
  async function submit(event: FormEvent) {
    event.preventDefault();
    await run(change);
  }
  async function change() {
    setResult(null);
    try {
      const saved = await api<Hub>(`/api/v1/hubs/${hub.id}/capacity`, {
        method: "PUT",
        body: { physicalCapacity: value.trim() === "" ? undefined : Number(value), version: hub.version },
      });
      setResult({
        ok: true,
        text: warningText(saved) ?? `Capacity of ${saved.name} is now ${saved.physicalCapacity}.`,
      });
      onSaved();
    } catch (e) {
      setResult(failure(e));
      if (e instanceof ApiError && e.code === "HUB_VERSION_CONFLICT") onSaved(); // fetch the current version
    }
  }
  return (
    <form onSubmit={submit} aria-label={`Change the capacity of ${hub.name}`} className="inline" noValidate>
      <label>
        New physical capacity for {hub.name}
        <input inputMode="numeric" value={value} onChange={(e) => setValue(e.target.value)} />
      </label>
      <button aria-disabled={busy}>Change capacity</button>
      <Message result={result} />
    </form>
  );
}

/** Operator hub page (WW-105 FR-020): list, register, change physical capacity. */
export function HubsPanel({ orgs, initialOrganizationId = "" }: { orgs: Org[]; initialOrganizationId?: string }) {
  const [hubs, setHubs] = useState<Hub[] | null>(null);
  const [error, setError] = useState<string | null>(null);
  const load = useCallback(() => {
    api<Hub[]>("/api/v1/hubs")
      .then((list) => {
        setHubs(list);
        setError(null);
      })
      .catch((e: unknown) => setError(e instanceof ApiError ? e.code : "NETWORK_ERROR"));
  }, []);
  useEffect(load, [load]);
  const orgName = (id: string) => orgs.find((o) => o.id === id)?.name ?? id;

  return (
    <>
      <section className="panel hubs" aria-labelledby="hubs-title">
        <h2 id="hubs-title">
          <span className="label-row">
            Hubs
            <InfoTip label="About the hub capacity">Places in use against the effective capacity of each hub.</InfoTip>
          </span>
        </h2>
        {error && (
          <p role="alert" className="error">
            Hubs unavailable ({error})
          </p>
        )}
        {hubs && hubs.length === 0 && <p className="muted">No hubs registered yet.</p>}
        {hubs && hubs.length > 0 && (
          <div className="table-wrap" tabIndex={0} role="group" aria-label="Hubs and their capacity">
            {/* Scrolls sideways on a phone: focusable so a keyboard can scroll it (WCAG 2.1.1). */}
            <table>
              <caption className="sr-only">Places in use against the effective capacity of each hub</caption>
              <thead>
                <tr>
                  <th scope="col">Hub</th>
                  <th scope="col">Organization</th>
                  <th scope="col">Location</th>
                  <th scope="col">Vehicles / effective</th>
                  <th scope="col">Physical</th>
                  <th scope="col">Client rule</th>
                </tr>
              </thead>
              <tbody>
                {hubs.map((h) => (
                  <tr key={h.id}>
                    <th scope="row">{h.name}</th>
                    <td>{orgName(h.organizationId)}</td>
                    <td>{h.location}</td>
                    <td>
                      {h.currentCount} / {h.effectiveCapacity}
                    </td>
                    <td>{h.physicalCapacity}</td>
                    <td>{h.ruleCapacity ?? "none"}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
        {hubs && hubs.length > 0 && (
          <div className="capacity-forms">
            <h3>Change physical capacity</h3>
            <div>
              {hubs.map((h) => (
                <CapacityForm key={h.id} hub={h} onSaved={load} />
              ))}
            </div>
          </div>
        )}
      </section>
      <RegisterHub orgs={orgs} onSaved={load} initialOrganizationId={initialOrganizationId} />
    </>
  );
}
