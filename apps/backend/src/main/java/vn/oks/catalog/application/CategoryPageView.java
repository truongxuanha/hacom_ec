package vn.oks.catalog.application;

import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * What the page of a category shows besides its products.
 *
 * @param breadcrumb the categories it is inside of, from the top one down
 * @param children the categories right inside it
 */
public record CategoryPageView(
        UUID id,
        String name,
        String slug,
        @Nullable String seoTitle,
        @Nullable String seoDescription,
        List<BreadcrumbView> breadcrumb,
        List<CategoryLinkView> children) {

    public CategoryPageView {
        breadcrumb = List.copyOf(breadcrumb);
        children = List.copyOf(children);
    }

    public record BreadcrumbView(String name, String slug) {}

    /** @param productCount the published products in the category and in everything inside it, each counted once */
    public record CategoryLinkView(UUID id, String name, String slug, int productCount) {}
}
