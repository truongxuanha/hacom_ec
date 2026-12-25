package vn.oks.catalog.application.command;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.oks.catalog.application.ProductForEdit;
import vn.oks.catalog.application.command.ProductEdit.VariantEdit;
import vn.oks.catalog.application.port.out.HtmlSanitizer;
import vn.oks.catalog.application.port.out.ProductRepository;
import vn.oks.catalog.application.port.out.TaxonomyRepository;
import vn.oks.catalog.domain.BrandId;
import vn.oks.catalog.domain.CatalogErrorCode;
import vn.oks.catalog.domain.Category;
import vn.oks.catalog.domain.CategoryId;
import vn.oks.catalog.domain.Product;
import vn.oks.catalog.domain.ProductContent;
import vn.oks.catalog.domain.ProductId;
import vn.oks.catalog.domain.Variant;
import vn.oks.catalog.domain.VariantId;
import vn.oks.catalog.events.ProductsChanged;
import vn.oks.catalog.events.ProductsChanged.Change;
import vn.oks.platform.persistence.OptimisticLock;
import vn.oks.routing.SlugRegistry;
import vn.oks.routing.SlugRegistry.SlugChange;
import vn.oks.shared.error.DomainException;
import vn.oks.shared.error.PlatformErrorCode;

/** An editor replaces the content of a product. The page, the slug and the audit entry are saved with it or not at all. */
@Service
public class UpdateProduct {

    private final ProductRepository products;
    private final TaxonomyRepository taxonomy;
    private final HtmlSanitizer sanitizer;
    private final ProductStorage storage;
    private final ApplicationEventPublisher events;

    UpdateProduct(
            ProductRepository products,
            TaxonomyRepository taxonomy,
            HtmlSanitizer sanitizer,
            ProductStorage storage,
            ApplicationEventPublisher events) {
        this.products = products;
        this.taxonomy = taxonomy;
        this.sanitizer = sanitizer;
        this.storage = storage;
        this.events = events;
    }

    /**
     * Writes nothing at all when the product is like that already.
     *
     * @param expectedVersion the version the editor has seen
     * @return the product as it is stored now
     * @throws DomainException {@link PlatformErrorCode#NOT_FOUND}; {@link PlatformErrorCode#PRECONDITION_FAILED} when the
     *     product has another version by now; {@link CatalogErrorCode#INVALID_PRODUCT}; {@link
     *     CatalogErrorCode#UNKNOWN_BRAND}, {@link CatalogErrorCode#UNKNOWN_CATEGORY} or {@link
     *     CatalogErrorCode#UNKNOWN_VARIANT} for an id of something that does not exist; and what {@link
     *     SlugRegistry#assign} throws
     */
    @PreAuthorize("hasAuthority('catalog:write')")
    @Transactional
    public ProductForEdit execute(ProductId id, long expectedVersion, ProductEdit edit) {
        // The locks in the order of every write to the catalogue: brands and categories, slugs, products. With the slug
        // first, an import that has written a category and wants the same slug would end in a deadlock with this.
        // Before anything is read, too: a migration that has this lock and changes a table that was read here would
        // wait
        // for this transaction, and this one for the lock.
        taxonomy.lockAgainstChanges();
        Product product = stored(id);
        OptimisticLock.requireSameVersion(product.version(), expectedVersion, "product");
        ProductContent before = product.content();
        ProductContent wanted = contentOf(edit, before);
        if (!product.edit(wanted)) {
            return ProductForEdit.of(product);
        }
        checkReferences(wanted);

        SlugChange slug = storage.assignSlug(product);
        storage.store(product, before);
        List<Change> changes = storage.rebuildPages(Map.of(id, slug));
        if (!changes.isEmpty()) {
            events.publishEvent(new ProductsChanged(changes));
        }
        return ProductForEdit.of(stored(id));
    }

    private Product stored(ProductId id) {
        return products.findById(id)
                .orElseThrow(
                        () -> new DomainException(PlatformErrorCode.NOT_FOUND, "There is no product with this id."));
    }

    private ProductContent contentOf(ProductEdit edit, ProductContent before) {
        return new ProductContent(
                edit.name(),
                edit.slug(),
                edit.status(),
                edit.brandId(),
                edit.primaryCategoryId(),
                edit.categoryIds(),
                edit.summary(),
                sanitizer.sanitize(edit.descriptionHtml()),
                edit.specifications(),
                variantsOf(edit.variants(), before.variants()),
                edit.media(),
                edit.documents(),
                edit.seoTitle(),
                edit.seoDescription());
    }

    private static List<Variant> variantsOf(List<VariantEdit> edits, List<Variant> before) {
        Map<VariantId, Variant> known = before.stream().collect(Collectors.toMap(Variant::id, Function.identity()));
        return edits.stream()
                .map(edit -> {
                    VariantId id = edit.id();
                    if (id == null) {
                        return new Variant(
                                VariantId.newId(), edit.name(), edit.sku(), edit.price(), edit.priceVisible(), null);
                    }
                    Variant existing = known.get(id);
                    if (existing == null) {
                        throw new DomainException(
                                CatalogErrorCode.UNKNOWN_VARIANT,
                                "The product has no variant " + id.value() + "; leave the id out to add one.");
                    }
                    return new Variant(
                            id, edit.name(), edit.sku(), edit.price(), edit.priceVisible(), existing.sourceId());
                })
                .toList();
    }

    private void checkReferences(ProductContent wanted) {
        BrandId brand = wanted.brandId();
        if (brand != null && taxonomy.findBrand(brand).isEmpty()) {
            throw new DomainException(CatalogErrorCode.UNKNOWN_BRAND, "There is no brand " + brand.value() + ".");
        }
        Set<CategoryId> missing = new HashSet<>(wanted.categoryIds());
        taxonomy.findCategories(wanted.categoryIds()).stream().map(Category::id).forEach(missing::remove);
        if (!missing.isEmpty()) {
            throw new DomainException(
                    CatalogErrorCode.UNKNOWN_CATEGORY,
                    "There is no category "
                            + missing.stream()
                                    .map(category -> category.value().toString())
                                    .sorted()
                                    .collect(Collectors.joining(", "))
                            + ".");
        }
    }
}
