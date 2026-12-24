package vn.oks.catalog.application;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import vn.oks.catalog.domain.Brand;
import vn.oks.catalog.domain.Category;
import vn.oks.catalog.domain.MediaItem;
import vn.oks.catalog.domain.Product;
import vn.oks.catalog.domain.ProductContent;
import vn.oks.media.Picture;
import vn.oks.shared.money.Money;

/**
 * Everything on the public page of a product, and nothing the public must not see.
 * <p>
 * Stored as JSON under the names used here: after a change to this record or {@link ProductCardView}, the stored pages have
 * to be built again ({@link RebuildPagesJob}), and are read as they are until then.
 *
 * @param primaryCategoryId the last category of the breadcrumb
 * @param breadcrumb from the top category down; empty without a primary category
 */
public record ProductPageView(
        UUID id,
        String slug,
        String name,
        @Nullable BrandView brand,
        @Nullable UUID primaryCategoryId,
        List<CategoryView> breadcrumb,
        @Nullable String summary,
        @Nullable String descriptionHtml,
        List<SpecificationView> specifications,
        List<VariantView> variants,
        List<ImageView> media,
        List<DocumentView> documents,
        @Nullable String seoTitle,
        @Nullable String seoDescription) {

    public ProductPageView {
        breadcrumb = List.copyOf(breadcrumb);
        specifications = List.copyOf(specifications);
        variants = List.copyOf(variants);
        media = List.copyOf(media);
        documents = List.copyOf(documents);
    }

    /**
     * @param brand the brand of the product, or null when it has none
     * @param breadcrumb the primary category and those it is inside, the top one first
     * @param descriptionHtml that of the product with the pictures that are ready
     * @param ready the pictures of our own storage, by the address they were taken from
     */
    public static ProductPageView of(
            Product product,
            @Nullable Brand brand,
            List<Category> breadcrumb,
            @Nullable String descriptionHtml,
            Map<String, Picture> ready) {
        ProductContent content = product.content();
        return new ProductPageView(
                product.id().value(),
                content.slug(),
                content.name(),
                brand == null ? null : new BrandView(brand.id().value(), brand.name()),
                content.primaryCategoryId() == null
                        ? null
                        : content.primaryCategoryId().value(),
                breadcrumb.stream()
                        .map(category -> new CategoryView(
                                category.id().value(),
                                category.content().name(),
                                category.content().slug()))
                        .toList(),
                content.summary(),
                descriptionHtml,
                content.specifications().stream()
                        .map(line -> new SpecificationView(line.label(), line.value()))
                        .toList(),
                content.variants().stream()
                        .map(variant -> new VariantView(
                                variant.id().value(),
                                variant.name(),
                                variant.sku(),
                                variant.priceVisible() ? variant.price() : null))
                        .toList(),
                content.media().stream()
                        .map(item -> ImageView.of(item, ready.get(item.url().value())))
                        .toList(),
                content.documents().stream()
                        .map(document ->
                                new DocumentView(document.name(), document.url().value()))
                        .toList(),
                content.seoTitle(),
                content.seoDescription());
    }

    public record BrandView(UUID id, String name) {}

    public record CategoryView(UUID id, String name, String slug) {}

    public record SpecificationView(String label, String value) {}

    /** @param price null when it is on request, which is also all the public learns of a price that is hidden */
    public record VariantView(
            UUID id,
            @Nullable String name,
            @Nullable String sku,
            @Nullable Money price) {}

    /**
     * @param url where the picture was taken from; it is shown from there as long as there is nothing else
     * @param width in pixels, like the height that of the widest variant when there is one
     * @param variants AVIF from our own storage, narrowest first; empty as long as they are not ready
     * @param fallbackUrl a JPEG from our own storage, there when the variants are
     */
    public record ImageView(
            String url,
            @Nullable String alt,
            @Nullable Integer width,
            @Nullable Integer height,
            List<ImageVariantView> variants,
            @Nullable String fallbackUrl) {

        /** Pages stored before there were variants do not mention them. */
        public ImageView {
            variants = variants == null ? List.of() : List.copyOf(variants);
        }

        static ImageView of(MediaItem item, @Nullable Picture ready) {
            String url = item.url().value();
            if (ready == null) {
                return new ImageView(url, item.alt(), item.width(), item.height(), List.of(), null);
            }
            return new ImageView(
                    url,
                    item.alt(),
                    ready.width(),
                    ready.height(),
                    ready.variants().stream()
                            .map(variant -> new ImageVariantView(variant.width(), variant.url()))
                            .toList(),
                    ready.fallbackUrl());
        }
    }

    public record ImageVariantView(int width, String url) {}

    public record DocumentView(String name, String url) {}
}
