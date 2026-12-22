import { useCallback, useEffect, useRef, useState, type FormEvent } from "react";
import { api, ApiError } from "../api";
import { useSession } from "../auth/session";
import { useBusy } from "../useBusy";
import { InfoTip } from "../InfoTip";

// WW-86: the administrator's account list, deactivation and role change (contracts/admin-accounts.md). The list is one
// backend query per page; Authentik is never asked per row.

export interface AccountEntry {
  kind: "ACCOUNT" | "INVITATION";
  /** Invitations only. */
  id?: string;
  /** Accounts only: the immutable identifier (never the e-mail). */
  subject?: string;
  email: string | null;
  name: string | null;
  roles: string[];
  organizationId: string | null;
  organizationName: string | null;
  organizationKind: "OPERATOR" | "CLIENT" | null;
  status: string;
  expiresAt: string | null;
}
interface Page {
  items: AccountEntry[];
  page: number;
  size: number;
  total: number;
}

export const STATUSES = ["ACTIVE", "DEACTIVATED", "DEACTIVATED_SYNC_PENDING", "PENDING", "EXPIRED"] as const;

const STATUS_TEXT: Record<string, string> = {
  ACTIVE: "Active",
  DEACTIVATED: "Deactivated",
  DEACTIVATED_SYNC_PENDING: "Deactivated (sign-in block pending in the identity provider)",
  PENDING: "Invitation pending",
  EXPIRED: "Invitation expired",
};
export const statusText = (status: string) => STATUS_TEXT[status] ?? status.toLowerCase();

const REFUSALS: Record<string, string> = {
  TARGET_NOT_ALLOWED: "You cannot change this account (administrator accounts and your own are protected).",
  MEMBER_NOT_FOUND: "This account no longer exists or has no organization.",
  ACCOUNT_DEACTIVATED: "This account is deactivated and cannot be changed.",
  LAST_ROLE: "This would leave the person with no role. Deactivate the account instead.",
  LAST_CLIENT_MANAGER: "The organization must keep at least one active client manager.",
  ACTIVE_TRIP: "This person has a trip in progress; try again after it ends.",
  VALIDATION_FAILED: "Check the search, filter or roles and try again.",
  ACCESS_DENIED: "You are not allowed to do this.",
};
export const refusalText = (code: string) => REFUSALS[code] ?? "The change could not be saved.";
const codeOf = (e: unknown) => (e instanceof ApiError ? e.code : "ERROR");

/** The roles a caller may set on another account: their own rows of the shared policy (contracts/admin-accounts.md). */
export function manageableRoles(isAdmin: boolean, isFleetManager: boolean): string[] {
  const roles = new Set<string>();
  if (isAdmin) roles.add("FLEET_MANAGER");
  if (isAdmin || isFleetManager) roles.add("CLIENT_MANAGER");
  if (isFleetManager) roles.add("TECHNICIAN");
  return [...roles];
}

/** Operator roles exist only in the operator organization, client roles only in a client one (the backend enforces it). */
export function rolesFor(manageable: string[], kind: AccountEntry["organizationKind"]): string[] {
  const operator = (role: string) => role === "FLEET_MANAGER" || role === "TECHNICIAN";
  return kind ? manageable.filter((r) => operator(r) === (kind === "OPERATOR")) : [];
}

const keyOf = (entry: AccountEntry) => entry.subject ?? entry.id ?? "";

/** The declarative body: the caller's manageable roles that stay checked; other roles are kept by the backend. */
export function rolesBody(checked: Record<string, boolean>, manageable: string[]) {
  return { roles: manageable.filter((r) => checked[r]) };
}

export function deactivationText(status: string, cancelled: number): string {
  const bookings = cancelled === 1 ? "1 booking was cancelled" : `${cancelled} bookings were cancelled`;
  return status === "DEACTIVATED_SYNC_PENDING"
    ? `Deactivated; ${bookings}. Work Wheels refuses this account now; the identity provider block will be retried.`
    : `Deactivated; ${bookings}.`;
}

type Result = { ok: boolean; text: string };
function Message({ result }: { result: Result | null }) {
  if (!result) return null;
  return (
    <p role={result.ok ? "status" : "alert"} className={result.ok ? "ok" : "error"}>
      {result.text}
    </p>
  );
}

export function AccountsPanel({ reloadKey }: { reloadKey?: number }) {
  const { me, hasRole, refresh } = useSession();
  const [query, setQuery] = useState("");
  const [status, setStatus] = useState("");
  const [page, setPage] = useState(0);
  const [data, setData] = useState<Page | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [filters, setFilters] = useState({ query: "", status: "" });

  const latest = useRef(0);
  const load = useCallback(() => {
    const request = ++latest.current; // an earlier answer arriving late is dropped
    const params = new URLSearchParams({ page: String(page), size: "20" });
    if (filters.query) params.set("query", filters.query);
    if (filters.status) params.set("status", filters.status);
    api<Page>(`/api/v1/admin/accounts?${params}`)
      .then((p) => {
        if (request !== latest.current) return;
        // The last row of this page left the filter: show the previous one.
        if (p.items.length === 0 && p.page > 0) return setPage(p.page - 1);
        setData(p);
        setError(null);
      })
      .catch((e) => {
        if (request === latest.current) setError(refusalText(codeOf(e)));
      });
  }, [page, filters]);
  useEffect(load, [load, reloadKey]);

  // A save can finish after the page or the search changed: reload what is shown now.
  const current = useRef(load);
  current.current = load;
  const changed = () => {
    current.current();
    void refresh();
  };

  function search(event: FormEvent) {
    event.preventDefault();
    setPage(0);
    setFilters({ query: query.trim(), status });
  }

  const manageable = manageableRoles(hasRole("ROLE_ADMIN"), hasRole("ROLE_FLEET_MANAGER"));
  const pages = data ? Math.max(1, Math.ceil(data.total / data.size)) : 1;

  return (
    <section className="panel ops-accounts" aria-label="Accounts">
      <h2>Accounts and invitations</h2>
      <form onSubmit={search} aria-label="Search accounts">
        <label>
          Name or e-mail
          <input value={query} onChange={(e) => setQuery(e.target.value)} maxLength={200} />
        </label>
        <label>
          Status
          <select value={status} onChange={(e) => setStatus(e.target.value)}>
            <option value="">Any</option>
            {STATUSES.map((s) => (
              <option key={s} value={s}>
                {statusText(s)}
              </option>
            ))}
          </select>
        </label>
        <button>Search</button>
      </form>
      {error && (
        <p role="alert" className="error">
          {error}
        </p>
      )}
      {data && data.items.length === 0 && <p className="muted">No accounts or invitations match.</p>}
      {data && data.items.length > 0 && (
        // WW-241: the table scrolls inside its panel on a phone instead of widening the page.
        <div className="table-wrap">
          {/* Below 520 px each account is a labelled card (WW-302); the roles keep the table semantics. */}
          <table className="stack-table" role="table">
            <thead role="rowgroup">
              <tr role="row">
                <th scope="col" role="columnheader">
                  Name
                </th>
                <th scope="col" role="columnheader">
                  E-mail
                </th>
                <th scope="col" role="columnheader">
                  Organization
                </th>
                <th scope="col" role="columnheader">
                  Roles
                </th>
                <th scope="col" role="columnheader">
                  Status
                </th>
                <th scope="col" role="columnheader">
                  Actions
                </th>
              </tr>
            </thead>
            <tbody role="rowgroup">
              {data.items.map((entry) => (
                <tr key={`${entry.kind}-${keyOf(entry)}`} role="row">
                  <th scope="row" role="rowheader" className="stack-title">
                    {entry.name ?? entry.email ?? keyOf(entry)}
                  </th>
                  <td role="cell" data-label="E-mail">
                    {entry.email ?? ""}
                  </td>
                  <td role="cell" data-label="Organization">
                    {entry.organizationName ?? ""}
                  </td>
                  <td role="cell" data-label="Roles">
                    {entry.roles.join(", ")}
                  </td>
                  <td role="cell" data-label="Status">
                    {statusText(entry.status)}
                  </td>
                  <td role="cell" className="stack-actions">
                    {entry.kind === "ACCOUNT" && entry.subject !== me?.subject && !entry.roles.includes("ADMIN") && (
                      <AccountActions entry={entry} manageable={manageable} onChanged={changed} />
                    )}
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
      {data && pages > 1 && (
        <nav aria-label="Pages">
          <button type="button" disabled={page === 0} onClick={() => setPage(page - 1)}>
            Previous
          </button>
          <span>
            Page {page + 1} of {pages}
          </span>
          <button type="button" disabled={page + 1 >= pages} onClick={() => setPage(page + 1)}>
            Next
          </button>
        </nav>
      )}
    </section>
  );
}

function AccountActions({
  entry,
  manageable: actorRoles,
  onChanged,
  canDeactivate = true,
}: {
  entry: AccountEntry;
  manageable: string[];
  onChanged: () => void;
  canDeactivate?: boolean;
}) {
  const manageable = rolesFor(actorRoles, entry.organizationKind);
  const label = entry.name ?? entry.email ?? keyOf(entry);
  const active = entry.status === "ACTIVE";
  const [checked, setChecked] = useState<Record<string, boolean>>(() =>
    Object.fromEntries(manageable.map((r) => [r, entry.roles.includes(r)])),
  );
  const [confirming, setConfirming] = useState(false);
  const [result, setResult] = useState<Result | null>(null);
  const subject = encodeURIComponent(keyOf(entry));
  const [busy, run] = useBusy();

  async function saveRoles(event: FormEvent) {
    event.preventDefault();
    await run(putRoles);
  }

  async function putRoles() {
    setResult(null);
    try {
      await api(`/api/v1/admin/accounts/${subject}/roles`, { method: "PUT", body: rolesBody(checked, manageable) });
      setResult({ ok: true, text: "Roles saved." });
      onChanged();
    } catch (e) {
      setResult({ ok: false, text: refusalText(codeOf(e)) });
    }
  }

  const deactivate = () => run(postDeactivation);

  async function postDeactivation() {
    setResult(null);
    setConfirming(false);
    try {
      const done = await api<{ status: string; cancelledBookings: number }>(
        `/api/v1/admin/accounts/${subject}/deactivation`,
        { method: "POST" },
      );
      setResult({ ok: true, text: deactivationText(done.status, done.cancelledBookings) });
      onChanged();
    } catch (e) {
      setResult({ ok: false, text: refusalText(codeOf(e)) });
    }
  }

  return (
    <div>
      {active && manageable.length > 0 && (
        <form onSubmit={saveRoles} aria-label={`Roles of ${label}`}>
          {manageable.map((role) => (
            <label key={role}>
              <input
                type="checkbox"
                checked={!!checked[role]}
                onChange={(e) => setChecked({ ...checked, [role]: e.target.checked })}
              />
              {role.replace("_", " ").toLowerCase()}
            </label>
          ))}
          <button className="secondary small" aria-disabled={busy}>
            Save roles
          </button>
        </form>
      )}
      {canDeactivate && active && !confirming && (
        <button
          type="button"
          className="secondary small danger-text"
          aria-disabled={busy}
          aria-label={`Deactivate ${label}`}
          onClick={() => setConfirming(true)}
        >
          Deactivate
        </button>
      )}
      {confirming && (
        <div role="alertdialog" aria-label={`Deactivate ${label}`}>
          <p>
            Deactivate {label}? They lose access on their next request and their bookings without a trip are cancelled.
            The account and its history are kept.
          </p>
          <button type="button" className="danger" onClick={deactivate}>
            Confirm deactivation
          </button>
          {/* Focus moves into the dialog, on the choice that changes nothing. */}
          <button type="button" autoFocus onClick={() => setConfirming(false)}>
            Cancel
          </button>
        </div>
      )}
      <Message result={result} />
    </div>
  );
}

/**
 * WW-86: how a Fleet Manager chooses whom to change roles for. A search over the accounts they may change
 * (GET /api/v1/role-targets), not the administrator's list: no invitations, administrators or deactivation.
 */
export function RoleTargetsPanel() {
  const { refresh } = useSession();
  const [query, setQuery] = useState("");
  const [data, setData] = useState<Page | null>(null);
  const [error, setError] = useState<string | null>(null);

  const latest = useRef(0);
  const load = useCallback((text: string, page: number) => {
    const request = ++latest.current;
    const params = new URLSearchParams({ query: text, page: String(page), size: "20" });
    api<Page>(`/api/v1/role-targets?${params}`)
      .then((p) => {
        if (request !== latest.current) return;
        setData(p);
        setError(null);
      })
      .catch((e) => {
        if (request !== latest.current) return;
        setData(null);
        setError(refusalText(codeOf(e)));
      });
  }, []);
  const [searched, setSearched] = useState("");

  function search(event: FormEvent) {
    event.preventDefault();
    setSearched(query.trim());
    load(query.trim(), 0);
  }

  const pages = data ? Math.max(1, Math.ceil(data.total / data.size)) : 1;

  return (
    <section className="panel ops-accounts" aria-label="Change roles">
      <h2>Change someone's roles</h2>
      <form onSubmit={search} aria-label="Find a person">
        <div className="field">
          <div className="label-row">
            <label htmlFor="role-target-query">Name or e-mail of the person</label>
            <InfoTip id="role-target-tip" label="About the search">
              Type at least 3 characters of the name or e-mail.
            </InfoTip>
          </div>
          <input
            id="role-target-query"
            aria-describedby="role-target-tip"
            value={query}
            onChange={(e) => setQuery(e.target.value)}
            required
            minLength={3}
            maxLength={200}
          />
        </div>
        <button>Find</button>
      </form>
      {error && (
        <p role="alert" className="error">
          {error}
        </p>
      )}
      {data && data.items.length === 0 && <p className="muted">Nobody you can change matches.</p>}
      {data && data.items.length > 0 && (
        // WW-241: the table scrolls inside its panel on a phone instead of widening the page.
        <div className="table-wrap">
          {/* Below 520 px each account is a labelled card (WW-302); the roles keep the table semantics. */}
          <table className="stack-table" role="table">
            <thead role="rowgroup">
              <tr role="row">
                <th scope="col" role="columnheader">
                  Name
                </th>
                <th scope="col" role="columnheader">
                  E-mail
                </th>
                <th scope="col" role="columnheader">
                  Organization
                </th>
                <th scope="col" role="columnheader">
                  Roles
                </th>
                <th scope="col" role="columnheader">
                  Actions
                </th>
              </tr>
            </thead>
            <tbody role="rowgroup">
              {data.items.map((entry) => (
                <tr key={keyOf(entry)} role="row">
                  <th scope="row" role="rowheader" className="stack-title">
                    {entry.name ?? entry.email ?? keyOf(entry)}
                  </th>
                  <td role="cell" data-label="E-mail">
                    {entry.email ?? ""}
                  </td>
                  <td role="cell" data-label="Organization">
                    {entry.organizationName ?? ""}
                  </td>
                  <td role="cell" data-label="Roles">
                    {entry.roles.join(", ")}
                  </td>
                  <td role="cell" className="stack-actions">
                    <AccountActions
                      entry={entry}
                      manageable={manageableRoles(false, true)}
                      canDeactivate={false}
                      onChanged={() => {
                        load(searched, data.page);
                        void refresh();
                      }}
                    />
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
      {data && pages > 1 && (
        <nav aria-label="Result pages">
          <button type="button" disabled={data.page === 0} onClick={() => load(searched, data.page - 1)}>
            Previous
          </button>
          <span>
            Page {data.page + 1} of {pages}
          </span>
          <button type="button" disabled={data.page + 1 >= pages} onClick={() => load(searched, data.page + 1)}>
            Next
          </button>
        </nav>
      )}
    </section>
  );
}
