package pt.ua.workwheels.booking.availability;

import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.AbstractPlatformTransactionManager;
import org.springframework.transaction.support.DefaultTransactionStatus;

/**
 * A transaction manager without a database that counts the physical transactions open at once. One
 * open transaction is one pooled connection, so a request that ever holds two can deadlock the pool
 * when enough such requests run together.
 */
class CountingTransactions extends AbstractPlatformTransactionManager {
    private int open;
    int mostOpenAtOnce;
    int started;
    boolean allReadOnly = true;

    /** The transaction bound to the (single) thread, or null. */
    private Object bound;

    private static final class Handle {
        private Object physical;
    }

    @Override
    protected Object doGetTransaction() {
        Handle handle = new Handle();
        handle.physical = bound;
        return handle;
    }

    @Override
    protected boolean isExistingTransaction(Object transaction) {
        return ((Handle) transaction).physical != null;
    }

    @Override
    protected void doBegin(Object transaction, TransactionDefinition definition) {
        bound = new Object();
        ((Handle) transaction).physical = bound;
        started++;
        open++;
        mostOpenAtOnce = Math.max(mostOpenAtOnce, open);
        allReadOnly &= definition.isReadOnly();
    }

    @Override
    protected Object doSuspend(Object transaction) {
        Object suspended = bound;
        bound = null;
        ((Handle) transaction).physical = null;
        return suspended;
    }

    @Override
    protected void doResume(Object transaction, Object suspendedResources) {
        bound = suspendedResources;
    }

    @Override
    protected void doCommit(DefaultTransactionStatus status) {
        open--;
    }

    @Override
    protected void doRollback(DefaultTransactionStatus status) {
        open--;
    }

    @Override
    protected void doSetRollbackOnly(DefaultTransactionStatus status) {
        // A joined transaction failed; the outer one decides.
    }

    @Override
    protected void doCleanupAfterCompletion(Object transaction) {
        bound = null;
    }
}
