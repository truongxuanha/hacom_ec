package vn.oks.catalog;

import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.jooq.ExecuteContext;
import org.jooq.ExecuteListener;
import org.jooq.ExecuteListenerProvider;
import org.jooq.Query;
import org.jspecify.annotations.Nullable;
import org.springframework.boot.test.context.TestComponent;

/** Counts what jOOQ sends to the database, and keeps it for a closer look. */
@TestComponent
public class StatementCounter implements ExecuteListenerProvider {

    private final AtomicInteger statements = new AtomicInteger();
    private final AtomicReference<@Nullable Query> first = new AtomicReference<>();

    @Override
    public ExecuteListener provide() {
        return ExecuteListener.onExecuteStart(this::count);
    }

    public int during(Runnable work) {
        int before = statements.get();
        work.run();
        return statements.get() - before;
    }

    public Query firstDuring(Runnable work) {
        first.set(null);
        work.run();
        return Objects.requireNonNull(first.get());
    }

    private void count(ExecuteContext context) {
        statements.incrementAndGet();
        first.compareAndSet(null, context.query());
    }
}
