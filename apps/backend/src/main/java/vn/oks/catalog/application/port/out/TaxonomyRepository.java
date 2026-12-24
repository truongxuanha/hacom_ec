package vn.oks.catalog.application.port.out;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import vn.oks.catalog.domain.Brand;
import vn.oks.catalog.domain.BrandId;
import vn.oks.catalog.domain.CatalogErrorCode;
import vn.oks.catalog.domain.Category;
import vn.oks.catalog.domain.CategoryId;
import vn.oks.shared.error.DomainException;
import vn.oks.shared.error.PlatformErrorCode;

/**
 * Stores brands and categories. The writes take part in the caller's transaction. Each of them, an insert as well, keeps every
 * other write to brands, categories and products waiting until that transaction ends. A transaction that writes both has to
 * write all of its brands and categories before its first product, or it can end in a deadlock with another one.
 * <p>
 * An update does not touch the public pages: call {@link ProductPageProjector} afterwards.
 */
public interface TaxonomyRepository {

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
