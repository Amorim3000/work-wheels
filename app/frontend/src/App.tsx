import { useEffect, useState, type ReactNode } from "react";
import { SessionProvider, useSession } from "./auth/session";
import FlowPage from "./flow/FlowPage";
import { AdminArea, ClientArea, EmployeeArea, FleetArea, TechnicianArea } from "./pages/Areas";
import { TicketsPage } from "./pages/Tickets";
import "./styles.css";

/** An area owns its path and the pages below it; a page is reachable with the area's role and adds no navigation link. */
const AREAS: { path: string; role: string; label: string; element: ReactNode; pages?: Record<string, ReactNode> }[] = [
  {
    path: "/app/fleet",
    role: "ROLE_FLEET_MANAGER",
    label: "Fleet",
    element: <FleetArea />,
    pages: { "/app/fleet/tickets": <TicketsPage /> },
  },
  { path: "/app/client", role: "ROLE_CLIENT_MANAGER", label: "Organization", element: <ClientArea /> },
  { path: "/app/employee", role: "ROLE_EMPLOYEE", label: "My mobility", element: <EmployeeArea /> },
  { path: "/app/technician", role: "ROLE_TECHNICIAN", label: "Field service", element: <TechnicianArea /> },
  { path: "/app/admin", role: "ROLE_ADMIN", label: "Administration", element: <AdminArea /> },
];

function usePath() {
  const [path, setPath] = useState(window.location.pathname);
  useEffect(() => {
    const on = () => setPath(window.location.pathname);
    window.addEventListener("popstate", on);
    return () => window.removeEventListener("popstate", on);
  }, []);
  const go = (to: string, replace = false) => {
    window.history[replace ? "replaceState" : "pushState"]({}, "", to);
    setPath(to);
  };
  return { path, go };
}

function LoginPage() {
  const { login, logout, notice, status, signedInWithoutMembership } = useSession();
  useEffect(() => {
    if (status === "authenticated") window.location.replace("/app");
  }, [status]);
  return (
    <main className="center">
      <section className="card">
        <h1>Work Wheels</h1>
        <p className="muted">Fleet-as-a-Service for institutional service pools.</p>
        {notice && (
          <p role="alert" className="error">
            {notice}
          </p>
        )}
        <button onClick={() => login("/app")}>Sign in</button>
        {signedInWithoutMembership && (
          <button className="secondary" onClick={logout}>
            Use another account
          </button>
        )}
      </section>
    </main>
  );
}

function Shell({ children, path, go }: { children: ReactNode; path: string; go: (to: string) => void }) {
  const { me, logout, hasRole } = useSession();
  const allowed = AREAS.filter((a) => hasRole(a.role));
  return (
    <>
      <header className="bar">
        <strong>Work Wheels</strong>
        <nav aria-label="Primary">
          {allowed.map((a) => (
            <a
              key={a.path}
              href={a.path}
              aria-current={path === a.path || path.startsWith(`${a.path}/`) ? "page" : undefined}
              onClick={(e) => {
                e.preventDefault();
                go(a.path);
              }}
            >
              {a.label}
            </a>
          ))}
        </nav>
        <span className="who" data-testid="who">
          {me?.name}
        </span>
        <button className="secondary" onClick={logout}>
          Sign out
        </button>
      </header>
      <main className="page">{children}</main>
    </>
  );
}

function Profile() {
  const { me } = useSession();
  if (!me) return null;
  return (
    <section className="panel" aria-label="Account">
      <h2>Your account</h2>
      <dl className="stats">
        <div>
          <dt>name</dt>
          <dd>{me.name}</dd>
        </div>
        <div>
          <dt>email</dt>
          <dd>{me.email}</dd>
        </div>
        <div>
          <dt>roles</dt>
          <dd data-testid="roles">{me.roles.map((r) => r.replace("ROLE_", "")).join(", ")}</dd>
        </div>
        <div>
          <dt>organization</dt>
          <dd>{me.organization.name ?? "Platform"}</dd>
        </div>
        {me.organization.departmentName && (
          <div>
            <dt>department</dt>
            <dd>{me.organization.departmentName}</dd>
          </div>
        )}
      </dl>
    </section>
  );
}

function Authenticated({ path, go }: { path: string; go: (to: string, replace?: boolean) => void }) {
  const { hasRole } = useSession();
  const home = AREAS.find((a) => hasRole(a.role));
  useEffect(() => {
    if ((path === "/app" || path === "/") && home) go(home.path, true);
  }, [path, home, go]);
  const area = AREAS.find((a) => a.path === path || a.pages?.[path]);
  let content: ReactNode;
  if (area && hasRole(area.role))
    content = (
      <>
        {area.pages?.[path] ?? area.element}
        <Profile />
      </>
    );
  else if (area || path.startsWith("/app"))
    content = (
      <section className="panel" role="alert">
        <h1>Access denied</h1>
        <p>Your role does not give access to this area.</p>
      </section>
    );
  else
    content = (
      <section className="panel">
        <h1>Page not found</h1>
      </section>
    );
  return (
    <Shell path={path} go={go}>
      {content}
    </Shell>
  );
}

export default function App() {
  return (
    <SessionProvider>
      <Router />
    </SessionProvider>
  );
}

function Router() {
  const { status } = useSession();
  const { path, go } = usePath();
  const flow = path.match(/^\/if\/flow\/([^/]+)\/?$/);
  if (flow) return <FlowPage slug={flow[1]} />;
  if (status === "loading")
    return (
      <main className="center">
        <p className="muted" role="status">
          Signing you in…
        </p>
      </main>
    );
  if (status === "anonymous") {
    if (path !== "/login") window.setTimeout(() => go("/login", true));
    return <LoginPage />;
  }
  return <Authenticated path={path} go={go} />;
}
