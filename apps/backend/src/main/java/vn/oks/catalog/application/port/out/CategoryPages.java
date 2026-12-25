package vn.oks.catalog.application.port.out;

import java.util.List;
import java.util.Optional;
import vn.oks.catalog.application.CategoryPageView;
import vn.oks.catalog.application.CategoryPageView.CategoryLinkView;

/** Reads what the public sees of the categories. The number of queries does not depend on the size of the tree. */
public interface CategoryPages {

    /** By the current slug only: where a former one leads is for the routing module to say. */
    Optional<CategoryPageView> findBySlug(String slug);

    /** Those that are inside no other, by their position. */
    List<CategoryLinkView> findTop();
}
