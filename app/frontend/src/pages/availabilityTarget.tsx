import { InfoTip } from "../InfoTip";
import { useEffect, useState, type FormEvent } from "react";
import { api, ApiError } from "../api";

/**
 * WW-90 Q-06 (PO decision, 20 Dec 2026): the operator sets each client's contract availability target, 90 % by
 * default. An empty target means none is configured, which the client's KPI page shows as "target unavailable".
 */
interface Org {
  id: string;
  name: string;
  kind: string;
}
interface Target {
  organizationId: string;
  targetPercent: number | null;
}

/** The typed value: a number from 0 to 100 with at most two decimals, or null for no target; else an error text. */
export function parseTarget(input: string): { value: number | null } | { error: string } {
  const text = input.trim().replace(",", ".");
  if (text === "") return { value: null };
  if (!/^\d{1,3}(\.\d{1,2})?$/.test(text)) return { error: "Enter a percentage with at most two decimals." };
  const value = Number(text);
  if (value > 100) return { error: "Enter a percentage from 0 to 100." };
  return { value };
}

export function targetText(target: number | null): string {
  return target === null ? "No target: the client sees “target unavailable”" : `${target} %`;
}

export function AvailabilityTargetPanel({ orgs, selected }: { orgs: Org[]; selected: string }) {
  const organization = orgs.find((o) => o.id === selected && o.kind === "CLIENT");
  const [target, setTarget] = useState<Target | null>(null);
  const [input, setInput] = useState("");
  const [error, setError] = useState<string | null>(null);
  const [saved, setSaved] = useState(false);
  const [busy, setBusy] = useState(false);

  useEffect(() => {
    setTarget(null);
    setError(null);
    setSaved(false);
    if (!organization) return;
    let current = true;
    api<Target>(`/api/v1/organizations/${organization.id}/availability-target`)
      .then((t) => {
        if (!current) return;
        setTarget(t);
        setInput(t.targetPercent === null ? "" : String(t.targetPercent));
      })
      .catch((e) => {
        if (current) setError(`The target could not be read (${e instanceof ApiError ? e.code : "NETWORK_ERROR"}).`);
      });
    return () => {
      current = false;
    };
  }, [organization]);

  async function save(event: FormEvent) {
    event.preventDefault();
    if (!organization || busy) return;
    const parsed = parseTarget(input);
    setSaved(false);
    if ("error" in parsed) {
      setError(parsed.error);
      return;
    }
    setBusy(true);
    setError(null);
    try {
      const t = await api<Target>(`/api/v1/organizations/${organization.id}/availability-target`, {
        method: "PUT",
        body: { targetPercent: parsed.value },
      });
      setTarget(t);
      setSaved(true);
    } catch (e) {
      setError(`The target was not saved (${e instanceof ApiError ? e.code : "NETWORK_ERROR"}).`);
    } finally {
      setBusy(false);
    }
  }

  if (!organization) return null;
  return (
    <section className="panel" aria-label="Availability target">
      <h2>
        <span className="label-row">
          Availability target
          <InfoTip label="About the availability target">
            The availability the contract with {organization.name} promises. Empty means no target is configured.
          </InfoTip>
        </span>
      </h2>
      {target && (
        <p>
          Current: <strong>{targetText(target.targetPercent)}</strong>
        </p>
      )}
      <form onSubmit={(e) => void save(e)} aria-label={`Availability target of ${organization.name}`} noValidate>
        <label>
          Target (%)
          <input
            inputMode="decimal"
            value={input}
            onChange={(e) => setInput(e.target.value)}
            aria-invalid={error !== null}
            aria-describedby="availability-target-hint"
          />
        </label>
        <p id="availability-target-hint" className="muted">
          From 0 to 100, at most two decimals.
        </p>
        {error && (
          <p role="alert" className="error">
            {error}
          </p>
        )}
        {saved && (
          <p role="status" className="ok">
            Saved.
          </p>
        )}
        <button disabled={busy || target === null}>{busy ? "Saving…" : "Save target"}</button>
      </form>
    </section>
  );
}
