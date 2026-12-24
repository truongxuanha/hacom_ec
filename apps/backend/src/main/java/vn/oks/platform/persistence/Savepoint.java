package vn.oks.platform.persistence;

import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Work that can fail without taking the transaction with it. An exception that comes out of a repository marks the transaction
 * for rollback, so catching it is not enough; going back to the savepoint takes the mark away again.
 */
@Component
public class Savepoint {

    private final TransactionTemplate nested;

    Savepoint(PlatformTransactionManager transactions) {
        nested = new TransactionTemplate(transactions);
        nested.setPropagationBehavior(TransactionDefinition.PROPAGATION_NESTED);
    }

    /**
     * Whatever the work throws comes out of here, with everything the work has written taken back.
     *
     * @throws IllegalStateException without a transaction, before the work starts: it would be stored by itself then,
     *     whatever became of the rest
     */
    public void run(Runnable work) {
        RunningTransaction.require("A savepoint");
        nested.executeWithoutResult(status -> work.run());
    }
}
