package vn.oks.delivery.adapter.in.event;

import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import vn.oks.catalog.events.ProductsChanged;
import vn.oks.delivery.application.command.EnqueueRefresh;

/** Called by the publisher within its transaction, not after the commit: a job stored then could get lost. */
@Component
class ProductsChangedListener {

    private final EnqueueRefresh enqueueRefresh;

    ProductsChangedListener(EnqueueRefresh enqueueRefresh) {
        this.enqueueRefresh = enqueueRefresh;
    }

    @EventListener
    void on(ProductsChanged event) {
        enqueueRefresh.execute(event.changes());
    }
}
