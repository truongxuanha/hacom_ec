package vn.oks.catalog.application.command;

import java.util.List;
import java.util.Set;
import org.jspecify.annotations.Nullable;
import vn.oks.catalog.domain.BrandId;
import vn.oks.catalog.domain.CategoryId;
import vn.oks.catalog.domain.Document;
import vn.oks.catalog.domain.MediaItem;
import vn.oks.catalog.domain.ProductStatus;
import vn.oks.catalog.domain.Specification;
import vn.oks.catalog.domain.VariantId;
import vn.oks.shared.money.Money;

/**
 * What an editor wants a product to be: all of it, not only what is different.
 *
 * @param primaryCategoryId added to {@code categoryIds} when it is not among them
 * @param descriptionHtml as the editor sent it, so not safe to show to anybody
 */
public record ProductEdit(
        String name,
        String slug,
        ProductStatus status,
        @Nullable BrandId brandId,
        @Nullable CategoryId primaryCategoryId,
        Set<CategoryId> categoryIds,
        @Nullable String summary,
        @Nullable String descriptionHtml,
        List<Specification> specifications,
        List<VariantEdit> variants,
        List<MediaItem> media,
        List<Document> documents,
        @Nullable String seoTitle,
        @Nullable String seoDescription) {

    /** @param id null for a variant that is new */
    public record VariantEdit(
            @Nullable VariantId id,
            @Nullable String name,
            @Nullable String sku,
            @Nullable Money price,
            boolean priceVisible) {}
}
