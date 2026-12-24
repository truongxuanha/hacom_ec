package vn.oks.catalog.application.port.out;

import java.util.Collection;
import java.util.List;
import vn.oks.catalog.domain.BrandId;
import vn.oks.catalog.domain.CategoryId;
import vn.oks.catalog.domain.ProductId;
import vn.oks.catalog.events.ProductsChanged;

/**
 * Brings the public pages up to date with what is stored, in the transaction of the change. A published product has a page, a
 * draft has none.
 * <p>
 * Every method answers with the products whose page appeared, changed or went away, for {@link ProductsChanged}. A page that
 * comes out the same is left alone, with its revision. Pass everything that belongs together in one call: the number of
 * statements does not grow with each product.
 */
public interface ProductPageProjector {

    List<ProductsChanged.Change> rebuild(Collection<ProductId> products);

    /** After a brand was renamed. */
    List<ProductsChanged.Change> rebuildOfBrands(Collection<BrandId> brands);

    /**
     * After a category was renamed or moved, or got another slug: the products that have it in their breadcrumb, which are
     * also those of the categories inside it.
     */
    List<ProductsChanged.Change> rebuildOfCategories(Collection<CategoryId> categories);
}
