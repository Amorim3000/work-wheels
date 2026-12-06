package pt.ua.workwheels.maintenance.adapter.web;

import pt.ua.workwheels.organization.api.Membership;

/**
 * A technician an operator can assign. Display names are not stored locally (Authentik owns them),
 * so the picker shows the department next to the subject.
 */
record TechnicianResponse(String subject, String department) {
    static TechnicianResponse of(Membership m) {
        return new TechnicianResponse(m.subject(), m.departmentName());
    }
}
