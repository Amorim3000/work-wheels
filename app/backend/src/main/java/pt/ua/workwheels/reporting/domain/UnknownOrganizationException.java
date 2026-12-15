package pt.ua.workwheels.reporting.domain;

/** Another organization and an unknown one get the same answer (XD-14): no existence leak. */
public class UnknownOrganizationException extends RuntimeException {
    public UnknownOrganizationException() {
        super("Organization not found");
    }
}
