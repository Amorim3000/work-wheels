package pt.ua.workwheels.organization.domain;

/**
 * BR2: a configured quota above F at the moment of the change (409 {@code QUOTA_ABOVE_ALLOCATION}).
 */
public class QuotaAboveAllocationException extends RuntimeException {
    private final int allocatedVehicles;

    public QuotaAboveAllocationException(int allocatedVehicles) {
        super(
                "The quota cannot exceed the organization's "
                        + allocatedVehicles
                        + " allocated vehicles");
        this.allocatedVehicles = allocatedVehicles;
    }

    public int allocatedVehicles() {
        return allocatedVehicles;
    }
}
