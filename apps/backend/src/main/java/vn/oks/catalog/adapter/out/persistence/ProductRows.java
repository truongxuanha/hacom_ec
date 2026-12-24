package vn.oks.catalog.adapter.out.persistence;

import static vn.oks.jooq.catalog.Tables.PRODUCTS;
import static vn.oks.jooq.catalog.Tables.PRODUCT_CATEGORIES;
import static vn.oks.jooq.catalog.Tables.PRODUCT_DOCUMENTS;
import static vn.oks.jooq.catalog.Tables.PRODUCT_MEDIA;
import static vn.oks.jooq.catalog.Tables.PRODUCT_VARIANTS;

import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.jooq.Condition;
import org.jooq.DSLContext;
import org.jooq.Field;
import org.jooq.JSONB;
import org.jooq.impl.DSL;
import org.jspecify.annotations.Nullable;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;
import vn.oks.catalog.domain.BrandId;
import vn.oks.catalog.domain.CategoryId;
import vn.oks.catalog.domain.Document;
import vn.oks.catalog.domain.HttpsUrl;
import vn.oks.catalog.domain.MediaItem;
import vn.oks.catalog.domain.Product;
import vn.oks.catalog.domain.ProductContent;
import vn.oks.catalog.domain.ProductId;
import vn.oks.catalog.domain.ProductStatus;
import vn.oks.catalog.domain.Specification;
import vn.oks.catalog.domain.Variant;
import vn.oks.catalog.domain.VariantId;
import vn.oks.shared.money.Money;

/** Reads whole products, however many, in one statement: their parts all belong to the same moment. */
final class ProductRows {

    private static final TypeReference<List<Specification>> SPECIFICATIONS = new TypeReference<>() {};

    private static final Field<Set<CategoryId>> CATEGORIES = DSL.multiset(DSL.select(PRODUCT_CATEGORIES.CATEGORY_ID)
                    .from(PRODUCT_CATEGORIES)
                    .where(PRODUCT_CATEGORIES.PRODUCT_ID.eq(PRODUCTS.ID)))
            .convertFrom(rows -> rows.intoSet(row -> new CategoryId(row.value1())));

    private static final Field<List<Variant>> VARIANTS = DSL.multiset(DSL.select(
                            PRODUCT_VARIANTS.ID,
                            PRODUCT_VARIANTS.NAME,
                            PRODUCT_VARIANTS.SKU,
                            PRODUCT_VARIANTS.PRICE,
                            PRODUCT_VARIANTS.CURRENCY,
                            PRODUCT_VARIANTS.PRICE_VISIBLE,
                            PRODUCT_VARIANTS.SOURCE_ID)
                    .from(PRODUCT_VARIANTS)
                    .where(PRODUCT_VARIANTS.PRODUCT_ID.eq(PRODUCTS.ID))
                    .orderBy(PRODUCT_VARIANTS.POSITION))
            .convertFrom(rows -> rows.map(row -> new Variant(
                    new VariantId(row.value1()),
                    row.value2(),
                    row.value3(),
                    row.value4() == null ? null : new Money(row.value4(), row.value5()),
                    row.value6(),
                    row.value7())));

    private static final Field<List<MediaItem>> MEDIA = DSL.multiset(
                    DSL.select(PRODUCT_MEDIA.URL, PRODUCT_MEDIA.ALT, PRODUCT_MEDIA.WIDTH, PRODUCT_MEDIA.HEIGHT)
                            .from(PRODUCT_MEDIA)
                            .where(PRODUCT_MEDIA.PRODUCT_ID.eq(PRODUCTS.ID))
                            .orderBy(PRODUCT_MEDIA.POSITION))
            .convertFrom(rows -> rows.map(
                    row -> new MediaItem(new HttpsUrl(row.value1()), row.value2(), row.value3(), row.value4())));

    private static final Field<List<Document>> DOCUMENTS = DSL.multiset(
                    DSL.select(PRODUCT_DOCUMENTS.NAME, PRODUCT_DOCUMENTS.URL)
                            .from(PRODUCT_DOCUMENTS)
                            .where(PRODUCT_DOCUMENTS.PRODUCT_ID.eq(PRODUCTS.ID))
                            .orderBy(PRODUCT_DOCUMENTS.POSITION))
            .convertFrom(rows -> rows.map(row -> new Document(row.value1(), new HttpsUrl(row.value2()))));

    private ProductRows() {}

    static List<Product> fetch(DSLContext dsl, JsonMapper json, Condition condition) {
        return dsl.select(
                        PRODUCTS.ID,
                        PRODUCTS.NAME,
                        PRODUCTS.SLUG,
                        PRODUCTS.STATUS,
                        PRODUCTS.BRAND_ID,
                        PRODUCTS.PRIMARY_CATEGORY_ID,
                        PRODUCTS.SUMMARY,
                        PRODUCTS.DESCRIPTION_HTML,
                        PRODUCTS.SPECS,
                        PRODUCTS.SEO_TITLE,
                        PRODUCTS.SEO_DESCRIPTION,
                        PRODUCTS.SOURCE_ID,
                        PRODUCTS.VERSION,
                        CATEGORIES,
                        VARIANTS,
                        MEDIA,
                        DOCUMENTS)
                .from(PRODUCTS)
                .where(condition)
                .fetch(row -> Product.restore(
                        new ProductId(row.get(PRODUCTS.ID)),
                        row.get(PRODUCTS.SOURCE_ID),
                        new ProductContent(
                                row.get(PRODUCTS.NAME),
                                row.get(PRODUCTS.SLUG),
                                ProductStatus.valueOf(row.get(PRODUCTS.STATUS)),
                                brandId(row.get(PRODUCTS.BRAND_ID)),
                                categoryId(row.get(PRODUCTS.PRIMARY_CATEGORY_ID)),
                                row.get(CATEGORIES),
                                row.get(PRODUCTS.SUMMARY),
                                row.get(PRODUCTS.DESCRIPTION_HTML),
                                json.readValue(row.get(PRODUCTS.SPECS).data(), SPECIFICATIONS),
                                row.get(VARIANTS),
                                row.get(MEDIA),
                                row.get(DOCUMENTS),
                                row.get(PRODUCTS.SEO_TITLE),
                                row.get(PRODUCTS.SEO_DESCRIPTION)),
                        row.get(PRODUCTS.VERSION)));
    }

    /** What {@link #fetch} reads the specifications from. */
    static JSONB toJson(JsonMapper json, List<Specification> specifications) {
        return JSONB.valueOf(json.writeValueAsString(specifications));
    }

    private static @Nullable BrandId brandId(@Nullable UUID id) {
        return id == null ? null : new BrandId(id);
    }

    private static @Nullable CategoryId categoryId(@Nullable UUID id) {
        return id == null ? null : new CategoryId(id);
    }
}
