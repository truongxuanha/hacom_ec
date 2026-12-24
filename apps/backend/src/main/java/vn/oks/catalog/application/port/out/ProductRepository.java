package vn.oks.catalog.application.port.out;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.jspecify.annotations.Nullable;
import vn.oks.catalog.domain.Product;
import vn.oks.catalog.domain.ProductId;
import vn.oks.shared.error.DomainException;
import vn.oks.shared.error.PlatformErrorCode;

/**
 * Stores products. The writes take part in the caller's transaction and wait for a change to a brand or category that is
 * under way. They do not touch the public page: call {@link ProductPageProjector} afterwards.
 * <p>
 * A transaction that writes several products writes them in the order of their ids, as the projector does. Two that share
 * products then wait for each other instead of ending in a deadlock. {@link TaxonomyRepository} says what comes before them.
 */
public interface ProductRepository {

    Optional<Product> findById(ProductId id);

    /** Those that exist, in no particular order. */
    List<Product> findBySourceIds(Collection<String> sourceIds);

    /**
     * The next published products in the order of their ids.
     *
     * @param after the last one of the call before, or null to start with the first
     */
    List<ProductId> findPublished(@Nullable ProductId after, int limit);

    void insert(Product product);

    /**
     * Stores the changes, unless someone else has stored theirs since the product was read. The stored version goes up by
     * one; the object keeps the one it was read with, so read the product again to change it again.
     *
     * @throws DomainException {@link PlatformErrorCode#PRECONDITION_FAILED} when the stored version is another
     */
    void update(Product product);
}
