package pt.ua.workwheels.maintenance.adapter.web;

import pt.ua.workwheels.organization.api.Membership;

/**
 * A technician an operator can assign. {@code name} is the display name from Authentik, or null
 * when it could not be read; the picker then shows the subject.
 */
record TechnicianResponse(String subject, String name, String department) {
    static TechnicianResponse of(Membership m, String name) {
        return new TechnicianResponse(m.subject(), name, m.departmentName());
    }
}
