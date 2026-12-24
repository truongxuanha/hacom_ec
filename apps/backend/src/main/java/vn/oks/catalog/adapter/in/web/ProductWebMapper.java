package vn.oks.catalog.adapter.in.web;

import java.util.List;
import org.mapstruct.Mapper;
import org.mapstruct.ReportingPolicy;
import vn.oks.catalog.adapter.in.web.ProductDtos.ProductCardResponse;
import vn.oks.catalog.adapter.in.web.ProductDtos.ProductResponse;
import vn.oks.catalog.application.ProductCardView;
import vn.oks.catalog.application.ProductPageView;

/** From what the application layer answers to what the web layer sends. */
@Mapper(componentModel = "spring", unmappedTargetPolicy = ReportingPolicy.ERROR)
interface ProductWebMapper {

    ProductResponse toResponse(ProductPageView view);

    List<ProductCardResponse> toResponses(List<ProductCardView> views);
}
