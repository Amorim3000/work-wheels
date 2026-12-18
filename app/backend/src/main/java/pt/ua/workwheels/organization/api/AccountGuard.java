package pt.ua.workwheels.organization.api;

/**
 * Acquires the canonical {@code account FOR SHARE} lock (XD-17) inside an existing transaction and
 * verifies that the account is {@code ACTIVE} (WW-30 / WW-31 / WW-87 A5).
 */
public interface AccountGuard {
    void requireActiveShared(String subject);
}
