package vn.oks.catalog.adapter.in.web;

import java.util.List;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.context.request.WebRequest;
import vn.oks.catalog.adapter.in.web.ProductDtos.ProductCardResponse;
import vn.oks.catalog.adapter.in.web.ProductDtos.ProductResponse;
import vn.oks.catalog.application.ProductPage;
import vn.oks.catalog.application.query.GetProductPage;
import vn.oks.catalog.application.query.ListRelatedProducts;
import vn.oks.platform.web.http.ETags;

/** The published products, by their current slug: a former one is for the routes to resolve. */
@RestController
@RequestMapping("/api/v1/products/{slug}")
class ProductController {

    private final GetProductPage productPage;
    private final ListRelatedProducts relatedProducts;
    private final ProductWebMapper mapper;

    ProductController(GetProductPage productPage, ListRelatedProducts relatedProducts, ProductWebMapper mapper) {
        this.productPage = productPage;
        this.relatedProducts = relatedProducts;
        this.mapper = mapper;
    }

    @GetMapping
    ResponseEntity<ProductResponse> product(@PathVariable String slug, WebRequest request) {
        ProductPage page = productPage.execute(slug);
        return ETags.conditional(request, ETags.of(page.revision()), () -> mapper.toResponse(page.content()));
    }

    @GetMapping("/related")
    List<ProductCardResponse> relatedProducts(@PathVariable String slug) {
        return mapper.toResponses(relatedProducts.execute(slug));
    }
}
