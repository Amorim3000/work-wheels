import { useCallback, useEffect, useRef, useState, type FormEvent } from "react";
import { api, ApiError } from "../api";

/** WW-13: allocate a number of pool vehicles to a client organization (the system picks them). */

interface Org {
  id: string;
  name: string;
  kind: string;
}

/** What the decision rests on, always for one organization: never shown for another. */
interface Figures {
  organizationId: string;
  allocated: number;
  places: number;
  hubs: number;
  available: number;
}

interface Allocated {
  allocatedCount: number;
  allocatedVehiclesTotal: number;
  warnings: { code: string; sumEffectiveCapacity: number; allocatedVehicles: number }[];
}

type Result = { ok: boolean; text: string };

const plural = (n: number, noun: string) => `${n} ${noun}${n === 1 ? "" : "s"}`;

function refusal(e: unknown, organization: string): string {
  if (!(e instanceof ApiError) || e.status >= 500)
    return `The outcome is unknown. Check the allocated vehicles before trying again. (${
      e instanceof ApiError ? e.code : "NETWORK_ERROR"
    })`;
  const p = e.problem;
  const text: Record<string, string> = {
    INSUFFICIENT_VEHICLES: `Nothing was allocated: only ${p.available} vehicles can be allocated.`,
    HUB_CAPACITY_BELOW_FLEET: `Nothing was allocated: ${organization}'s hubs have ${p.sumEffectiveCapacity} places and it already has ${p.allocatedVehicles} vehicles.`,
    ALLOCATION_CHANGED: `Nothing was allocated: ${organization} now has ${p.allocatedVehicles} allocated vehicles. Check the figures and submit again.`,
    VALIDATION_FAILED: "Enter a whole number from 1 to 1000.",
    ORGANIZATION_NOT_FOUND: "This organization no longer exists.",
    ACCESS_DENIED: "Your role cannot allocate vehicles.",
  };
  return `${text[e.code] ?? "The vehicles could not be allocated."} (${e.code})`;
}

function success(done: Allocated, organization: string): string {
  const saved = `${plural(done.allocatedCount, "vehicle")} allocated to ${organization}, which now has ${done.allocatedVehiclesTotal}.`;
  const low = done.warnings.find((w) => w.code === "HUB_MARGIN_LOW");
  return low
    ? `${saved} Warning (HUB_MARGIN_LOW): ${low.sumEffectiveCapacity} places for ${low.allocatedVehicles} allocated vehicles leaves less than the safety margin free.`
    : saved;
}

export function AllocationPanel({
  orgs,
  selected,
  onSelect,
  onInvite,
  onHubs,
  onSavingChange,
}: {
  orgs: Org[];
  selected: string;
  onSelect: (organizationId: string) => void;
  onInvite: (organizationId: string) => void;
  onHubs: (organizationId: string) => void;
  onSavingChange?: (saving: boolean) => void;
}) {
  const clients = orgs.filter((o) => o.kind === "CLIENT");
  const organization = clients.find((o) => o.id === selected);
  const [figures, setFigures] = useState<Figures | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [count, setCount] = useState("");
  const [result, setResult] = useState<Result | null>(null);
  const [busy, setBusy] = useState(false);
  const latest = useRef(0);
  const sending = useRef(false);

  const load = useCallback(async () => {
    const request = ++latest.current;
    setError(null);
    if (!selected) return;
    try {
      const [vehicles, hubs, pool] = await Promise.all([
        api<{ organizationId: string | null }[]>("/api/v1/vehicles"),
        api<{ effectiveCapacity: number }[]>(`/api/v1/hubs?organizationId=${selected}`),
        api<{ availableVehicles: number }>("/api/v1/vehicle-pool"),
      ]);
      // An answer for a selection that was left behind is dropped.
      if (request !== latest.current) return;
      setFigures({
        organizationId: selected,
        allocated: vehicles.filter((v) => v.organizationId === selected).length,
        places: hubs.reduce((sum, h) => sum + h.effectiveCapacity, 0),
        hubs: hubs.length,
        available: pool.availableVehicles,
      });
    } catch (e) {
      if (request !== latest.current) return;
      setFigures(null);
      setError(e instanceof ApiError ? e.code : "NETWORK_ERROR");
    }
  }, [selected]);

  // The selection can change while a request is in flight: what is read afterwards is the current one.
  const reload = useRef(load);
  reload.current = load;

  useEffect(() => {
    setResult(null);
    setCount("");
    void load();
  }, [load]);

  const current = figures?.organizationId === selected ? figures : null;

  async function submit(event: FormEvent) {
    event.preventDefault();
    // The ref, not the state: two submissions can arrive before the next render.
    if (sending.current || !organization || !current) return;
    sending.current = true;
    setBusy(true);
    onSavingChange?.(true);
    setResult(null);
    try {
      const done = await api<Allocated>(`/api/v1/organizations/${organization.id}/vehicle-allocations`, {
        method: "POST",
        body: {
          vehicleCount: count.trim() === "" ? undefined : Number(count),
          expectedAllocatedCount: current.allocated,
        },
      });
      setResult({ ok: true, text: success(done, organization.name) });
      setCount("");
    } catch (e) {
      setResult({ ok: false, text: refusal(e, organization.name) });
    }
    // Whatever happened, the figures may no longer hold; submitting stays held until they are read.
    await reload.current();
    sending.current = false;
    setBusy(false);
    onSavingChange?.(false);
  }

  return (
    <section className="panel" aria-label="Allocate vehicles">
      <h2>Allocate vehicles</h2>
      <form onSubmit={submit} aria-label="Allocate vehicles to an organization" noValidate>
        <label>
          Client organization
          <select value={organization ? selected : ""} onChange={(e) => onSelect(e.target.value)} disabled={busy}>
            <option value="">Select…</option>
            {clients.map((o) => (
              <option key={o.id} value={o.id}>
                {o.name}
              </option>
            ))}
          </select>
        </label>
        {error && (
          <div>
            <p role="alert" className="error">
              The figures are unavailable ({error}).
            </p>
            <button type="button" className="secondary" onClick={() => void load()}>
              Read again
            </button>
          </div>
        )}
        {current && (
          <dl className="stats">
            <div>
              <dt>Allocated vehicles</dt>
              <dd>{current.allocated}</dd>
            </div>
            <div>
              <dt>Hub places</dt>
              <dd>
                {current.places} in {plural(current.hubs, "hub")}
              </dd>
            </div>
            <div>
              <dt>Available to allocate</dt>
              <dd>{current.available}</dd>
            </div>
          </dl>
        )}
        <label>
          Number of vehicles
          <input inputMode="numeric" value={count} onChange={(e) => setCount(e.target.value)} />
        </label>
        {result && (
          <p role={result.ok ? "status" : "alert"} className={result.ok ? "ok" : "error"}>
            {result.text}
          </p>
        )}
        {/* WW-247: one row of actions; the two secondary buttons are type="button", so they never submit the form. */}
        <div className="actions">
          <button disabled={busy || !current}>{busy ? "Allocating…" : "Allocate"}</button>
          {organization && (
            <>
              <button type="button" className="secondary" disabled={busy} onClick={() => onHubs(organization.id)}>
                Register its hubs
              </button>
              <button type="button" className="secondary" disabled={busy} onClick={() => onInvite(organization.id)}>
                Invite a Client Manager
              </button>
            </>
          )}
        </div>
      </form>
      <p className="muted panel-note">
        Counted when the figures were read, without vehicles that have an unresolved maintenance ticket. The server
        decides again when you allocate.
      </p>
    </section>
  );
}
