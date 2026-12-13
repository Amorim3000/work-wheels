import { useEffect, useState, type FormEvent } from "react";
import { api, ApiError } from "../api";
import { useSession } from "../auth/session";
import { AccountsPanel, RoleTargetsPanel } from "./Accounts";
import { FleetDashboard } from "./Dashboard";
import { useBusy } from "../useBusy";
import { DepartmentsPanel } from "./Departments";
import { HubsPanel } from "./Hubs";
import { RulesOfUsePanel } from "./RulesOfUse";
import { TechnicalMetricsPanel } from "./TechnicalMetricsPanel";
import { MaintenanceTickets } from "./Tickets";

interface Org {
  id: string;
  name: string;
  kind: string;
  defaultDepartmentId: string;
}
type Demo = Record<string, string | number>;

function useDemo(path: string) {
  const [data, setData] = useState<Demo | null>(null);
  const [error, setError] = useState<string | null>(null);
  useEffect(() => {
    api<Demo>(path)
      .then(setData)
      .catch((e: ApiError) => setError(e.code));
  }, [path]);
  return { data, error };
}

function Stats({ path, title }: { path: string; title: string }) {
  const { data, error } = useDemo(path);
  return (
    <section className="panel" aria-label={title}>
      <h2>{title}</h2>
      {error && (
        <p role="alert" className="error">
          Unavailable ({error})
        </p>
      )}
      {data && (
        <dl className="stats">
          {Object.entries(data)
            .filter(([k]) => k !== "dataSource")
            .map(([k, v]) => (
              <div key={k}>
                <dt>{k.replace(/([A-Z])/g, " $1").toLowerCase()}</dt>
                <dd>{v}</dd>
              </div>
            ))}
        </dl>
      )}
      {data && (
        <p className="muted">
          Data source: {String(data.dataSource)}. Booking and telemetry features are not part of this milestone.
        </p>
      )}
    </section>
  );
}

function InviteForm({ roles, orgs, onInvited }: { roles: string[]; orgs?: Org[]; onInvited?: () => void }) {
  const [busy, run] = useBusy();
  const [email, setEmail] = useState("");
  const [name, setName] = useState("");
  const [role, setRole] = useState(roles[0]);
  const [organizationId, setOrganizationId] = useState("");
  const [result, setResult] = useState<{ ok: boolean; text: string } | null>(null);
  const needsOrg = role === "CLIENT_MANAGER" && !!orgs;

  async function submit(event: FormEvent) {
    event.preventDefault();
    await run(invite);
  }

  async function invite() {
    setResult(null);
    try {
      await api("/api/v1/invitations", {
        method: "POST",
        body: { email, name, role, organizationId: needsOrg ? organizationId : undefined },
      });
      setResult({ ok: true, text: `Invitation sent to ${email}.` });
      setEmail("");
      setName("");
      onInvited?.();
    } catch (e) {
      const code = e instanceof ApiError ? e.code : "ERROR";
      setResult({
        ok: false,
        text:
          (
            {
              IDENTITY_EXISTS: "An account with this email already exists.",
              INVITATION_PENDING: "There is already a pending invitation for this email.",
              INVALID_REQUEST: "Check the form: a valid email, a name and a target organization are required.",
              ACCESS_DENIED: "You are not allowed to invite this role.",
              MAIL_UNAVAILABLE:
                "The invitation email could not be sent, so the invitation was not created. Try again later.",
            } as Record<string, string>
          )[code] ?? "The invitation could not be sent.",
      });
    }
  }

  return (
    <form className="panel" onSubmit={submit} aria-label="Invite a user">
      <h2>Invite a user</h2>
      <label>
        Full name
        <input value={name} onChange={(e) => setName(e.target.value)} required />
      </label>
      <label>
        Email
        <input type="email" value={email} onChange={(e) => setEmail(e.target.value)} required />
      </label>
      {roles.length > 1 && (
        <label>
          Role
          <select value={role} onChange={(e) => setRole(e.target.value)}>
            {roles.map((r) => (
              <option key={r}>{r}</option>
            ))}
          </select>
        </label>
      )}
      {needsOrg && (
        <label>
          Organization
          <select value={organizationId} onChange={(e) => setOrganizationId(e.target.value)} required>
            <option value="">Select…</option>
            {orgs!
              .filter((o) => o.kind === "CLIENT")
              .map((o) => (
                <option key={o.id} value={o.id}>
                  {o.name}
                </option>
              ))}
          </select>
        </label>
      )}
      {result && (
        <p role={result.ok ? "status" : "alert"} className={result.ok ? "ok" : "error"}>
          {result.text}
        </p>
      )}
      <button aria-disabled={busy}>Send invitation</button>
    </form>
  );
}

function CreateOrg({ onCreated }: { onCreated: () => void }) {
  const [name, setName] = useState("");
  const [msg, setMsg] = useState<string | null>(null);
  async function submit(event: FormEvent) {
    event.preventDefault();
    setMsg(null);
    try {
      await api("/api/v1/organizations", { method: "POST", body: { name } });
      setName("");
      onCreated();
      setMsg("Organization created.");
    } catch (e) {
      setMsg(
        e instanceof ApiError && e.code === "ORGANIZATION_EXISTS"
          ? "An organization with this name already exists."
          : "The organization could not be created.",
      );
    }
  }
  return (
    <form className="panel" onSubmit={submit} aria-label="Create organization">
      <h2>Create a client organization</h2>
      <label>
        Name
        <input value={name} onChange={(e) => setName(e.target.value)} required />
      </label>
      {msg && <p role="status">{msg}</p>}
      <button>Create</button>
    </form>
  );
}

function Orgs({ orgs }: { orgs: Org[] }) {
  return (
    <section className="panel" aria-label="Organizations">
      <h2>Organizations</h2>
      <ul>
        {orgs.map((o) => (
          <li key={o.id}>
            {o.name} <span className="muted">({o.kind.toLowerCase()})</span>
          </li>
        ))}
      </ul>
    </section>
  );
}

function useOrgs() {
  const [orgs, setOrgs] = useState<Org[]>([]);
  const reload = () => {
    api<Org[]>("/api/v1/organizations")
      .then(setOrgs)
      .catch(() => setOrgs([]));
  };
  useEffect(reload, []);
  return { orgs, reload };
}

/** A link inside an area: client-side like the primary navigation, but a plain link when opened in a new tab. */
function SectionLink({ to, current, children }: { to: string; current: boolean; children: string }) {
  return (
    <a
      href={to}
      aria-current={current ? "page" : undefined}
      onClick={(e) => {
        // Ctrl/Cmd/Shift/Alt-click and middle-click keep the browser's own behaviour (new tab or window).
        if (e.button !== 0 || e.metaKey || e.ctrlKey || e.shiftKey || e.altKey) return;
        e.preventDefault();
        window.history.pushState({}, "", to);
        window.dispatchEvent(new PopStateEvent("popstate"));
      }}
    >
      {children}
    </a>
  );
}

/** Title and section navigation of the Fleet area; the primary navigation keeps its single Fleet link. */
function FleetHeader({ current }: { current: "overview" | "tickets" }) {
  return (
    <>
      <h1>Fleet operations</h1>
      <nav aria-label="Fleet sections" className="subnav">
        <SectionLink to="/app/fleet" current={current === "overview"}>
          Overview
        </SectionLink>
        <SectionLink to="/app/fleet/tickets" current={current === "tickets"}>
          Maintenance
        </SectionLink>
      </nav>
    </>
  );
}

export function FleetTicketsPage() {
  return (
    <>
      <FleetHeader current="tickets" />
      <MaintenanceTickets />
    </>
  );
}

export function FleetArea() {
  const { orgs, reload } = useOrgs();
  const { hasRole } = useSession();
  return (
    <>
      <FleetHeader current="overview" />
      <FleetDashboard
        ticketsLink={
          <SectionLink to="/app/fleet/tickets" current={false}>
            View the ticket list
          </SectionLink>
        }
      />
      <TechnicalMetricsPanel />
      <CreateOrg onCreated={reload} />
      <Orgs orgs={orgs} />
      <HubsPanel orgs={orgs} />
      <InviteForm roles={["CLIENT_MANAGER", "TECHNICIAN"]} orgs={orgs} />
      {/* An administrator who is also a fleet manager does this from the account list. */}
      {!hasRole("ROLE_ADMIN") && <RoleTargetsPanel />}
    </>
  );
}
export function ClientArea() {
  const { orgs } = useOrgs();
  const [departmentChanges, setDepartmentChanges] = useState(0);
  return (
    <>
      <h1>Client organization</h1>
      <Stats path="/api/v1/demo/client" title="Organization overview" />
      <TechnicalMetricsPanel />
      <Orgs orgs={orgs} />
      <DepartmentsPanel onChanged={() => setDepartmentChanges((n) => n + 1)} />
      <RulesOfUsePanel reloadKey={departmentChanges} />
      <InviteForm roles={["EMPLOYEE"]} />
    </>
  );
}
export const EmployeeArea = () => (
  <>
    <h1>My mobility</h1>
    <Stats path="/api/v1/demo/employee" title="Available vehicles" />
  </>
);
export const TechnicianArea = () => (
  <>
    <h1>Field service</h1>
    <Stats path="/api/v1/demo/technician" title="My tickets" />
  </>
);
export function AdminArea() {
  const { me } = useSession();
  const [invitations, setInvitations] = useState(0);
  return (
    <>
      <h1>Platform administration</h1>
      <section className="panel">
        <h2>Scope</h2>
        <p>
          Signed in as {me?.name}. The administrator provisions Fleet Managers and Client Managers and operates the
          platform; business data stays with the business roles.
        </p>
      </section>
      {/* WW-86 AC6 / WW-117: platform health (and the technical metrics) without a route to /actuator. */}
      <TechnicalMetricsPanel />
      <AccountsPanel reloadKey={invitations} />
      <AdminInvite onInvited={() => setInvitations((n) => n + 1)} />
    </>
  );
}

// The administrator invites Fleet Managers directly and Client Managers into an organization chosen from the list.
function AdminInvite({ onInvited }: { onInvited: () => void }) {
  const { orgs } = useOrgs();
  return <InviteForm roles={["FLEET_MANAGER", "CLIENT_MANAGER"]} orgs={orgs} onInvited={onInvited} />;
}
