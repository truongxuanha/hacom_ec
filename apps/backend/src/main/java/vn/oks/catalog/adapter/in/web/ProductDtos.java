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

            @Schema(requiredMode = RequiredMode.REQUIRED) List<CategoryResponse> breadcrumb,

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

    public record CategoryResponse(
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

    public record ImageResponse(
            @Schema(requiredMode = RequiredMode.REQUIRED) String url,

            @Schema(requiredMode = RequiredMode.REQUIRED) @Nullable
            String alt,

            @Schema(requiredMode = RequiredMode.REQUIRED) @Nullable
            Integer width,

            @Schema(requiredMode = RequiredMode.REQUIRED) @Nullable
            Integer height) {}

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
}
