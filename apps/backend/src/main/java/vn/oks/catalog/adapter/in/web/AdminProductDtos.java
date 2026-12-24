package vn.oks.catalog.adapter.in.web;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import vn.oks.catalog.adapter.in.web.ProductDtos.DocumentResponse;
import vn.oks.catalog.adapter.in.web.ProductDtos.SpecificationResponse;
import vn.oks.catalog.domain.ProductStatus;
import vn.oks.shared.money.Money;

/** The JSON of the admin product endpoints. What is read can be changed and sent back as it is. */
public final class AdminProductDtos {

    private AdminProductDtos() {}

    /** As {@link ProductDtos}: every member is always there. */
    public record AdminProductResponse(
            @Schema(requiredMode = RequiredMode.REQUIRED) UUID id,
            @Schema(requiredMode = RequiredMode.REQUIRED) String name,
            @Schema(requiredMode = RequiredMode.REQUIRED) String slug,
            @Schema(requiredMode = RequiredMode.REQUIRED) ProductStatus status,

            @Schema(requiredMode = RequiredMode.REQUIRED) @Nullable
            UUID brandId,

            @Schema(requiredMode = RequiredMode.REQUIRED) @Nullable
            UUID primaryCategoryId,

            @Schema(requiredMode = RequiredMode.REQUIRED) List<UUID> categoryIds,

            @Schema(requiredMode = RequiredMode.REQUIRED) @Nullable
            String summary,

            @Schema(requiredMode = RequiredMode.REQUIRED) @Nullable
            String descriptionHtml,

            @Schema(requiredMode = RequiredMode.REQUIRED) List<SpecificationResponse> specifications,
            @Schema(requiredMode = RequiredMode.REQUIRED) List<AdminVariantResponse> variants,
            @Schema(requiredMode = RequiredMode.REQUIRED) List<AdminImageResponse> media,
            @Schema(requiredMode = RequiredMode.REQUIRED) List<DocumentResponse> documents,

            @Schema(requiredMode = RequiredMode.REQUIRED) @Nullable
            String seoTitle,

            @Schema(requiredMode = RequiredMode.REQUIRED) @Nullable
            String seoDescription) {}

    /** @param price also when the public does not see it */
    public record AdminVariantResponse(
            @Schema(requiredMode = RequiredMode.REQUIRED) UUID id,

            @Schema(requiredMode = RequiredMode.REQUIRED) @Nullable
            String name,

            @Schema(requiredMode = RequiredMode.REQUIRED) @Nullable
            String sku,

            @Schema(requiredMode = RequiredMode.REQUIRED) @Nullable
            Money price,

            @Schema(requiredMode = RequiredMode.REQUIRED) boolean priceVisible) {}

    /** @param url where the picture is taken from; the sizes made of it are for the public pages only */
    public record AdminImageResponse(
            @Schema(requiredMode = RequiredMode.REQUIRED) String url,

            @Schema(requiredMode = RequiredMode.REQUIRED) @Nullable
            String alt,

            @Schema(requiredMode = RequiredMode.REQUIRED) @Nullable
            Integer width,

            @Schema(requiredMode = RequiredMode.REQUIRED) @Nullable
            Integer height) {}

    /**
     * The whole product. A member that is left out is refused, also where null is allowed ({@code JsonProperty}): the client
     * may have forgotten it, and taking it for empty would delete what is stored.
     * <p>
     * The limits are those of the domain, checked here so that every violation is reported with its field.
     */
    public record UpdateProductRequest(
            @NotBlank @Size(max = 300) String name,
            @NotBlank @Size(max = 200) String slug,
            @NotNull ProductStatus status,

            @JsonProperty(required = true) @Nullable UUID brandId,

            @JsonProperty(required = true) @Nullable UUID primaryCategoryId,

            @NotNull @Size(max = 100) List<@NotNull UUID> categoryIds,

            @JsonProperty(required = true) @Nullable @Size(max = 5_000)
            String summary,

            @JsonProperty(required = true) @Nullable @Size(max = 200_000)
            String descriptionHtml,

            @NotNull @Size(max = 100) List<@NotNull @Valid SpecificationRequest> specifications,
            @NotEmpty @Size(max = 100) List<@NotNull @Valid VariantRequest> variants,
            @NotNull @Size(max = 50) List<@NotNull @Valid ImageRequest> media,
            @NotNull @Size(max = 20) List<@NotNull @Valid DocumentRequest> documents,

            @JsonProperty(required = true) @Nullable @Size(max = 300)
            String seoTitle,

            @JsonProperty(required = true) @Nullable @Size(max = 1_000)
            String seoDescription) {}

    public record SpecificationRequest(
            @NotBlank @Size(max = 200) String label,
            @NotBlank @Size(max = 2_000) String value) {}

    /** @param id null for a new variant, which then gets one */
    public record VariantRequest(
            @JsonProperty(required = true) @Nullable UUID id,

            @JsonProperty(required = true) @Nullable @Size(max = 300)
            String name,

            @JsonProperty(required = true) @Nullable @Size(max = 100)
            String sku,

            @JsonProperty(required = true) @Nullable Money price,

            @NotNull Boolean priceVisible) {}

    public record ImageRequest(
            @NotBlank @Size(max = 2_000) String url,

            @JsonProperty(required = true) @Nullable @Size(max = 300)
            String alt,

            @JsonProperty(required = true) @Nullable Integer width,

            @JsonProperty(required = true) @Nullable Integer height) {}

    public record DocumentRequest(
            @NotBlank @Size(max = 300) String name,
            @NotBlank @Size(max = 2_000) String url) {}
}
