package vn.oks.identity.application.command;

import org.jspecify.annotations.Nullable;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.SimpleTransactionStatus;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionOperations;

/** Knows whether a transaction is open, so that fakes can tell which calls ran inside it. */
final class TransactionProbe implements TransactionOperations {

    boolean open;
    int runs;

    @Override
    public <T extends @Nullable Object> T execute(TransactionCallback<T> action) {
        TransactionStatus status = new SimpleTransactionStatus();
        open = true;
        runs++;
        try {
            return action.doInTransaction(status);
        } finally {
            open = false;
        }
    }
}
