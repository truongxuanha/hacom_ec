package vn.oks.catalog.application.command;

import java.util.Collection;
import java.util.List;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import vn.oks.catalog.application.port.out.ProductPageProjector;
import vn.oks.catalog.events.ProductsChanged;
import vn.oks.catalog.events.ProductsChanged.Change;

/** Brings the pages up to date that show these pictures. Asks for no permission: a worker does it, and nobody is signed in. */
@Service
public class RebuildPagesOfPictures {

    private final ProductPageProjector pages;
    private final ApplicationEventPublisher events;

    RebuildPagesOfPictures(ProductPageProjector pages, ApplicationEventPublisher events) {
        this.pages = pages;
        this.events = events;
    }

    /** Needs the transaction the pictures are announced in: either both happen or neither. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void execute(Collection<String> pictureUrls) {
        List<Change> changes = pages.rebuildUsing(pictureUrls);
        if (!changes.isEmpty()) {
            events.publishEvent(new ProductsChanged(changes));
        }
    }
}
