package vn.oks.catalog.application.query;

import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.oks.catalog.application.ProductCardView;
import vn.oks.catalog.application.port.out.ProductPages;
import vn.oks.shared.error.DomainException;
import vn.oks.shared.error.PlatformErrorCode;

/** What the page of a product shows next to it: five products at most of the same primary category. */
@Service
public class ListRelatedProducts {

    private final ProductPages pages;

    public ListRelatedProducts(ProductPages pages) {
        this.pages = pages;
    }

    /**
     * Empty for a product without a primary category, or alone in it.
     *
     * @throws DomainException {@link PlatformErrorCode#NOT_FOUND} as {@link GetProductPage#execute}
     */
    @Transactional(readOnly = true)
    public List<ProductCardView> execute(String slug) {
        List<ProductCardView> related = pages.findRelated(slug);
        // Only an empty list leaves open whether there is such a product.
        if (related.isEmpty() && pages.findBySlug(slug).isEmpty()) {
            throw GetProductPage.notFound();
        }
        return related;
    }
}
