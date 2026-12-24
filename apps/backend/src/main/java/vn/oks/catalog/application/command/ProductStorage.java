package vn.oks.catalog.application.command;

import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;
import vn.oks.catalog.application.port.out.ProductPageProjector;
import vn.oks.catalog.application.port.out.ProductRepository;
import vn.oks.catalog.domain.Product;
import vn.oks.catalog.domain.ProductContent;
import vn.oks.catalog.domain.ProductId;
import vn.oks.catalog.events.ProductsChanged.Change;
import vn.oks.routing.EntityRef;
import vn.oks.routing.EntityType;
import vn.oks.routing.SlugRegistry;
import vn.oks.routing.SlugRegistry.SlugChange;
import vn.oks.shared.audit.AuditEntry;
import vn.oks.shared.audit.AuditRecorder;

/**
 * The steps of storing products, whoever changes them. In the transaction of the caller, which holds the lock on brands and
 * categories, and in this order for all of its products: the slugs, the products by id, the pages.
 */
@Component
class ProductStorage {

    private final ProductRepository products;
    private final SlugRegistry slugs;
    private final ProductPageProjector pages;
    private final AuditRecorder audit;

    ProductStorage(ProductRepository products, SlugRegistry slugs, ProductPageProjector pages, AuditRecorder audit) {
        this.products = products;
        this.slugs = slugs;
        this.pages = pages;
        this.audit = audit;
    }

    /** Before the product, so that the second of two who want the same slug is told that it is taken. */
    SlugChange assignSlug(Product product) {
        return slugs.assign(page(product.id()), product.content().slug(), product.published());
    }

    /** @param before the content that is stored, or null for a new product */
    void store(Product product, @Nullable ProductContent before) {
        if (before == null) {
            products.insert(product);
            return;
        }
        products.update(product);
        audit.record(new AuditEntry(
                "catalog.product-updated",
                "product",
                product.id().value().toString(),
                ProductChanges.between(before, product.content())));
    }

    /** @return the changes to publish */
    List<Change> rebuildPages(Map<ProductId, SlugChange> stored) {
        return pages.rebuild(stored.keySet()).stream()
                .map(change -> withAllAddresses(change, stored.get(new ProductId(change.productId()))))
                .toList();
    }

    /**
     * The projector knows the pages before and after. A former slug can be cached too: as a redirect to what is gone now, or
     * as not found from the time the product was hidden.
     */
    private Change withAllAddresses(Change change, @Nullable SlugChange slug) {
        if (slug == null || (slug.previous() == null && !slug.visibilityChanged())) {
            return change;
        }
        return change.withSlugs(slugs.slugsOf(page(new ProductId(change.productId()))));
    }

    private static EntityRef page(ProductId id) {
        return new EntityRef(EntityType.PRODUCT, id.value());
    }
}
