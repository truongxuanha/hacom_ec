package vn.oks.catalog.adapter.in.web;

import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import vn.oks.catalog.adapter.in.web.AdminProductDtos.AdminProductResponse;
import vn.oks.catalog.adapter.in.web.AdminProductDtos.UpdateProductRequest;
import vn.oks.catalog.application.ProductForEdit;
import vn.oks.catalog.application.command.UpdateProduct;
import vn.oks.catalog.application.query.GetProductForEdit;
import vn.oks.catalog.domain.ProductId;
import vn.oks.platform.web.http.ETags;
import vn.oks.platform.web.http.IfMatch;

/** The products as an editor sees and changes them, by id: the slug is one of the things that change. */
@RestController
@RequestMapping("/api/v1/admin/products/{id}")
class AdminProductController {

    private final GetProductForEdit productForEdit;
    private final UpdateProduct updateProduct;
    private final AdminProductWebMapper mapper;

    AdminProductController(
            GetProductForEdit productForEdit, UpdateProduct updateProduct, AdminProductWebMapper mapper) {
        this.productForEdit = productForEdit;
        this.updateProduct = updateProduct;
        this.mapper = mapper;
    }

    @GetMapping
    ResponseEntity<AdminProductResponse> productForEdit(@PathVariable UUID id) {
        return answer(productForEdit.execute(new ProductId(id)));
    }

    /** Answers with the product as it is stored: with cleaned HTML, and with the ids of new variants. */
    @PutMapping
    ResponseEntity<AdminProductResponse> updateProduct(
            @PathVariable UUID id, IfMatch ifMatch, @Valid @RequestBody UpdateProductRequest body) {
        return answer(updateProduct.execute(new ProductId(id), ifMatch.version(), mapper.toEdit(body)));
    }

    private ResponseEntity<AdminProductResponse> answer(ProductForEdit product) {
        return ETags.versioned(mapper.toResponse(product.id(), product.content()), product.version());
    }
}
