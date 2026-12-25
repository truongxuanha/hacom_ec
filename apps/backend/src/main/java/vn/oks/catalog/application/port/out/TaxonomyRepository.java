package vn.oks.catalog.application.port.out;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import vn.oks.catalog.domain.Brand;
import vn.oks.catalog.domain.BrandId;
import vn.oks.catalog.domain.CatalogErrorCode;
import vn.oks.catalog.domain.Category;
import vn.oks.catalog.domain.CategoryId;
import vn.oks.shared.error.DomainException;
import vn.oks.shared.error.PlatformErrorCode;

/**
 * Stores brands and categories. The writes take part in the caller's transaction. Each of them, an insert as well, keeps every
 * other write to brands, categories and products waiting until that transaction ends.
 * <p>
 * Every transaction of this module takes its locks in one order, or it can end in a deadlock with another one: brands and
 * categories first, by writing them or with one of the two methods for it, then slugs, then products in the order of their
 * ids. One that writes brands or categories does so before it calls {@link #lockAgainstChanges()} or stores a product.
 * <p>
 * An update does not touch the public pages: call {@link ProductPageProjector} afterwards.
 */
public interface TaxonomyRepository {

    /**
     * For a change to products: waits for a change to a brand or category that is under way, and holds off the next until the
     * caller's transaction ends. What is read from here afterwards stays true until then. Changes to products do not wait for
     * each other here.
     */
    void lockAgainstChanges();

    /**
     * For a change to brands or categories that depends on what is stored: waits for every change to brands, categories and
     * products that is under way, and holds off the next until the caller's transaction ends. Comes before {@link
     * #lockAgainstChanges()}, never after it.
     */
    void lockForChanges();

    Optional<Brand> findBrand(BrandId id);

    /** Those that exist, in no particular order. */
    List<Brand> findBrandsBySourceIds(Collection<String> sourceIds);

    void insert(Brand brand);

    /**
     * As {@link ProductRepository#update}.
     *
     * @throws DomainException {@link PlatformErrorCode#PRECONDITION_FAILED} when the stored version is another
     */
    void update(Brand brand);

    /** Those that exist, in no particular order. */
    List<Category> findCategories(Collection<CategoryId> ids);

    /** Those that exist, in no particular order. */
    List<Category> findCategoriesBySourceIds(Collection<String> sourceIds);

    /** The current slug of every category there is. */
    Set<String> findCategorySlugs();

    /** The parent must be stored already. */
    void insert(Category category);

    /**
     * As {@link ProductRepository#update}. To rearrange several categories, store parents before their children.
     *
     * @throws DomainException {@link PlatformErrorCode#PRECONDITION_FAILED} when the stored version is another, {@link
     *     CatalogErrorCode#INVALID_CATEGORY} when the category would end up inside one of its own descendants
     */
    void update(Category category);
}
