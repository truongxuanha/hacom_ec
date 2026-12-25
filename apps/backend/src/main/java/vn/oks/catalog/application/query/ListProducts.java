package vn.oks.catalog.application.query;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.oks.catalog.application.ProductCardView;
import vn.oks.catalog.application.ProductOrder;
import vn.oks.catalog.application.port.out.ProductLists;
import vn.oks.shared.error.DomainException;
import vn.oks.shared.error.PlatformErrorCode;
import vn.oks.shared.paging.Page;
import vn.oks.shared.paging.PageRequest;

/** The public lists of products, page by page. The first page is always there, even when it is empty. */
@Service
public class ListProducts {

    /** The same for everybody: each size would be one more set of pages to keep in the caches. */
    public static final int PAGE_SIZE = 24;

    private final ProductLists lists;

    public ListProducts(ProductLists lists) {
        this.lists = lists;
    }

    /**
     * All published products, with or without a category.
     *
     * @throws DomainException {@link PlatformErrorCode#NOT_FOUND} for a page past the last one,
     *     {@link PlatformErrorCode#INVALID_PAGING} for one before the first
     */
    @Transactional(readOnly = true)
    public Page<ProductCardView> all(ProductOrder order, int page) {
        return existing(lists.findAll(order, new PageRequest(page, PAGE_SIZE)));
    }

    /**
     * The published products of a category and of everything inside it.
     *
     * @throws DomainException as {@link #all}, and as {@link GetCategory#execute}
     */
    @Transactional(readOnly = true)
    public Page<ProductCardView> inCategory(String slug, ProductOrder order, int page) {
        return existing(lists.findInCategory(slug, order, new PageRequest(page, PAGE_SIZE))
                .orElseThrow(GetCategory::notFound));
    }

    private static Page<ProductCardView> existing(Page<ProductCardView> page) {
        if (page.page() > Math.max(1, page.totalPages())) {
            throw new DomainException(PlatformErrorCode.NOT_FOUND, "The list has no page with this number.");
        }
        return page;
    }
}
