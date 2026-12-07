package pt.ua.workwheels.organization.api;

import java.util.List;

/** Read-only list of the client organizations, for dashboards and filters (WW-26). */
public interface ClientDirectory {
    /** Every client organization (never the operator), ordered by name. */
    List<ClientOrganization> clients();
}
