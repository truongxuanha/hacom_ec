package vn.oks.delivery.application.port.out;

import java.util.List;
import vn.oks.delivery.application.PagePath;

/** The cache between the visitors and the storefront. */
public interface EdgeCache {

    /**
     * Removes these pages. The next visitor's page comes from the storefront, so that has to be fresh by then.
     *
     * @throws IllegalStateException when the cache has not confirmed all of it
     */
    void purge(List<PagePath> pages);
}
