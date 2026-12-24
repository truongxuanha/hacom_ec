package vn.oks.catalog.domain;

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import org.jspecify.annotations.Nullable;
import vn.oks.shared.error.DomainException;
import vn.oks.shared.text.Texts;

/**
 * Everything about a product that an editor can change. Two contents are equal when nothing would change on the page or in
 * the admin.
 * <p>
 * Most of it may be missing, and in the data of the former site most of it is: only a name, a slug and one variant are
 * always there.
 *
 * @param slug the address of the page; whether it is valid and free is for the routing module to say
 * @param primaryCategoryId the category of the breadcrumb; always one of {@code categoryIds}
 * @param descriptionHtml sanitised HTML
 * @param specifications in the order they are shown, like the variants, the pictures and the documents
 */
public record ProductContent(
        String name,
        String slug,
        ProductStatus status,
        @Nullable BrandId brandId,
        @Nullable CategoryId primaryCategoryId,
        Set<CategoryId> categoryIds,
        @Nullable String summary,
        @Nullable String descriptionHtml,
        List<Specification> specifications,
        List<Variant> variants,
        List<MediaItem> media,
        List<Document> documents,
        @Nullable String seoTitle,
        @Nullable String seoDescription) {

    public ProductContent {
        name = Texts.required(name, "The name", 300, CatalogErrorCode.INVALID_PRODUCT);
        summary = Texts.text(summary, "The summary", 5_000, CatalogErrorCode.INVALID_PRODUCT);
        descriptionHtml = Texts.text(descriptionHtml, "The description", 200_000, CatalogErrorCode.INVALID_PRODUCT);
        seoTitle = Texts.line(seoTitle, "The SEO title", 300, CatalogErrorCode.INVALID_PRODUCT);
        seoDescription = Texts.text(seoDescription, "The SEO description", 1_000, CatalogErrorCode.INVALID_PRODUCT);
        categoryIds = withPrimary(categoryIds, primaryCategoryId);
        specifications = List.copyOf(specifications);
        variants = List.copyOf(variants);
        media = List.copyOf(media);
        documents = List.copyOf(documents);
        if (variants.isEmpty()) {
            throw new DomainException(CatalogErrorCode.INVALID_PRODUCT, "A product has at least one variant.");
        }
        if (variants.stream().map(Variant::id).distinct().count() != variants.size()) {
            throw new DomainException(CatalogErrorCode.INVALID_PRODUCT, "Two variants have the same id.");
        }
    }

    private static Set<CategoryId> withPrimary(Set<CategoryId> categories, @Nullable CategoryId primary) {
        Set<CategoryId> all = new LinkedHashSet<>(categories);
        if (primary != null) {
            all.add(primary);
        }
        return Collections.unmodifiableSet(all);
    }
}
