package vn.oks.catalog.domain;

import org.jmolecules.ddd.annotation.AggregateRoot;
import org.jmolecules.ddd.annotation.Identity;
import org.jspecify.annotations.Nullable;

/** Something OKS offers, with a page of its own. */
@AggregateRoot
public final class Product {

    @Identity
    private final ProductId id;

    private final @Nullable String sourceId;

    /** As read: the repository refuses to store changes when the stored one has moved on. */
    private final long version;

    private ProductContent content;

    private Product(ProductId id, @Nullable String sourceId, ProductContent content, long version) {
        this.id = id;
        this.sourceId = sourceId;
        this.content = content;
        this.version = version;
    }

    /** @param sourceId its id in the system it is imported from, or null when it was made here */
    public static Product create(ProductId id, @Nullable String sourceId, ProductContent content) {
        return new Product(id, sourceId, content, 0);
    }

    /** A product as it was stored; for the repository. */
    public static Product restore(ProductId id, @Nullable String sourceId, ProductContent content, long version) {
        return new Product(id, sourceId, content, version);
    }

    /**
     * Replaces the content.
     *
     * @return false when it was the same already, so there is nothing to store and no page to refresh
     */
    public boolean edit(ProductContent wanted) {
        if (wanted.equals(content)) {
            return false;
        }
        content = wanted;
        return true;
    }

    public ProductId id() {
        return id;
    }

    public @Nullable String sourceId() {
        return sourceId;
    }

    public ProductContent content() {
        return content;
    }

    /** Whether the public can see it. */
    public boolean published() {
        return content.status() == ProductStatus.PUBLISHED;
    }

    public long version() {
        return version;
    }

    @Override
    public String toString() {
        return "Product[id=" + id.value() + "]";
    }
}
