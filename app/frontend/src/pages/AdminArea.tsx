import { useState } from "react";
import { useSession } from "../auth/session";
import { AccountsPanel } from "./Accounts";
import { TechnicalMetricsPanel } from "./TechnicalMetricsPanel";
import { InviteForm, useOrgs } from "./shared";

/** The title of an area that is one page (no side menu): what it is for, in one line. */
function AreaHeader({ title, summary, narrow = false }: { title: string; summary: string; narrow?: boolean }) {
  return (
    <header className={narrow ? "section-head area-narrow" : "section-head"}>
      <h1>{title}</h1>
      <p className="muted">{summary}</p>
    </header>
  );
}

export function AdminArea() {
  const { me } = useSession();
  const [invitations, setInvitations] = useState(0);
  return (
    <>
      <AreaHeader
        title="Platform administration"
        summary={`Signed in as ${me?.name ?? ""}. The administrator provisions Fleet Managers and Client Managers and operates the platform; business data stays with the business roles.`}
      />
      {/* WW-86 AC6 / WW-117: platform health (and the technical metrics) without a route to /actuator. */}
      <TechnicalMetricsPanel />
      <AccountsPanel reloadKey={invitations} />
      <AdminInvite onInvited={() => setInvitations((n) => n + 1)} />
    </>
  );
}

// Its own component, so that only the invitation form is drawn again when the organization list arrives.
function AdminInvite({ onInvited }: { onInvited: () => void }) {
  const { orgs } = useOrgs();
  return <InviteForm orgs={orgs} onInvited={onInvited} />;
}
