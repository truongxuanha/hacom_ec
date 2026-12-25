package vn.oks.catalog.adapter.in.web;

import java.util.List;
import org.mapstruct.Mapper;
import org.mapstruct.ReportingPolicy;
import vn.oks.catalog.adapter.in.web.CategoryDtos.CategoryLinkResponse;
import vn.oks.catalog.adapter.in.web.CategoryDtos.CategoryResponse;
import vn.oks.catalog.application.CategoryPageView;
import vn.oks.catalog.application.CategoryPageView.CategoryLinkView;

/** From what the application layer answers to what the web layer sends. */
@Mapper(componentModel = "spring", unmappedTargetPolicy = ReportingPolicy.ERROR)
interface CategoryWebMapper {

    CategoryResponse toResponse(CategoryPageView view);

    List<CategoryLinkResponse> toResponses(List<CategoryLinkView> views);
}
