package vn.oks.delivery.application.port.out;

import java.util.List;

/** The cache between the visitors and the storefront. */
public interface EdgeCache {

    /**
     * Removes the page of each slug. The next visitor's page comes from the storefront, so that has to be fresh by then.
     *
     * @throws IllegalStateException when the cache has not confirmed all of it
     */
    void purge(List<String> slugs);
}
