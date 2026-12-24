package vn.oks.platform.persistence;

import org.springframework.transaction.support.TransactionSynchronizationManager;

final class RunningTransaction {

    private RunningTransaction() {}

    /** @param what starts the message, such as "A savepoint" */
    static void require(String what) {
        if (!TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException(what + " is of no use without a transaction");
        }
    }
}
