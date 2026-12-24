package vn.oks.catalog.application.command;

import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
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
 */
@Service
@WorkerRole
public class RebuildAllPages {

    private static final int GROUP = 100;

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

    public void execute() {
        int visited = 0;
        List<ProductId> group = products.findPublished(null, GROUP);
        while (!group.isEmpty()) {
            List<ProductId> next = group;
            transaction.executeWithoutResult(status -> rebuild(next));
            visited += next.size();
            group = products.findPublished(next.getLast(), GROUP);
        }
        log.info("The pages of {} products are up to date", visited);
    }

    private void rebuild(List<ProductId> group) {
        List<Change> changes = pages.rebuild(group);
        if (!changes.isEmpty()) {
            events.publishEvent(new ProductsChanged(changes));
        }
    }
}
