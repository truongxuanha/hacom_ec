package vn.oks.catalog.application.query;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.oks.catalog.application.CategoryPageView;
import vn.oks.catalog.application.port.out.CategoryPages;
import vn.oks.shared.error.DomainException;
import vn.oks.shared.error.PlatformErrorCode;

/** The public page of a category, without its products: {@link ListProducts} has those. */
@Service
public class GetCategory {

    private final CategoryPages pages;

    public GetCategory(CategoryPages pages) {
        this.pages = pages;
    }

    /** @throws DomainException {@link PlatformErrorCode#NOT_FOUND} unless this is the current slug of a category */
    @Transactional(readOnly = true)
    public CategoryPageView execute(String slug) {
        return pages.findBySlug(slug).orElseThrow(GetCategory::notFound);
    }

    static DomainException notFound() {
        return new DomainException(PlatformErrorCode.NOT_FOUND, "There is no category with this slug.");
    }
}
