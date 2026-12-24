package vn.oks.catalog.application.port.out;

import java.util.Collection;
import java.util.List;
import vn.oks.catalog.domain.BrandId;
import vn.oks.catalog.domain.CategoryId;
import vn.oks.catalog.domain.ProductId;
import vn.oks.catalog.events.ProductsChanged;

/**
 * Brings the public pages up to date with what is stored, in the transaction of the change: the page of each product, and the
 * lists of products of the categories. A published product has a page and is listed in its categories and in everything they
 * are inside; a draft has no page and is in no list.
 * <p>
 * Every method answers with the products whose page appeared, changed or went away, or that are in other lists now, for {@link
 * ProductsChanged}. A page that comes out the same is left alone, with its revision, even when the lists change. Pass
 * everything that belongs together in one call: the number of statements does not grow with each product.
 * <p>
 * Asks the media module for the pictures, which also makes it fetch those it does not know yet, and keeps which products have
 * them: those of drafts too, although a draft gets no page. A picture that is not ready is shown from where it came, until
 * {@link #rebuildUsing}.
 */
public interface ProductPageProjector {

    List<ProductsChanged.Change> rebuild(Collection<ProductId> products);

    /** After a brand was renamed. */
    List<ProductsChanged.Change> rebuildOfBrands(Collection<BrandId> brands);

    /**
     * After a category was renamed or moved, or got another slug: the products in it and in the categories inside it, be it
     * their primary category or not. The categories must be stored as they are now, all of those that changed together.
     */
    List<ProductsChanged.Change> rebuildOfCategories(Collection<CategoryId> categories);

    /**
     * After pictures became ready: the products that have one of them, in the gallery or in the description.
     *
     * @param pictureUrls the addresses the pictures were taken from
     */
    List<ProductsChanged.Change> rebuildUsing(Collection<String> pictureUrls);
}
