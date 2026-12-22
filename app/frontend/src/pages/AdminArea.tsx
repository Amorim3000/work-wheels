import { useState } from "react";
import { Activity, Users } from "lucide-react";
import { AccountsPanel } from "./Accounts";
import { SectionedArea } from "./Sections";
import { TechnicalMetricsPanel } from "./TechnicalMetricsPanel";
import { InviteForm, useOrgs } from "./shared";
import "./ops.css";

// Its own component, so that only the invitation form is drawn again when the organization list arrives.
function AdminInvite({ onInvited }: { onInvited: () => void }) {
  const { orgs } = useOrgs();
  return <InviteForm orgs={orgs} onInvited={onInvited} />;
}

/** Inviting is what the administrator does most, so the form sits above the list it feeds (a new invitation shows up there). */
function Accounts() {
  const [invitations, setInvitations] = useState(0);
  return (
    <>
      <div className="ops-invite">
        <AdminInvite onInvited={() => setInvitations((n) => n + 1)} />
      </div>
      <AccountsPanel reloadKey={invitations} />
    </>
  );
}

/** Platform administration: accounts (the landing page) apart from the platform's health. */
export function AdminArea() {
  return (
    <SectionedArea
      base="/app/admin"
      title="Administration"
      sections={[
        { slug: "", label: "Accounts", icon: Users, element: <Accounts /> },
        // WW-86 AC6 / WW-117: platform health (and the technical metrics) without a route to /actuator.
        { slug: "health", label: "Platform health", icon: Activity, element: <TechnicalMetricsPanel /> },
      ]}
    />
  );
}
