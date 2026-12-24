package vn.oks.catalog.application.query;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.oks.catalog.application.ProductPage;
import vn.oks.catalog.application.port.out.ProductPages;
import vn.oks.shared.error.DomainException;
import vn.oks.shared.error.PlatformErrorCode;

/** The public page of a product. */
@Service
public class GetProductPage {

    private final ProductPages pages;

    public GetProductPage(ProductPages pages) {
        this.pages = pages;
    }

    /**
     * @throws DomainException {@link PlatformErrorCode#NOT_FOUND} unless this is the current slug of a published product; a
     *     draft is not told from a slug nobody has
     */
    @Transactional(readOnly = true)
    public ProductPage execute(String slug) {
        return pages.findBySlug(slug).orElseThrow(GetProductPage::notFound);
    }

    static DomainException notFound() {
        return new DomainException(PlatformErrorCode.NOT_FOUND, "There is no product with this slug.");
    }
}
