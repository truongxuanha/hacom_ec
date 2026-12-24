package vn.oks.catalog.adapter.out.persistence;

import static vn.oks.jooq.catalog.Tables.PRODUCTS;
import static vn.oks.jooq.catalog.Tables.PRODUCT_CATEGORIES;
import static vn.oks.jooq.catalog.Tables.PRODUCT_DOCUMENTS;
import static vn.oks.jooq.catalog.Tables.PRODUCT_MEDIA;
import static vn.oks.jooq.catalog.Tables.PRODUCT_VARIANTS;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.BiFunction;
import org.jooq.DSLContext;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;
import vn.oks.catalog.application.port.out.ProductRepository;
import vn.oks.catalog.domain.BrandId;
import vn.oks.catalog.domain.CategoryId;
import vn.oks.catalog.domain.Document;
import vn.oks.catalog.domain.MediaItem;
import vn.oks.catalog.domain.Product;
import vn.oks.catalog.domain.ProductContent;
import vn.oks.catalog.domain.ProductId;
import vn.oks.catalog.domain.Variant;
import vn.oks.jooq.catalog.tables.records.ProductCategoriesRecord;
import vn.oks.jooq.catalog.tables.records.ProductDocumentsRecord;
import vn.oks.jooq.catalog.tables.records.ProductMediaRecord;
import vn.oks.jooq.catalog.tables.records.ProductVariantsRecord;
import vn.oks.jooq.catalog.tables.records.ProductsRecord;
import vn.oks.platform.persistence.ChildRowsSynchronizer;
import vn.oks.platform.persistence.CurrentActor;
import vn.oks.shared.error.DomainException;
import vn.oks.shared.error.PlatformErrorCode;
import vn.oks.shared.money.Money;

@Repository
class JooqProductRepository implements ProductRepository {

    private final DSLContext dsl;
    private final Clock clock;
    private final JsonMapper json;

    JooqProductRepository(DSLContext dsl, Clock clock, JsonMapper json) {
        this.dsl = dsl;
        this.clock = clock;
        this.json = json;
    }

    @Override
    public Optional<Product> findById(ProductId id) {
        return ProductRows.fetch(dsl, json, PRODUCTS.ID.eq(id.value())).stream().findFirst();
    }

    @Override
    public List<Product> findBySourceIds(Collection<String> sourceIds) {
        return ProductRows.fetch(dsl, json, PRODUCTS.SOURCE_ID.in(sourceIds));
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void insert(Product product) {
        TaxonomyLock.forProductChange(dsl);
        OffsetDateTime now = now();
        UUID actor = CurrentActor.id();
        dsl.insertInto(PRODUCTS)
                .set(PRODUCTS.ID, product.id().value())
                .set(PRODUCTS.SOURCE_ID, product.sourceId())
                .set(columns(product.content()))
                .set(PRODUCTS.VERSION, product.version())
                .set(PRODUCTS.CREATED_AT, now)
                .set(PRODUCTS.UPDATED_AT, now)
                .set(PRODUCTS.CREATED_BY, actor)
                .set(PRODUCTS.UPDATED_BY, actor)
                .execute();
        syncChildren(product);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void update(Product product) {
        TaxonomyLock.forProductChange(dsl);
        // The version in the condition is the lock: of two changes made to the same reading, the second finds no row.
        int updated = dsl.update(PRODUCTS)
                .set(columns(product.content()))
                .set(PRODUCTS.VERSION, product.version() + 1)
                .set(PRODUCTS.UPDATED_AT, now())
                .set(PRODUCTS.UPDATED_BY, CurrentActor.id())
                .where(PRODUCTS.ID.eq(product.id().value()))
                .and(PRODUCTS.VERSION.eq(product.version()))
                .execute();
        if (updated == 0) {
            throw new DomainException(
                    PlatformErrorCode.PRECONDITION_FAILED, "The product was changed in the meantime; read it again");
        }
        syncChildren(product);
    }

    /** The content that is kept in the row of the product itself. */
    private ProductsRecord columns(ProductContent content) {
        BrandId brand = content.brandId();
        CategoryId primary = content.primaryCategoryId();
        ProductsRecord row = new ProductsRecord();
        row.set(PRODUCTS.NAME, content.name());
        row.set(PRODUCTS.SLUG, content.slug());
        row.set(PRODUCTS.STATUS, content.status().name());
        row.set(PRODUCTS.BRAND_ID, brand == null ? null : brand.value());
        row.set(PRODUCTS.PRIMARY_CATEGORY_ID, primary == null ? null : primary.value());
        row.set(PRODUCTS.SUMMARY, content.summary());
        row.set(PRODUCTS.DESCRIPTION_HTML, content.descriptionHtml());
        row.set(PRODUCTS.SPECS, ProductRows.toJson(json, content.specifications()));
        row.set(PRODUCTS.SEO_TITLE, content.seoTitle());
        row.set(PRODUCTS.SEO_DESCRIPTION, content.seoDescription());
        return row;
    }

    private void syncChildren(Product product) {
        UUID id = product.id().value();
        ProductContent content = product.content();
        ChildRowsSynchronizer.sync(
                dsl,
                PRODUCT_CATEGORIES,
                PRODUCT_CATEGORIES.PRODUCT_ID.eq(id),
                List.of(PRODUCT_CATEGORIES.PRODUCT_ID, PRODUCT_CATEGORIES.CATEGORY_ID),
                content.categoryIds().stream()
                        .map(category -> categoryRow(id, category))
                        .toList());
        ChildRowsSynchronizer.sync(
                dsl,
                PRODUCT_VARIANTS,
                PRODUCT_VARIANTS.PRODUCT_ID.eq(id),
                List.of(PRODUCT_VARIANTS.PRODUCT_ID, PRODUCT_VARIANTS.ID),
                numbered(content.variants(), (variant, position) -> variantRow(id, variant, position)));
        ChildRowsSynchronizer.sync(
                dsl,
                PRODUCT_MEDIA,
                PRODUCT_MEDIA.PRODUCT_ID.eq(id),
                List.of(PRODUCT_MEDIA.PRODUCT_ID, PRODUCT_MEDIA.POSITION),
                numbered(content.media(), (item, position) -> mediaRow(id, item, position)));
        ChildRowsSynchronizer.sync(
                dsl,
                PRODUCT_DOCUMENTS,
                PRODUCT_DOCUMENTS.PRODUCT_ID.eq(id),
                List.of(PRODUCT_DOCUMENTS.PRODUCT_ID, PRODUCT_DOCUMENTS.POSITION),
                numbered(content.documents(), (document, position) -> documentRow(id, document, position)));
    }

    private static ProductCategoriesRecord categoryRow(UUID productId, CategoryId category) {
        ProductCategoriesRecord row = new ProductCategoriesRecord();
        row.set(PRODUCT_CATEGORIES.PRODUCT_ID, productId);
        row.set(PRODUCT_CATEGORIES.CATEGORY_ID, category.value());
        return row;
    }

    private static ProductVariantsRecord variantRow(UUID productId, Variant variant, int position) {
        Money price = variant.price();
        ProductVariantsRecord row = new ProductVariantsRecord();
        row.set(PRODUCT_VARIANTS.PRODUCT_ID, productId);
        row.set(PRODUCT_VARIANTS.ID, variant.id().value());
        row.set(PRODUCT_VARIANTS.POSITION, position);
        row.set(PRODUCT_VARIANTS.NAME, variant.name());
        row.set(PRODUCT_VARIANTS.SKU, variant.sku());
        row.set(PRODUCT_VARIANTS.PRICE, price == null ? null : price.amount());
        row.set(PRODUCT_VARIANTS.CURRENCY, price == null ? null : price.currency());
        row.set(PRODUCT_VARIANTS.PRICE_VISIBLE, variant.priceVisible());
        row.set(PRODUCT_VARIANTS.SOURCE_ID, variant.sourceId());
        return row;
    }

    private static ProductMediaRecord mediaRow(UUID productId, MediaItem item, int position) {
        ProductMediaRecord row = new ProductMediaRecord();
        row.set(PRODUCT_MEDIA.PRODUCT_ID, productId);
        row.set(PRODUCT_MEDIA.POSITION, position);
        row.set(PRODUCT_MEDIA.URL, item.url().value());
        row.set(PRODUCT_MEDIA.ALT, item.alt());
        row.set(PRODUCT_MEDIA.WIDTH, item.width());
        row.set(PRODUCT_MEDIA.HEIGHT, item.height());
        return row;
    }

    private static ProductDocumentsRecord documentRow(UUID productId, Document document, int position) {
        ProductDocumentsRecord row = new ProductDocumentsRecord();
        row.set(PRODUCT_DOCUMENTS.PRODUCT_ID, productId);
        row.set(PRODUCT_DOCUMENTS.POSITION, position);
        row.set(PRODUCT_DOCUMENTS.NAME, document.name());
        row.set(PRODUCT_DOCUMENTS.URL, document.url().value());
        return row;
    }

    /** One row for each element, with its place in the list. */
    private static <T, R> List<R> numbered(List<T> elements, BiFunction<T, Integer, R> toRow) {
        List<R> rows = new ArrayList<>(elements.size());
        for (T element : elements) {
            rows.add(toRow.apply(element, rows.size()));
        }
        return rows;
    }

    private OffsetDateTime now() {
        return clock.instant().atOffset(ZoneOffset.UTC);
    }
}
