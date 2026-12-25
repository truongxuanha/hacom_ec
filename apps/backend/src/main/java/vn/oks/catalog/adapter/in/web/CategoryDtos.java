package vn.oks.catalog.adapter.in.web;

import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** The JSON of the public category endpoints. As in {@link ProductDtos}, every member is always there. */
public final class CategoryDtos {

    private CategoryDtos() {}

    /**
     * @param seoTitle null when the category has no title of its own for its page; the same goes for the description
     * @param breadcrumb the categories it is inside of, from the top one down
     * @param children the categories right inside it, in their order
     */
    public record CategoryResponse(
            @Schema(requiredMode = RequiredMode.REQUIRED) UUID id,
            @Schema(requiredMode = RequiredMode.REQUIRED) String name,
            @Schema(requiredMode = RequiredMode.REQUIRED) String slug,

            @Schema(requiredMode = RequiredMode.REQUIRED) @Nullable
            String seoTitle,

            @Schema(requiredMode = RequiredMode.REQUIRED) @Nullable
            String seoDescription,

            @Schema(requiredMode = RequiredMode.REQUIRED) List<BreadcrumbResponse> breadcrumb,
            @Schema(requiredMode = RequiredMode.REQUIRED) List<CategoryLinkResponse> children) {}

    public record BreadcrumbResponse(
            @Schema(requiredMode = RequiredMode.REQUIRED) String name,
            @Schema(requiredMode = RequiredMode.REQUIRED) String slug) {}

    /** @param productCount the published products in the category and in everything inside it, each counted once */
    public record CategoryLinkResponse(
            @Schema(requiredMode = RequiredMode.REQUIRED) UUID id,
            @Schema(requiredMode = RequiredMode.REQUIRED) String name,
            @Schema(requiredMode = RequiredMode.REQUIRED) String slug,
            @Schema(requiredMode = RequiredMode.REQUIRED) int productCount) {}
}
