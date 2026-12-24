package vn.oks.delivery.application.command;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import vn.oks.delivery.application.RefreshPagesJob;
import vn.oks.delivery.application.port.out.EdgeCache;
import vn.oks.delivery.application.port.out.Storefronts;
import vn.oks.shared.runtime.WorkerRole;

/**
 * Refreshes cached pages from the inside out. The order matters: an edge that is purged first fetches the old page from the
 * storefront again and keeps it. Doing all of it again is harmless.
 * <p>
 * Not transactional, on purpose: it waits for other servers and must not hold a database connection meanwhile.
 */
@Service
@WorkerRole
public class RefreshPages {

    private static final Logger log = LoggerFactory.getLogger(RefreshPages.class);

    private final Storefronts storefronts;
    private final EdgeCache edge;

    RefreshPages(Storefronts storefronts, EdgeCache edge) {
        this.storefronts = storefronts;
        this.edge = edge;
    }

    /** @throws IllegalStateException when a page may still be served as it was; the job is to run again */
    public void execute(RefreshPagesJob job) {
        if (!storefronts.configured()) {
            log.info(
                    "No storefront to refresh {} pages in: oks.delivery.storefront-origins is not set",
                    job.slugs().size());
            return;
        }
        storefronts.revalidate(job.tags());
        storefronts.warmUp(job.slugs());
        edge.purge(job.slugs());
    }
}
