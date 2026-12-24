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
import vn.oks.catalog.application.port.out.ProductPageProjector;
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
import vn.oks.routing.EntityRef;
import vn.oks.routing.EntityType;
import vn.oks.routing.SlugRegistry;
import vn.oks.routing.SlugRegistry.SlugChange;
import vn.oks.shared.audit.AuditEntry;
import vn.oks.shared.audit.AuditRecorder;
import vn.oks.shared.error.DomainException;
import vn.oks.shared.error.PlatformErrorCode;

/** An editor replaces the content of a product. The page, the slug and the audit entry are saved with it or not at all. */
@Service
public class UpdateProduct {

    private final ProductRepository products;
    private final TaxonomyRepository taxonomy;
    private final HtmlSanitizer sanitizer;
    private final SlugRegistry slugs;
    private final ProductPageProjector pages;
    private final ApplicationEventPublisher events;
    private final AuditRecorder audit;

    public UpdateProduct(
            ProductRepository products,
            TaxonomyRepository taxonomy,
            HtmlSanitizer sanitizer,
            SlugRegistry slugs,
            ProductPageProjector pages,
            ApplicationEventPublisher events,
            AuditRecorder audit) {
        this.products = products;
        this.taxonomy = taxonomy;
        this.sanitizer = sanitizer;
        this.slugs = slugs;
        this.pages = pages;
        this.events = events;
        this.audit = audit;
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
        Product product = stored(id);
        if (product.version() != expectedVersion) {
            throw new DomainException(
                    PlatformErrorCode.PRECONDITION_FAILED, "The product was changed in the meantime; read it again");
        }
        ProductContent before = product.content();
        ProductContent wanted = contentOf(edit, before);
        if (!product.edit(wanted)) {
            return ProductForEdit.of(product);
        }
        // The locks in the order of every write to the catalogue: brands and categories, slugs, products. With the slug
        // first, an import that has written a category and wants the same slug would end in a deadlock with this.
        taxonomy.lockAgainstChanges();
        checkReferences(wanted);

        // Before the product as well, so that the second of two who want the same slug is told that it is taken.
        EntityRef page = new EntityRef(EntityType.PRODUCT, id.value());
        SlugChange slug = slugs.assign(page, wanted.slug(), product.published());
        products.update(product);
        List<Change> changes = pages.rebuild(List.of(id));
        if (!changes.isEmpty()) {
            events.publishEvent(new ProductsChanged(withAllAddresses(changes, page, slug)));
        }
        audit.record(new AuditEntry(
                "catalog.product-updated", "product", id.value().toString(), ProductChanges.between(before, wanted)));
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

    /**
     * The projector knows the pages before and after. A former slug can be cached too: as a redirect to what is gone now, or
     * as not found from the time the product was hidden.
     */
    private List<Change> withAllAddresses(List<Change> changes, EntityRef page, SlugChange slug) {
        if (slug.previous() == null && !slug.visibilityChanged()) {
            return changes;
        }
        Set<String> all = slugs.slugsOf(page);
        return changes.stream().map(change -> change.withSlugs(all)).toList();
    }
}
