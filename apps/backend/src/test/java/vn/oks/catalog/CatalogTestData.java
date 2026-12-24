package vn.oks.catalog;

import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.boot.test.context.TestComponent;
import vn.oks.catalog.application.port.out.ProductPageProjector;
import vn.oks.catalog.application.port.out.ProductRepository;
import vn.oks.catalog.application.port.out.TaxonomyRepository;
import vn.oks.catalog.domain.Brand;
import vn.oks.catalog.domain.BrandId;
import vn.oks.catalog.domain.Category;
import vn.oks.catalog.domain.CategoryId;
import vn.oks.catalog.domain.Product;
import vn.oks.catalog.domain.ProductContent;
import vn.oks.catalog.domain.ProductId;
import vn.oks.catalog.events.ProductsChanged;
import vn.oks.routing.EntityRef;
import vn.oks.routing.EntityType;
import vn.oks.routing.SlugRegistry;

/** Stores and changes entities for tests; every one has a slug of its own. */
@TestComponent
public class CatalogTestData {

    private final ProductRepository products;
    private final TaxonomyRepository taxonomy;
    private final ProductPageProjector projector;
    private final SlugRegistry slugs;

    CatalogTestData(
            ProductRepository products,
            TaxonomyRepository taxonomy,
            ProductPageProjector projector,
            SlugRegistry slugs) {
        this.products = products;
        this.taxonomy = taxonomy;
        this.projector = projector;
        this.slugs = slugs;
    }

    public Brand brand(String name) {
        Brand brand = Brand.create(BrandId.newId(), null, name);
        taxonomy.insert(brand);
        return brand;
    }

    public Category category(String name, @Nullable Category parent) {
        CategoryId id = CategoryId.newId();
        Category category = Category.create(
                id,
                null,
                new Category.Content(
                        name, "category-" + id.value(), parent == null ? null : parent.id(), 0, null, null));
        taxonomy.insert(category);
        return category;
    }

    public Product product(ContentBuilder content) {
        return product(content.build());
    }

    public Product product(ProductContent content) {
        Product product = Product.create(ProductId.newId(), null, content);
        products.insert(product);
        return product;
    }

    /** With its page. */
    public Product shown(ContentBuilder content) {
        Product product = product(content);
        rebuild(product);
        return product;
    }

    /** With its page and its slug, as the use cases leave a product behind, and with the locks in the same order. */
    public Product complete(ContentBuilder content) {
        Product product = Product.create(ProductId.newId(), null, content.build());
        taxonomy.lockAgainstChanges();
        slugs.assign(
                new EntityRef(EntityType.PRODUCT, product.id().value()),
                product.content().slug(),
                product.published());
        products.insert(product);
        rebuild(product);
        return product;
    }

    public List<ProductsChanged.Change> rebuild(Product... changed) {
        return projector.rebuild(Arrays.stream(changed).map(Product::id).toList());
    }

    /** Stores the new content and rebuilds the page. */
    public List<ProductsChanged.Change> edit(Product product, ContentBuilder content) {
        Product stored = products.findById(product.id()).orElseThrow();
        stored.edit(content.build());
        products.update(stored);
        return rebuild(stored);
    }

    public Brand storedBrand(Brand brand) {
        return taxonomy.findBrand(brand.id()).orElseThrow();
    }

    public Category storedCategory(Category category) {
        return taxonomy.findCategories(List.of(category.id())).getFirst();
    }

    /** Without rebuilding any page. */
    public void rename(Brand brand, String name) {
        Brand stored = storedBrand(brand);
        stored.rename(name);
        taxonomy.update(stored);
    }

    /** Without rebuilding any page. */
    public void change(Category category, Category.Content content) {
        Category stored = storedCategory(category);
        stored.edit(content);
        taxonomy.update(stored);
    }

    public static String unique(String prefix) {
        return prefix + "-" + UUID.randomUUID();
    }
}
