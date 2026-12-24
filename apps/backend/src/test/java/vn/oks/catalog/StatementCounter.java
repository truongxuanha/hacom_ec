package vn.oks.catalog;

import java.util.concurrent.atomic.AtomicInteger;
import org.jooq.ExecuteContext;
import org.jooq.ExecuteListener;
import org.jooq.ExecuteListenerProvider;
import org.springframework.boot.test.context.TestComponent;

/** Counts what jOOQ sends to the database. */
@TestComponent
public class StatementCounter implements ExecuteListenerProvider {

    private final AtomicInteger statements = new AtomicInteger();

    @Override
    public ExecuteListener provide() {
        return ExecuteListener.onExecuteStart(this::count);
    }

    public int during(Runnable work) {
        int before = statements.get();
        work.run();
        return statements.get() - before;
    }

    private void count(ExecuteContext context) {
        statements.incrementAndGet();
    }
}
