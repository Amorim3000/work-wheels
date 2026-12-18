package pt.ua.workwheels.fleet.domain;

/** WW-13: why an allocation was refused. Nothing changed in any of these cases. */
public abstract sealed class AllocationRefusedException extends RuntimeException {
    AllocationRefusedException(String message) {
        super(message);
    }

    /** Not a client organization: unknown, or the operator itself. */
    public static final class UnknownOrganization extends AllocationRefusedException {
        public UnknownOrganization() {
            super("Organization not found");
        }
    }

    /** BR23: the organization's hubs cannot hold the fleet it would have. */
    public static final class BeyondCapacity extends AllocationRefusedException {
        private final long sumEffectiveCapacity;
        private final int allocatedVehicles;
        private final int requested;

        public BeyondCapacity(long sumEffectiveCapacity, int allocatedVehicles, int requested) {
            super("The organization's hubs cannot hold that many vehicles");
            this.sumEffectiveCapacity = sumEffectiveCapacity;
            this.allocatedVehicles = allocatedVehicles;
            this.requested = requested;
        }

        public long sumEffectiveCapacity() {
            return sumEffectiveCapacity;
        }

        public int allocatedVehicles() {
            return allocatedVehicles;
        }

        public int requested() {
            return requested;
        }
    }

    /** The count the caller saw is no longer the count: a repeated or stale submission. */
    public static final class CountChanged extends AllocationRefusedException {
        private final int allocatedVehicles;

        public CountChanged(int allocatedVehicles) {
            super("The organization's allocated vehicles changed; check and submit again");
            this.allocatedVehicles = allocatedVehicles;
        }

        public int allocatedVehicles() {
            return allocatedVehicles;
        }
    }

    /** Fewer eligible vehicles than requested. */
    public static final class NotEnoughVehicles extends AllocationRefusedException {
        private final int available;

        public NotEnoughVehicles(int available) {
            super("Not enough vehicles are available for allocation");
            this.available = available;
        }

        public int available() {
            return available;
        }
    }
}
