package vn.oks.catalog;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import org.jooq.ExecuteContext;
import org.jooq.ExecuteListener;
import org.jooq.ExecuteListenerProvider;
import org.jooq.Query;
import org.springframework.boot.test.context.TestComponent;

/** Counts what jOOQ sends to the database, and keeps it for a closer look. */
@TestComponent
public class StatementCounter implements ExecuteListenerProvider {

    private final AtomicInteger statements = new AtomicInteger();
    private final List<Query> queries = new CopyOnWriteArrayList<>();
    private volatile boolean keeping;

    @Override
    public ExecuteListener provide() {
        return ExecuteListener.onExecuteStart(this::count);
    }

    public int during(Runnable work) {
        int before = statements.get();
        work.run();
        return statements.get() - before;
    }

    /** The one statement that has this in its text. */
    public Query queryDuring(Runnable work, String part) {
        List<Query> found = queriesDuring(work).stream()
                .filter(query -> query.getSQL().contains(part))
                .toList();
        assertThat(found).hasSize(1);
        return found.getFirst();
    }

    public Query lastDuring(Runnable work) {
        return queriesDuring(work).getLast();
    }

    private List<Query> queriesDuring(Runnable work) {
        queries.clear();
        keeping = true;
        try {
            work.run();
        } finally {
            keeping = false;
        }
        return List.copyOf(queries);
    }

    private void count(ExecuteContext context) {
        statements.incrementAndGet();
        Query query = context.query();
        if (keeping && query != null) {
            queries.add(query);
        }
    }
}
