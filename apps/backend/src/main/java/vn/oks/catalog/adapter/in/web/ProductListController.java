package vn.oks.catalog.adapter.in.web;

import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import vn.oks.catalog.adapter.in.web.ProductDtos.ProductListResponse;
import vn.oks.catalog.application.ProductOrder;
import vn.oks.catalog.application.query.ListProducts;
import vn.oks.shared.error.DomainException;
import vn.oks.shared.error.PlatformErrorCode;

/**
 * The lists of published products, 24 to a page.
 * <p>
 * Both parameters are read as text: Spring would take an empty value for a missing one, and {@code 01} or {@code 0x1} for
 * page 1. Each page has one address only, because the caches keep every address on its own.
 */
@RestController
class ProductListController {

    private static final Pattern PAGE_NUMBER = Pattern.compile("[1-9][0-9]{0,3}");

    private final ListProducts products;
    private final ProductWebMapper mapper;

    ProductListController(ListProducts products, ProductWebMapper mapper) {
        this.products = products;
        this.mapper = mapper;
    }

    @GetMapping("/api/v1/products")
    ProductListResponse products(
            @Parameter(schema = @Schema(type = "integer", minimum = "1", maximum = "9999", defaultValue = "1"))
                    @RequestParam(required = false)
                    @Nullable
                    String page,
            @Parameter(
                            schema =
                                    @Schema(
                                            type = "string",
                                            allowableValues = {"newest", "name-asc", "name-desc"},
                                            defaultValue = "newest"))
                    @RequestParam(required = false)
                    @Nullable
                    String sort) {
        return mapper.toResponse(products.all(order(sort), number(page)));
    }

    @GetMapping("/api/v1/categories/{slug}/products")
    ProductListResponse productsOfCategory(
            @PathVariable String slug,
            @Parameter(schema = @Schema(type = "integer", minimum = "1", maximum = "9999", defaultValue = "1"))
                    @RequestParam(required = false)
                    @Nullable
                    String page,
            @Parameter(
                            schema =
                                    @Schema(
                                            type = "string",
                                            allowableValues = {"newest", "name-asc", "name-desc"},
                                            defaultValue = "newest"))
                    @RequestParam(required = false)
                    @Nullable
                    String sort) {
        return mapper.toResponse(products.inCategory(slug, order(sort), number(page)));
    }

    private static int number(@Nullable String page) {
        if (page == null) {
            return 1;
        }
        if (!PAGE_NUMBER.matcher(page).matches()) {
            throw new DomainException(PlatformErrorCode.INVALID_PAGING, "page must be a number from 1 to 9999.");
        }
        return Integer.parseInt(page);
    }

    private static ProductOrder order(@Nullable String sort) {
        return switch (sort) {
            case null -> ProductOrder.NEWEST;
            case "newest" -> ProductOrder.NEWEST;
            case "name-asc" -> ProductOrder.NAME_ASC;
            case "name-desc" -> ProductOrder.NAME_DESC;
            default ->
                throw new DomainException(
                        PlatformErrorCode.INVALID_SORT, "sort must be newest, name-asc or name-desc.");
        };
    }
}
