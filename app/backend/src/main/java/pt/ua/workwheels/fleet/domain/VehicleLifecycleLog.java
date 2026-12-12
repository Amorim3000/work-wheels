package pt.ua.workwheels.fleet.domain;

/** Port: the append-only history. Appends join the transaction of the change they record. */
public interface VehicleLifecycleLog {
    void append(LifecycleTransition transition);
}
