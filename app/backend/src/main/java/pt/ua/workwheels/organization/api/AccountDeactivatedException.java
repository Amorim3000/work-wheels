package pt.ua.workwheels.organization.api;

/**
 * Thrown by {@link AccountGuard#requireActiveShared(String)} when the caller's account was
 * deactivated between authentication and the transaction lock.
 */
public class AccountDeactivatedException extends RuntimeException {
    public AccountDeactivatedException(String message) {
        super(message);
    }
}
