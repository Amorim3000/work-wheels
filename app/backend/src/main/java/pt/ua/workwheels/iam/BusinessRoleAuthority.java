package pt.ua.workwheels.iam;

/**
 * Where business roles (FLEET_MANAGER, CLIENT_MANAGER, EMPLOYEE, TECHNICIAN) come from. ADMIN
 * always needs both the local membership and the Authentik group claim, in either mode.
 *
 * <p>{@link #CLAIMS_AND_MEMBERSHIPS} is the rule in force (authentication.md): a role is granted
 * when Authentik claims it and a local membership holds it. {@link #MEMBERSHIPS} is WW86-D01: the
 * local membership alone grants a business role, so a role added by an administrator applies from
 * the next request (Jira WW-86 AC3). It needs the ADR 0014 amendment proposed in the WW-86 research
 * (R2), which the team has not approved; until then it is selected only by configuration ({@code
 * work-wheels.security.business-role-authority}) and is not the default.
 */
public enum BusinessRoleAuthority {
    CLAIMS_AND_MEMBERSHIPS,
    MEMBERSHIPS
}
