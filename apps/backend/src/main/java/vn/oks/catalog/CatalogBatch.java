package vn.oks.catalog;

import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * Records of another system, as that system has them. What a record needs may be missing here: it is rejected on its own then.
 * Every {@code sourceId} is the id in that system, unique among the records of its kind.
 */
public record CatalogBatch(List<BrandRecord> brands, List<CategoryRecord> categories, List<ProductRecord> products) {

    public CatalogBatch {
        brands = List.copyOf(brands);
        categories = List.copyOf(categories);
        products = List.copyOf(products);
    }

    public record BrandRecord(
            @Nullable String sourceId, @Nullable String name) {}

    /**
     * @param parentSourceId null for a category at the top
     * @param position its place among the categories with the same parent
     * @param seoTitle null when its page has no title of its own; as with every other member, that replaces the one there is
     */
    public record CategoryRecord(
            @Nullable String sourceId,
            @Nullable String name,
            @Nullable String slug,
            @Nullable String parentSourceId,
            int position,
            @Nullable String seoTitle,
            @Nullable String seoDescription) {}

    /**
     * @param status {@code DRAFT} or {@code PUBLISHED}
     * @param primaryCategorySourceId the category of the breadcrumb, added to the others when it is not among them
     * @param descriptionHtml as the other system has it; it is sanitised
     */
    public record ProductRecord(
            @Nullable String sourceId,
            @Nullable String name,
            @Nullable String slug,
            @Nullable String status,
            @Nullable String brandSourceId,
            @Nullable String primaryCategorySourceId,
            List<String> categorySourceIds,
            @Nullable String summary,
            @Nullable String descriptionHtml,
            List<SpecificationRecord> specifications,
            List<VariantRecord> variants,
            List<PictureRecord> media,
            List<DocumentRecord> documents,
            @Nullable String seoTitle,
            @Nullable String seoDescription) {

        public ProductRecord {
            categorySourceIds = List.copyOf(categorySourceIds);
            specifications = List.copyOf(specifications);
            variants = List.copyOf(variants);
            media = List.copyOf(media);
            documents = List.copyOf(documents);
        }
    }

    public record SpecificationRecord(
            @Nullable String label, @Nullable String value) {}

    /**
     * @param sourceId may be missing when the product has no other variant
     * @param price null when it is on request; zero means the same
     */
    public record VariantRecord(
            @Nullable String sourceId,
            @Nullable String name,
            @Nullable String sku,
            @Nullable PriceRecord price,
            boolean priceVisible) {}

    /** @param amount a plain decimal number */
    public record PriceRecord(
            @Nullable String amount, @Nullable String currency) {}

    public record PictureRecord(
            @Nullable String url,
            @Nullable String alt,
            @Nullable Integer width,
            @Nullable Integer height) {}

    public record DocumentRecord(
            @Nullable String name, @Nullable String url) {}
}
