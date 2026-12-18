package pt.ua.workwheels.fleet.domain;

/** The current state forbids the lifecycle operation; the caller is told what it is (AC4). */
public class VehicleLifecycleConflictException extends RuntimeException {
    private final transient VehicleState currentState;
    private final boolean active;

    public VehicleLifecycleConflictException(VehicleState currentState, boolean active) {
        super("The vehicle's current state does not allow this operation");
        this.currentState = currentState;
        this.active = active;
    }

    public VehicleState currentState() {
        return currentState;
    }

    public boolean active() {
        return active;
    }
}
