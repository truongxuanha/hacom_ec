package vn.oks.catalog.adapter.in.web;

import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import vn.oks.catalog.adapter.in.web.CategoryDtos.CategoryLinkResponse;
import vn.oks.catalog.adapter.in.web.CategoryDtos.CategoryResponse;
import vn.oks.catalog.application.query.GetCategory;
import vn.oks.catalog.application.query.ListTopCategories;

/** The categories, by their current slug: a former one is for the routes to resolve. */
@RestController
@RequestMapping("/api/v1/categories")
class CategoryController {

    private final GetCategory category;
    private final ListTopCategories topCategories;
    private final CategoryWebMapper mapper;

    CategoryController(GetCategory category, ListTopCategories topCategories, CategoryWebMapper mapper) {
        this.category = category;
        this.topCategories = topCategories;
        this.mapper = mapper;
    }

    @GetMapping
    List<CategoryLinkResponse> topCategories() {
        return mapper.toResponses(topCategories.execute());
    }

    @GetMapping("/{slug}")
    CategoryResponse category(@PathVariable String slug) {
        return mapper.toResponse(category.execute(slug));
    }
}
