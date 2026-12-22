import { useEffect, useRef, useState, type ReactNode } from "react";
import { SessionProvider, useSession } from "./auth/session";
import { NavContext, within } from "./nav";
import FlowPage from "./flow/FlowPage";
import { isPlainClick } from "./links";
import { FleetArea } from "./pages/Areas";
import { ClientArea } from "./pages/ClientArea";
import { EmployeeArea } from "./pages/EmployeeArea";
import { TechnicianArea } from "./pages/TechnicianArea";
import { AdminArea } from "./pages/AdminArea";
import { AuthLayout, BrandMark } from "./brand";
import { Bike, Building2, Compass, LoaderCircle, LogOut, ShieldCheck, UserRound, Wrench } from "lucide-react";
import "./styles.css";

const AREAS = [
  // Every area owns the sub-paths under it (/app/fleet/vehicles): each is one page of its side menu.
  { path: "/app/fleet", role: "ROLE_FLEET_MANAGER", label: "Fleet", icon: Bike, element: <FleetArea /> },
  { path: "/app/client", role: "ROLE_CLIENT_MANAGER", label: "Organization", icon: Building2, element: <ClientArea /> },
  { path: "/app/employee", role: "ROLE_EMPLOYEE", label: "My mobility", icon: Compass, element: <EmployeeArea /> },
  {
    path: "/app/technician",
    role: "ROLE_TECHNICIAN",
    label: "Field service",
    icon: Wrench,
    element: <TechnicianArea />,
  },
  { path: "/app/admin", role: "ROLE_ADMIN", label: "Administration", icon: ShieldCheck, element: <AdminArea /> },
];

/** The signed-in person's own details: one page for every role, opened from their name in the bar. */
const ACCOUNT_PATH = "/app/account";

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

// Where the backend sends a sign-in it refused or could not finish. It never says why: the reason is in the server log.
const SIGN_IN_FAILED = "We could not sign you in. Please try again, or contact your administrator.";

function LoginPage() {
  const { login, logout, notice, status, signedInWithoutMembership } = useSession();
  const message = notice ?? (new URLSearchParams(window.location.search).has("error") ? SIGN_IN_FAILED : null);
  useEffect(() => {
    if (status === "authenticated") window.location.replace("/app");
  }, [status]);
  return (
    <AuthLayout>
      <h1>Sign in to Work Wheels</h1>
      <p className="lead">Use the account your organization or the fleet operator created for you.</p>
      {message && (
        <p role="alert" className="error">
          {message}
        </p>
      )}
      <button onClick={() => login("/app")}>Sign in</button>
      {signedInWithoutMembership && (
        <button className="secondary" onClick={logout}>
          Use another account
        </button>
      )}
    </AuthLayout>
  );
}

/** The person's one control in the bar: name and avatar open a small menu with the account page and sign out. */
function UserMenu({ path, go }: { path: string; go: (to: string) => void }) {
  const { me, logout } = useSession();
  const [open, setOpen] = useState(false);
  const root = useRef<HTMLDivElement>(null);
  const trigger = useRef<HTMLButtonElement>(null);
  useEffect(() => {
    if (!open) return;
    const outside = (e: MouseEvent) => {
      if (!root.current?.contains(e.target as Node)) setOpen(false);
    };
    const escape = (e: KeyboardEvent) => {
      if (e.key === "Escape") {
        setOpen(false);
        trigger.current?.focus();
      }
    };
    document.addEventListener("mousedown", outside);
    document.addEventListener("keydown", escape);
    return () => {
      document.removeEventListener("mousedown", outside);
      document.removeEventListener("keydown", escape);
    };
  }, [open]);
  if (!me) return null;
  return (
    <div
      className="user-menu"
      ref={root}
      onBlur={(e) => {
        if (!e.currentTarget.contains(e.relatedTarget)) setOpen(false);
      }}
    >
      <button
        ref={trigger}
        type="button"
        className="user-button"
        aria-expanded={open}
        aria-controls="user-menu-panel"
        onClick={() => setOpen(!open)}
      >
        <span className="avatar small" aria-hidden="true">
          {initials(me.name)}
        </span>
        <span data-testid="who">{me.name}</span>
      </button>
      {open && (
        <div id="user-menu-panel" className="menu">
          <p className="menu-id">
            <strong>{me.name}</strong>
            <span className="muted">{me.email}</span>
          </p>
          <a
            href={ACCOUNT_PATH}
            aria-current={path === ACCOUNT_PATH ? "page" : undefined}
            onClick={(e) => {
              setOpen(false);
              if (!isPlainClick(e)) return;
              e.preventDefault();
              go(ACCOUNT_PATH);
            }}
          >
            <UserRound size={16} aria-hidden="true" />
            Account
          </a>
          <button type="button" onClick={logout}>
            <LogOut size={16} aria-hidden="true" />
            Sign out
          </button>
        </div>
      )}
    </div>
  );
}

function Shell({ children, path, go }: { children: ReactNode; path: string; go: (to: string) => void }) {
  const { hasRole } = useSession();
  const allowed = AREAS.filter((a) => hasRole(a.role));
  return (
    <>
      <header className="bar">
        <strong className="brand">
          <BrandMark />
          Work Wheels
        </strong>
        <nav aria-label="Primary">
          {allowed.map((a) => (
            <a
              key={a.path}
              href={a.path}
              aria-current={within(path, a.path) ? "page" : undefined}
              onClick={(e) => {
                if (!isPlainClick(e)) return;
                e.preventDefault();
                go(a.path);
              }}
            >
              <a.icon size={16} aria-hidden="true" />
              {a.label}
            </a>
          ))}
        </nav>
        <UserMenu path={path} go={go} />
      </header>
      <main className="page">{children}</main>
    </>
  );
}

function AccountPage() {
  const { me } = useSession();
  const heading = useRef<HTMLHeadingElement>(null);
  // Opening the page moves focus to its title, so keyboard and screen reader users start on the new content.
  useEffect(() => heading.current?.focus(), [me]);
  if (!me) return null;
  return (
    <>
      <header className="section-head">
        <h1 ref={heading} tabIndex={-1}>
          Account
        </h1>
        <p className="muted">Who you are signed in as, your role and your organization.</p>
      </header>
      <Profile />
    </>
  );
}

/** Two letters for the avatar: first and last word of the name. */
function initials(name: string) {
  const words = name.split(/\s+/).filter(Boolean);
  if (words.length === 0) return "?";
  return (words[0][0] + (words.length > 1 ? words[words.length - 1][0] : "")).toUpperCase();
}

function Profile() {
  const { me } = useSession();
  if (!me) return null;
  return (
    <section className="panel" aria-label="Account">
      <div className="account-head">
        <span className="avatar" aria-hidden="true">
          {initials(me.name)}
        </span>
        <div>
          <h2>{me.name}</h2>
          <p className="muted">{me.email}</p>
        </div>
      </div>
      <dl className="details">
        <div>
          <dt>Role</dt>
          <dd data-testid="roles">{me.roles.map((r) => r.replace("ROLE_", "")).join(", ")}</dd>
        </div>
        <div>
          <dt>Organization</dt>
          <dd>{me.organization.name ?? "Platform"}</dd>
        </div>
        {me.organization.departmentName && (
          <div>
            <dt>Department</dt>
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
  const area = AREAS.find((a) => within(path, a.path));
  let content: ReactNode;
  if (path === ACCOUNT_PATH) content = <AccountPage />;
  else if (area && hasRole(area.role)) content = area.element;
  else if (area || path.startsWith("/app"))
    content = (
      <section className="panel notice" role="alert">
        <h1>Access denied</h1>
        <p>Your role does not give access to this area.</p>
      </section>
    );
  else
    content = (
      <section className="panel notice">
        <h1>Page not found</h1>
      </section>
    );
  return (
    <NavContext.Provider value={{ path, go }}>
      <Shell path={path} go={go}>
        {content}
      </Shell>
    </NavContext.Provider>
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
        <p className="muted loading" role="status">
          <LoaderCircle className="spin" size={18} aria-hidden="true" />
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
