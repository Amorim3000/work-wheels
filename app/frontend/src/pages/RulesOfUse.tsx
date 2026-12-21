import { vehicleTypeLabel } from "./mobilityFormat";
import { useCallback, useEffect, useState, type FormEvent } from "react";
import { api, ApiError, type FieldError } from "../api";
import type { Hub } from "./Hubs";
import { useBusy } from "../useBusy";
import { InfoTip } from "../InfoTip";

/** Rules of use as the client manager API returns them (WW-23, contracts/rules-http-api.md). */
export interface Rules {
  organizationId: string;
  maxDurationMinutes: number;
  minBatteryPercent: number;
  turnaroundMinutes: number;
  noShowMinutes: number;
  depositAmountCents: number;
  depositCurrency: string;
  version: number;
}

export interface Quota {
  departmentId: string;
  configuredQuota: number;
  allocatedVehicles: number;
  effectiveQuota: number;
}

export interface VehicleTypes {
  departmentId: string;
  restricted: string[];
  allowed: string[];
}

export interface Department {
  id: string;
  name: string;
  isDefault: boolean;
  quota: Quota;
  vehicleTypes: VehicleTypes;
}

export interface Overview {
  organizationId: string;
  rules: Rules;
  departments: Department[];
}

const FIELD_LABELS: Record<string, string> = {
  maxDurationMinutes: "Maximum booking duration",
  minBatteryPercent: "Minimum battery",
  turnaroundMinutes: "Turnaround",
  noShowMinutes: "No-show tolerance",
  version: "Version",
  quota: "Quota",
  restricted: "Vehicle types",
  ruleCapacity: "Rule capacity",
};

/** Text for every refusal these screens can get; the code stays in brackets for support. */
export function refusalText(code: string, allocatedVehicles?: number): string {
  const text: Record<string, string> = {
    QUOTA_ABOVE_ALLOCATION:
      allocatedVehicles === undefined
        ? "The quota cannot exceed the organization's allocated vehicles."
        : `The quota cannot exceed the organization's ${allocatedVehicles} allocated vehicles.`,
    USE_RULES_VERSION_CONFLICT: "Someone else changed the rules. They were reloaded: check them and try again.",
    RULE_CAPACITY_ABOVE_PHYSICAL: "Refused: the rule capacity cannot exceed the hub's physical capacity.",
    HUB_CAPACITY_BELOW_OCCUPANCY: "Refused: more vehicles are parked at this hub than the new rule capacity.",
    HUB_CAPACITY_BELOW_FLEET: "Refused: your hubs would have fewer places than your allocated vehicles.",
    DEPARTMENT_NOT_FOUND: "This department no longer exists or is not visible to you.",
    ORGANIZATION_NOT_FOUND: "This organization is not visible to you.",
    HUB_NOT_FOUND: "This hub no longer exists or is not visible to you.",
    ACCESS_DENIED: "Your role cannot change these settings.",
  };
  return `${text[code] ?? "The request could not be completed."} (${code})`;
}

type Result = { ok: boolean; text: string; fields?: FieldError[] };

function failure(e: unknown, allocatedVehicles?: number): Result {
  if (e instanceof ApiError && e.code === "VALIDATION_FAILED")
    return { ok: false, text: "Check the highlighted fields.", fields: e.fields };
  return { ok: false, text: refusalText(e instanceof ApiError ? e.code : "ERROR", allocatedVehicles) };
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

function parseOptionalNumber(v: string): { valid: true; value: number | undefined } | { valid: false } {
  if (v.trim() === "") return { valid: true, value: undefined };
  const n = Number(v);
  return Number.isFinite(n) ? { valid: true, value: n } : { valid: false };
}

function RulesForm({ rules, onSaved }: { rules: Rules; onSaved: () => void }) {
  const initial = {
    maxDurationMinutes: String(rules.maxDurationMinutes),
    minBatteryPercent: String(rules.minBatteryPercent),
    turnaroundMinutes: String(rules.turnaroundMinutes),
    noShowMinutes: String(rules.noShowMinutes),
  };
  const [form, setForm] = useState(initial);
  const [version, setVersion] = useState(rules.version);
  const [result, setResult] = useState<Result | null>(null);
  const set = (k: keyof typeof initial) => (e: { target: { value: string } }) =>
    setForm({ ...form, [k]: e.target.value });
  const invalid = (field: string) => result?.fields?.some((f) => f.field === field) || undefined;
  const [busy, run] = useBusy();
  // A newer version (our save, or a reload after a conflict) replaces the values shown.
  useEffect(() => {
    setVersion(rules.version);
    setForm(initial);
  }, [rules.version]);

  async function submit(event: FormEvent) {
    event.preventDefault();
    await run(save);
  }

  async function save() {
    setResult(null);
    const parsed = {
      maxDurationMinutes: parseOptionalNumber(form.maxDurationMinutes),
      minBatteryPercent: parseOptionalNumber(form.minBatteryPercent),
      turnaroundMinutes: parseOptionalNumber(form.turnaroundMinutes),
      noShowMinutes: parseOptionalNumber(form.noShowMinutes),
    };
    const invalidFields: FieldError[] = (Object.keys(parsed) as (keyof typeof parsed)[])
      .filter((k) => !parsed[k].valid)
      .map((field) => ({ field, message: "Enter a number." }));
    if (invalidFields.length > 0) {
      setResult({ ok: false, text: "Check the highlighted fields.", fields: invalidFields });
      return;
    }
    try {
      const saved = await api<Rules>(`/api/v1/organizations/${rules.organizationId}/rules`, {
        method: "PUT",
        body: {
          maxDurationMinutes: parsed.maxDurationMinutes.valid ? parsed.maxDurationMinutes.value : undefined,
          minBatteryPercent: parsed.minBatteryPercent.valid ? parsed.minBatteryPercent.value : undefined,
          turnaroundMinutes: parsed.turnaroundMinutes.valid ? parsed.turnaroundMinutes.value : undefined,
          noShowMinutes: parsed.noShowMinutes.valid ? parsed.noShowMinutes.value : undefined,
          version,
        },
      });
      setVersion(saved.version);
      setResult({ ok: true, text: `Rules saved (version ${saved.version}). They apply to new bookings.` });
      onSaved();
    } catch (e) {
      setResult(failure(e));
      if (e instanceof ApiError && e.code === "USE_RULES_VERSION_CONFLICT") onSaved();
    }
  }

  const field = (k: keyof typeof initial, label: string, unit: string) => (
    <label>
      {label} ({unit})
      <input inputMode="numeric" value={form[k]} onChange={set(k)} aria-invalid={invalid(k)} />
    </label>
  );

  return (
    <form className="panel" onSubmit={submit} aria-label="Rules of use" noValidate>
      <h2 className="sr-only">Rules of use</h2>
      {field("maxDurationMinutes", "Maximum booking duration", "minutes")}
      {field("minBatteryPercent", "Minimum battery", "%")}
      {field("turnaroundMinutes", "Turnaround", "minutes")}
      {field("noShowMinutes", "No-show tolerance", "minutes")}
      <p className="muted">
        Deposit: {(rules.depositAmountCents / 100).toFixed(2)} {rules.depositCurrency} (set by the operator)
      </p>
      <button aria-disabled={busy}>Save rules</button>
      <Message result={result} />
    </form>
  );
}

function QuotaForm({ department, onSaved }: { department: Department; onSaved: () => void }) {
  const [value, setValue] = useState(String(department.quota.configuredQuota));
  const [result, setResult] = useState<Result | null>(null);
  const [busy, run] = useBusy();
  async function submit(event: FormEvent) {
    event.preventDefault();
    await run(save);
  }
  async function save() {
    setResult(null);
    const parsed = parseOptionalNumber(value);
    if (!parsed.valid) {
      setResult({
        ok: false,
        text: "Check the highlighted fields.",
        fields: [{ field: "quota", message: "Enter a number." }],
      });
      return;
    }
    try {
      const saved = await api<Quota>(`/api/v1/departments/${department.id}/quota`, {
        method: "PUT",
        body: { quota: parsed.value },
      });
      setResult({ ok: true, text: `Quota of ${department.name} is now ${saved.configuredQuota}.` });
      onSaved();
    } catch (e) {
      setResult(failure(e, department.quota.allocatedVehicles));
    }
  }
  return (
    <form onSubmit={submit} aria-label={`Quota of ${department.name}`} className="inline" noValidate>
      <label>
        Quota for {department.name}
        <input
          inputMode="numeric"
          value={value}
          onChange={(e) => setValue(e.target.value)}
          aria-invalid={result?.fields?.some((f) => f.field === "quota") || undefined}
        />
      </label>
      <button aria-disabled={busy}>Save quota</button>
      <Message result={result} />
    </form>
  );
}

function TypesForm({ department, onSaved }: { department: Department; onSaved: () => void }) {
  const all = [...department.vehicleTypes.allowed, ...department.vehicleTypes.restricted].sort();
  const [restricted, setRestricted] = useState(new Set(department.vehicleTypes.restricted));
  const [result, setResult] = useState<Result | null>(null);
  const toggle = (type: string) => {
    const next = new Set(restricted);
    if (next.has(type)) next.delete(type);
    else next.add(type);
    setRestricted(next);
  };
  const [busy, run] = useBusy();
  async function submit(event: FormEvent) {
    event.preventDefault();
    await run(save);
  }
  async function save() {
    setResult(null);
    try {
      const saved = await api<VehicleTypes>(`/api/v1/departments/${department.id}/vehicle-types`, {
        method: "PUT",
        body: { restricted: [...restricted].sort() },
      });
      setResult({
        ok: true,
        text: saved.allowed.length
          ? `${department.name} can book: ${saved.allowed.map(vehicleTypeLabel).join(", ")}.`
          : `${department.name} cannot book any vehicle type.`,
      });
      onSaved();
    } catch (e) {
      setResult(failure(e));
    }
  }
  return (
    <form onSubmit={submit} aria-label={`Vehicle types of ${department.name}`} className="inline" noValidate>
      <fieldset>
        <legend>Vehicle types {department.name} may book</legend>
        {all.map((type) => (
          <label key={type}>
            <input type="checkbox" checked={!restricted.has(type)} onChange={() => toggle(type)} />
            {vehicleTypeLabel(type)}
          </label>
        ))}
      </fieldset>
      <button aria-disabled={busy}>Save vehicle types</button>
      <Message result={result} />
    </form>
  );
}

function RuleCapacityForm({ hub, onSaved }: { hub: Hub; onSaved: () => void }) {
  const [value, setValue] = useState(hub.ruleCapacity === null ? "" : String(hub.ruleCapacity));
  const [result, setResult] = useState<Result | null>(null);
  const [busy, run] = useBusy();
  const send = (ruleCapacity: number | null | undefined) => run(() => save(ruleCapacity));
  async function save(ruleCapacity: number | null | undefined) {
    setResult(null);
    try {
      const saved = await api<Hub>(`/api/v1/hubs/${hub.id}/rule-capacity`, {
        method: "PUT",
        body: { ruleCapacity },
      });
      const margin = saved.warnings?.find((w) => w.code === "HUB_MARGIN_LOW");
      setResult({
        ok: true,
        text: margin
          ? `Saved with a warning (HUB_MARGIN_LOW): ${margin.sumEffectiveCapacity} places for ${margin.allocatedVehicles} allocated vehicles leaves less than the safety margin free.`
          : `${hub.name} now takes up to ${saved.effectiveCapacity} vehicles.`,
      });
      onSaved();
    } catch (e) {
      setResult(failure(e));
    }
  }
  return (
    <form
      onSubmit={(e) => {
        e.preventDefault();
        const parsed = parseOptionalNumber(value);
        if (!parsed.valid) {
          setResult({
            ok: false,
            text: "Check the highlighted fields.",
            fields: [{ field: "ruleCapacity", message: "Enter a number." }],
          });
          return;
        }
        void send(parsed.value);
      }}
      aria-label={`Rule capacity of ${hub.name}`}
      className="inline"
      noValidate
    >
      <label>
        Rule capacity for {hub.name} (physical {hub.physicalCapacity})
        <input
          inputMode="numeric"
          value={value}
          onChange={(e) => setValue(e.target.value)}
          aria-invalid={result?.fields?.some((f) => f.field === "ruleCapacity") || undefined}
        />
      </label>
      <button aria-disabled={busy}>Save rule capacity</button>
      <button type="button" aria-disabled={busy} onClick={() => void send(null)}>
        Clear rule capacity
      </button>
      <Message result={result} />
    </form>
  );
}

/** Client manager page (WW-23): rules of use, department quotas and types, hub rule capacities. */
export function RulesOfUsePanel({
  reloadKey,
  part = "all",
}: {
  reloadKey?: number;
  /** "quotas" is the department quotas and types, "rules" the rules form and the hub rule capacities. */
  part?: "all" | "rules" | "quotas";
}) {
  const [overview, setOverview] = useState<Overview | null>(null);
  const [hubs, setHubs] = useState<Hub[] | null>(null);
  const [error, setError] = useState<string | null>(null);
  const load = useCallback(() => {
    Promise.all([api<Overview>("/api/v1/rules-of-use"), api<Hub[]>("/api/v1/hubs")])
      .then(([o, h]) => {
        setOverview(o);
        setHubs(h);
        setError(null);
      })
      .catch((e: unknown) => setError(e instanceof ApiError ? e.code : "NETWORK_ERROR"));
  }, []);
  // reloadKey changes when another panel changed departments.
  useEffect(load, [load, reloadKey]);

  if (error)
    return (
      <p role="alert" className="error">
        Rules of use unavailable ({error})
      </p>
    );
  if (!overview) return <p className="muted">Loading rules of use…</p>;
  const allocated = overview.departments[0]?.quota.allocatedVehicles;

  return (
    <>
      {part !== "quotas" && <RulesForm rules={overview.rules} onSaved={load} />}
      {part !== "rules" && (
        <section className="panel rules" aria-labelledby="departments-title">
          <h2 id="departments-title">Department quotas</h2>
          {allocated !== undefined && (
            <p className="muted">
              Your organization has {allocated} allocated vehicles; a quota above that is refused.
              <InfoTip label="About effective quota">
                The effective quota is never more than the allocated vehicles.
              </InfoTip>
            </p>
          )}
          {/* Scrolls sideways on a phone: focusable so a keyboard can scroll it (WCAG 2.1.1). */}
          <div className="table-wrap" tabIndex={0} role="group" aria-label="Department quotas">
            <table>
              <caption className="sr-only">Configured and effective quota of each department</caption>
              <thead>
                <tr>
                  <th scope="col">Department</th>
                  <th scope="col">Configured</th>
                  <th scope="col">Effective</th>
                  <th scope="col">Allowed types</th>
                </tr>
              </thead>
              <tbody>
                {overview.departments.map((d) => (
                  <tr key={d.id}>
                    <th scope="row">
                      {d.name}
                      {d.isDefault ? " (default)" : ""}
                    </th>
                    <td>{d.quota.configuredQuota}</td>
                    <td>{d.quota.effectiveQuota}</td>
                    <td>
                      {d.vehicleTypes.allowed.length ? d.vehicleTypes.allowed.map(vehicleTypeLabel).join(", ") : "none"}
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
          {overview.departments.map((d) => (
            <div key={d.id} className="dept-edit">
              <QuotaForm department={d} onSaved={load} />
              <TypesForm department={d} onSaved={load} />
            </div>
          ))}
        </section>
      )}
      {part !== "quotas" && (
        <section className="panel hub-rules" aria-labelledby="hub-rules-title">
          <h2 id="hub-rules-title">Hub rule capacity</h2>
          {hubs && hubs.length === 0 && <p className="muted">Your organization has no hubs yet.</p>}
          {hubs?.map((h) => (
            <RuleCapacityForm key={h.id} hub={h} onSaved={load} />
          ))}
        </section>
      )}
    </>
  );
}
