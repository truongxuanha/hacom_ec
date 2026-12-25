package vn.oks.catalog.application.port.out;

import java.util.Optional;
import vn.oks.catalog.application.ProductCardView;
import vn.oks.catalog.application.ProductOrder;
import vn.oks.shared.paging.Page;
import vn.oks.shared.paging.PageRequest;

/**
 * Reads the lists of published products. The products of a page and the total are of the same moment. A page past the last
 * one is empty.
 */
public interface ProductLists {

    Page<ProductCardView> findAll(ProductOrder order, PageRequest page);

    /**
     * The products of a category and of everything inside it, each once.
     *
     * @param slug the current one
     * @return empty when there is no such category
     */
    Optional<Page<ProductCardView>> findInCategory(String slug, ProductOrder order, PageRequest page);
}
