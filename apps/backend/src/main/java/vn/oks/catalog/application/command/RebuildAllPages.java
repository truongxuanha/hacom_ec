package vn.oks.catalog.application.command;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import vn.oks.catalog.application.port.out.ProductPageProjector;
import vn.oks.catalog.application.port.out.ProductRepository;
import vn.oks.catalog.domain.ProductId;
import vn.oks.catalog.events.ProductsChanged;
import vn.oks.catalog.events.ProductsChanged.Change;
import vn.oks.shared.runtime.WorkerRole;

/**
 * Builds the page of every published product again. A draft has no page and gets none, so it is passed over; one that is
 * published meanwhile gets its page with that. Asks for no permission: nobody is signed in on a worker.
 * <p>
 * One transaction for each group and not for all, or nobody could change a product until the end. When it is stopped it starts
 * with the first product again: pages that are up to date already are only read.
 * <p>
 * The products of a group that fails are tried one by one, so that only those are left out that fail themselves. When one
 * after the other fails, it is not about the products, and trying thousands of them would only take long.
 */
@Service
@WorkerRole
public class RebuildAllPages {

    private static final int GROUP = 100;

    /** So many failures one by one, and no success before them, end the work on a group. */
    private static final int FAILURES_TO_GIVE_UP = 20;

    /** So many groups given up one after the other end the whole work. One alone may consist of bad products. */
    private static final int GROUPS_TO_GIVE_UP = 2;

    private static final Logger log = LoggerFactory.getLogger(RebuildAllPages.class);

    private final ProductRepository products;
    private final ProductPageProjector pages;
    private final ApplicationEventPublisher events;
    private final TransactionTemplate transaction;

    RebuildAllPages(
            ProductRepository products,
            ProductPageProjector pages,
            ApplicationEventPublisher events,
            PlatformTransactionManager transactions) {
        this.products = products;
        this.pages = pages;
        this.events = events;
        this.transaction = new TransactionTemplate(transactions);
    }

    /** @throws RuntimeException at the end, when pages were left out; at once, when the database does not answer */
    public void execute() {
        int visited = 0;
        int failedGroups = 0;
        int givenUpInARow = 0;
        List<ProductId> group = products.findPublished(null, GROUP);
        while (!group.isEmpty() && givenUpInARow < GROUPS_TO_GIVE_UP) {
            Outcome outcome = rebuildGroup(group);
            visited += group.size();
            failedGroups += outcome == Outcome.DONE ? 0 : 1;
            givenUpInARow = outcome == Outcome.GIVEN_UP ? givenUpInARow + 1 : 0;
            group = products.findPublished(group.getLast(), GROUP);
        }
        if (failedGroups > 0) {
            throw new IllegalStateException("Pages could not be built in %d %s of up to %d products%s"
                    .formatted(
                            failedGroups,
                            failedGroups == 1 ? "group" : "groups",
                            GROUP,
                            givenUpInARow == GROUPS_TO_GIVE_UP
                                    ? "; given up, because it failed for one product after the other"
                                    : ""));
        }
        log.info("The pages of {} products are up to date", visited);
    }

    private enum Outcome {
        DONE,
        SOME_LEFT_OUT,
        GIVEN_UP
    }

    private Outcome rebuildGroup(List<ProductId> group) {
        RuntimeException ofAll = failureOf(group);
        if (ofAll == null) {
            return Outcome.DONE;
        }
        // Another order each time: otherwise a few that always fail could keep those behind them from ever being tried.
        List<ProductId> ids = new ArrayList<>(group);
        Collections.shuffle(ids);
        List<ProductId> failed = new ArrayList<>();
        RuntimeException first = ofAll;
        for (int tried = 0; tried < ids.size(); tried++) {
            if (failed.size() == FAILURES_TO_GIVE_UP && failed.size() == tried) {
                log.error("No page of these products was built, given up after {}: {}", tried, values(group), first);
                return Outcome.GIVEN_UP;
            }
            ProductId id = ids.get(tried);
            RuntimeException failure = failureOf(List.of(id));
            if (failure != null) {
                first = failed.isEmpty() ? failure : first;
                failed.add(id);
            }
        }
        if (failed.isEmpty()) {
            log.warn("The pages of {} products could be built one by one only", group.size(), ofAll);
            return Outcome.DONE;
        }
        log.error("The pages of these products could not be built: {}. The first failure", values(failed), first);
        return Outcome.SOME_LEFT_OUT;
    }

    private static List<UUID> values(List<ProductId> ids) {
        return ids.stream().map(ProductId::value).toList();
    }

    private @Nullable RuntimeException failureOf(List<ProductId> group) {
        try {
            transaction.executeWithoutResult(status -> rebuild(group));
            return null;
        } catch (CannotCreateTransactionException e) {
            // The database is down, which is not about these products: each of the others would wait for it as well.
            throw e;
        } catch (RuntimeException e) {
            return e;
        }
    }

    private void rebuild(List<ProductId> group) {
        List<Change> changes = pages.rebuild(group);
        if (!changes.isEmpty()) {
            events.publishEvent(new ProductsChanged(changes));
        }
    }
}
