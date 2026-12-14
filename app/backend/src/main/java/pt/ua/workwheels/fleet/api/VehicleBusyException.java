package pt.ua.workwheels.fleet.api;

/**
 * The vehicle kept being changed by others while a move was retried, so the move did not happen.
 * Nothing was changed; the caller may repeat the request.
 */
public class VehicleBusyException extends RuntimeException {
    public VehicleBusyException() {
        super("The vehicle is being changed by someone else; retry");
    }
}
