package vn.oks.delivery.application.port.out;

import java.util.List;
import vn.oks.delivery.application.PagePath;

/** The running instances of the storefront. Each keeps the pages it has rendered in a cache of its own. */
public interface Storefronts {

    /** Whether the worker was told of any instance. */
    boolean configured();

    /**
     * Makes every instance forget what is cached under these tags.
     *
     * @throws IllegalStateException when an instance has not confirmed it; the others were asked all the same
     */
    void revalidate(List<String> tags);

    /**
     * Requests the pages from every instance, in this order, for a limited time and as long as it answers. Pages that fail or
     * are left out are logged: the next visitor renders them.
     */
    void warmUp(List<PagePath> pages);
}
