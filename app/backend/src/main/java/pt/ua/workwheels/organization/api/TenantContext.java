package pt.ua.workwheels.organization.api;

import java.util.UUID;
import java.util.function.Supplier;

/**
 * The tenant scope of the current thread, read when a database transaction begins and enforced by
 * PostgreSQL row-level security on tenant-owned tables (ADR 0016). No scope set means no rows:
 * fail-closed. Web requests get their scope from the authenticated membership; threads without a
 * caller (MQTT, jobs) must say so explicitly with {@link #system}.
 */
public final class TenantContext {
    /** Either one organization or every organization (operator roles and system work). */
    public record Scope(UUID organizationId, boolean allOrganizations) {
        public static final Scope ALL = new Scope(null, true);

        public static Scope of(UUID organizationId) {
            if (organizationId == null) {
                throw new IllegalArgumentException(
                        "A tenant scope needs an organization; use Scope.ALL for operator access");
            }
            return new Scope(organizationId, false);
        }
    }

    private static final ThreadLocal<Scope> CURRENT = new ThreadLocal<>();

    private TenantContext() {}

    public static Scope current() {
        return CURRENT.get();
    }

    /** A scope bound to the thread until closed; closing restores the previous one. */
    public interface Binding extends AutoCloseable {
        @Override
        void close();
    }

    /**
     * Binds the scope for the try-with-resources block. The transaction must begin inside it, so
     * use it outside any @Transactional method.
     */
    public static Binding open(Scope scope) {
        Scope previous = CURRENT.get();
        CURRENT.set(scope);
        return () -> {
            if (previous == null) {
                CURRENT.remove();
            } else {
                CURRENT.set(previous);
            }
        };
    }

    public static <T> T call(Scope scope, Supplier<T> work) {
        try (Binding ignored = open(scope)) {
            return work.get();
        }
    }

    /**
     * Explicit cross-organization context for work that has no caller, such as telemetry ingestion.
     */
    public static <T> T system(Supplier<T> work) {
        return call(Scope.ALL, work);
    }
}
