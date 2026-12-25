package vn.oks.catalog.application.port.out;

import java.util.List;
import java.util.Optional;
import vn.oks.catalog.application.ProductCardView;
import vn.oks.catalog.application.ProductPage;

/** Reads the public pages of the products, which exist for published products only. */
public interface ProductPages {

    /** By the current slug only: where a former one leads is for the routing module to say. */
    Optional<ProductPage> findBySlug(String slug);

    /**
     * Five other products at most with the same primary category, those of the same brand first, in the same order every
     * time. Empty for a product without a primary category and for a slug without a page.
     */
    List<ProductCardView> findRelated(String slug);
}
