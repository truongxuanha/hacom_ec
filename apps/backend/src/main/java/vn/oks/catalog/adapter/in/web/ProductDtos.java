package vn.oks.catalog.adapter.in.web;

import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import vn.oks.shared.money.Money;

/**
 * The JSON of the public product endpoints. Every member is always there, null when the product has no such thing: that is
 * what {@code REQUIRED} tells the generated client.
 */
public final class ProductDtos {

    private ProductDtos() {}

    /**
     * The page of a product.
     *
     * @param primaryCategoryId the last category of the breadcrumb
     * @param breadcrumb from the top category down; empty without a primary category
     */
    public record ProductResponse(
            @Schema(requiredMode = RequiredMode.REQUIRED) UUID id,
            @Schema(requiredMode = RequiredMode.REQUIRED) String slug,
            @Schema(requiredMode = RequiredMode.REQUIRED) String name,

            @Schema(requiredMode = RequiredMode.REQUIRED) @Nullable
            BrandResponse brand,

            @Schema(requiredMode = RequiredMode.REQUIRED) @Nullable
            UUID primaryCategoryId,

            @Schema(requiredMode = RequiredMode.REQUIRED) List<ProductCategoryResponse> breadcrumb,

            @Schema(requiredMode = RequiredMode.REQUIRED) @Nullable
            String summary,

            @Schema(requiredMode = RequiredMode.REQUIRED) @Nullable
            String descriptionHtml,

            @Schema(requiredMode = RequiredMode.REQUIRED) List<SpecificationResponse> specifications,
            @Schema(requiredMode = RequiredMode.REQUIRED) List<VariantResponse> variants,
            @Schema(requiredMode = RequiredMode.REQUIRED) List<ImageResponse> media,
            @Schema(requiredMode = RequiredMode.REQUIRED) List<DocumentResponse> documents,

            @Schema(requiredMode = RequiredMode.REQUIRED) @Nullable
            String seoTitle,

            @Schema(requiredMode = RequiredMode.REQUIRED) @Nullable
            String seoDescription) {}

    public record BrandResponse(
            @Schema(requiredMode = RequiredMode.REQUIRED) UUID id,
            @Schema(requiredMode = RequiredMode.REQUIRED) String name) {}

    public record ProductCategoryResponse(
            @Schema(requiredMode = RequiredMode.REQUIRED) UUID id,
            @Schema(requiredMode = RequiredMode.REQUIRED) String name,
            @Schema(requiredMode = RequiredMode.REQUIRED) String slug) {}

    public record SpecificationResponse(
            @Schema(requiredMode = RequiredMode.REQUIRED) String label,
            @Schema(requiredMode = RequiredMode.REQUIRED) String value) {}

    /** @param price null when it is on request; whether there is one that is hidden is not told */
    public record VariantResponse(
            @Schema(requiredMode = RequiredMode.REQUIRED) UUID id,

            @Schema(requiredMode = RequiredMode.REQUIRED) @Nullable
            String name,

            @Schema(requiredMode = RequiredMode.REQUIRED) @Nullable
            String sku,

            @Schema(requiredMode = RequiredMode.REQUIRED) @Nullable
            Money price) {}

    /**
     * @param url where the picture was taken from; to be used as long as there are no variants
     * @param width in pixels, like the height that of the widest variant when there is one
     * @param variants AVIF, narrowest first; empty as long as they are not ready
     * @param fallbackUrl a JPEG for whoever cannot read AVIF, and for sharing; null as long as there are no variants
     */
    public record ImageResponse(
            @Schema(requiredMode = RequiredMode.REQUIRED) String url,

            @Schema(requiredMode = RequiredMode.REQUIRED) @Nullable
            String alt,

            @Schema(requiredMode = RequiredMode.REQUIRED) @Nullable
            Integer width,

            @Schema(requiredMode = RequiredMode.REQUIRED) @Nullable
            Integer height,

            @Schema(requiredMode = RequiredMode.REQUIRED) List<ImageVariantResponse> variants,

            @Schema(requiredMode = RequiredMode.REQUIRED) @Nullable
            String fallbackUrl) {}

    public record ImageVariantResponse(
            @Schema(requiredMode = RequiredMode.REQUIRED) int width,
            @Schema(requiredMode = RequiredMode.REQUIRED) String url) {}

    public record DocumentResponse(
            @Schema(requiredMode = RequiredMode.REQUIRED) String name,
            @Schema(requiredMode = RequiredMode.REQUIRED) String url) {}

    /**
     * A product in a list.
     *
     * @param variantId the variant the card stands for, which its SKU and price belong to
     */
    public record ProductCardResponse(
            @Schema(requiredMode = RequiredMode.REQUIRED) UUID id,
            @Schema(requiredMode = RequiredMode.REQUIRED) String slug,
            @Schema(requiredMode = RequiredMode.REQUIRED) String name,

            @Schema(requiredMode = RequiredMode.REQUIRED) @Nullable
            String brandName,

            @Schema(requiredMode = RequiredMode.REQUIRED) UUID variantId,

            @Schema(requiredMode = RequiredMode.REQUIRED) @Nullable
            String sku,

            @Schema(requiredMode = RequiredMode.REQUIRED) @Nullable
            Money price,

            @Schema(requiredMode = RequiredMode.REQUIRED) @Nullable
            ImageResponse image) {}

    /**
     * A page of a list of products.
     *
     * @param pageSize how many products a full page has
     * @param totalItems the products on all pages together
     * @param totalPages 0 when there are no products; the first page can be asked for even then
     */
    public record ProductListResponse(
            @Schema(requiredMode = RequiredMode.REQUIRED) List<ProductCardResponse> items,
            @Schema(requiredMode = RequiredMode.REQUIRED) int page,
            @Schema(requiredMode = RequiredMode.REQUIRED) int pageSize,
            @Schema(requiredMode = RequiredMode.REQUIRED) long totalItems,
            @Schema(requiredMode = RequiredMode.REQUIRED) int totalPages) {}
}
