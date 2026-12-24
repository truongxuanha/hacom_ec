package vn.oks.catalog.adapter.in.web;

import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.mapstruct.Mapper;
import org.mapstruct.ReportingPolicy;
import vn.oks.catalog.adapter.in.web.AdminProductDtos.AdminProductResponse;
import vn.oks.catalog.adapter.in.web.AdminProductDtos.UpdateProductRequest;
import vn.oks.catalog.application.command.ProductEdit;
import vn.oks.catalog.domain.BrandId;
import vn.oks.catalog.domain.CategoryId;
import vn.oks.catalog.domain.HttpsUrl;
import vn.oks.catalog.domain.ProductContent;
import vn.oks.catalog.domain.ProductId;
import vn.oks.catalog.domain.VariantId;

/** Between the JSON of the admin and the types of the application layer, where each id has a type of its own. */
@Mapper(componentModel = "spring", unmappedTargetPolicy = ReportingPolicy.ERROR)
interface AdminProductWebMapper {

    /** @throws vn.oks.shared.error.DomainException when a value breaks a rule of the domain */
    ProductEdit toEdit(UpdateProductRequest request);

    AdminProductResponse toResponse(ProductId id, ProductContent content);

    default UUID toUuid(ProductId id) {
        return id.value();
    }

    default UUID toUuid(VariantId id) {
        return id.value();
    }

    default @Nullable UUID toUuid(@Nullable BrandId id) {
        return id == null ? null : id.value();
    }

    default @Nullable UUID toUuid(@Nullable CategoryId id) {
        return id == null ? null : id.value();
    }

    /** In the same order every time. */
    default List<UUID> toUuids(Set<CategoryId> ids) {
        return ids.stream().map(CategoryId::value).sorted().toList();
    }

    default @Nullable BrandId toBrandId(@Nullable UUID id) {
        return id == null ? null : new BrandId(id);
    }

    default @Nullable CategoryId toCategoryId(@Nullable UUID id) {
        return id == null ? null : new CategoryId(id);
    }

    default @Nullable VariantId toVariantId(@Nullable UUID id) {
        return id == null ? null : new VariantId(id);
    }

    default HttpsUrl toUrl(String address) {
        return new HttpsUrl(address);
    }

    default String toAddress(HttpsUrl url) {
        return url.value();
    }
}
