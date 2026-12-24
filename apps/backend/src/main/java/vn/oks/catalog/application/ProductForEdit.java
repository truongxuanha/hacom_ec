package vn.oks.catalog.application;

import vn.oks.catalog.domain.Product;
import vn.oks.catalog.domain.ProductContent;
import vn.oks.catalog.domain.ProductId;

/**
 * A product as an editor sees it, hidden prices included.
 *
 * @param version what an edit has to name as the state it starts from
 */
public record ProductForEdit(ProductId id, ProductContent content, long version) {

    public static ProductForEdit of(Product product) {
        return new ProductForEdit(product.id(), product.content(), product.version());
    }
}
