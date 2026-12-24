package vn.oks.catalog.adapter.out.query;

import static vn.oks.jooq.catalog.Tables.PRODUCTS;
import static vn.oks.jooq.catalog.Tables.PRODUCT_PAGE_VIEW;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.jooq.Condition;
import org.jooq.DSLContext;
import org.jooq.Field;
import org.jooq.JSONB;
import org.jooq.Record4;
import org.jooq.Select;
import org.jooq.Table;
import org.jooq.TableField;
import org.jooq.impl.DSL;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.json.JsonMapper;
import vn.oks.catalog.application.PictureProblem.ProductWithPicture;
import vn.oks.catalog.application.ProductCardView;
import vn.oks.catalog.application.ProductPage;
import vn.oks.catalog.application.ProductPageView;
import vn.oks.catalog.application.port.out.ProductPages;
import vn.oks.jooq.catalog.tables.records.ProductPageViewRecord;

@Repository
class JooqProductPages implements ProductPages {

    private static final int MAX_RELATED = 5;

    /** Sorts before every id there is. */
    private static final UUID LOWEST = new UUID(0, 0);

    private static final vn.oks.jooq.catalog.tables.ProductPageView ASKED = PRODUCT_PAGE_VIEW.as("asked");
    private static final Field<Integer> RANK = DSL.field(DSL.name("rank"), Integer.class);

    private final DSLContext dsl;
    private final JsonMapper json;

    JooqProductPages(DSLContext dsl, JsonMapper json) {
        this.dsl = dsl;
        this.json = json;
    }

    @Override
    public Optional<ProductPage> findBySlug(String slug) {
        return dsl.select(PRODUCT_PAGE_VIEW.PAGE, PRODUCT_PAGE_VIEW.REVISION)
                .from(PRODUCT_PAGE_VIEW)
                .where(PRODUCT_PAGE_VIEW.SLUG.eq(slug))
                .fetchOptional(row ->
                        new ProductPage(json.readValue(row.value1().data(), ProductPageView.class), row.value2()));
    }

    /**
     * A few searches of five rows each, all of which the index on category, brand and product answers in its order. One for
     * "another brand" would read past every product of the same brand; sorting by "is it the same brand" would read the whole
     * category.
     */
    @Override
    public List<ProductCardView> findRelated(String slug) {
        Field<UUID> brand = ofAsked(slug, ASKED.BRAND_ID);
        // For a product without a brand the first two find nothing, and the third all brands there are.
        Condition sameBrand = PRODUCT_PAGE_VIEW.BRAND_ID.eq(brand);
        Condition brandsBefore = PRODUCT_PAGE_VIEW.BRAND_ID.lt(brand);
        Condition brandsAfter = PRODUCT_PAGE_VIEW.BRAND_ID.gt(DSL.coalesce(brand, DSL.inline(LOWEST)));
        return dsl
                .selectFrom(inSameCategory(slug, 0, sameBrand)
                        .unionAll(inSameCategory(slug, 1, brandsBefore))
                        .unionAll(inSameCategory(slug, 1, brandsAfter))
                        .unionAll(inSameCategory(slug, 1, PRODUCT_PAGE_VIEW.BRAND_ID.isNull()))
                        .asTable("related"))
                .orderBy(
                        RANK,
                        DSL.field(PRODUCT_PAGE_VIEW.BRAND_ID.getUnqualifiedName()),
                        DSL.field(PRODUCT_PAGE_VIEW.PRODUCT_ID.getUnqualifiedName()))
                .limit(MAX_RELATED)
                .fetch(PRODUCT_PAGE_VIEW.CARD)
                .stream()
                .map(card -> json.readValue(card.data(), ProductCardView.class))
                .toList();
    }

    @Override
    public Map<String, List<ProductWithPicture>> findByPictures(Collection<String> pictureUrls) {
        String[] wanted = pictureUrls.toArray(String[]::new);
        Table<?> shown = DSL.unnest(PRODUCT_PAGE_VIEW.PICTURE_URLS).as("shown", "url");
        Field<String> url = DSL.field(DSL.name("shown", "url"), String.class);
        return dsl.select(url, PRODUCTS.ID, PRODUCTS.NAME, PRODUCTS.SLUG)
                .from(PRODUCT_PAGE_VIEW)
                .join(PRODUCTS)
                .on(PRODUCTS.ID.eq(PRODUCT_PAGE_VIEW.PRODUCT_ID))
                .crossJoin(shown)
                // The first one is answered by the index, and the second one leaves out the other pictures of the page.
                .where(DSL.arrayOverlap(PRODUCT_PAGE_VIEW.PICTURE_URLS, wanted))
                .and(url.eq(DSL.any(wanted)))
                .orderBy(PRODUCTS.NAME, PRODUCTS.ID)
                .fetchGroups(
                        row -> row.value1(), row -> new ProductWithPicture(row.value2(), row.value3(), row.value4()));
    }

    private static Select<Record4<Integer, UUID, UUID, JSONB>> inSameCategory(String slug, int rank, Condition brand) {
        return DSL.select(
                        DSL.inline(rank).as(RANK),
                        PRODUCT_PAGE_VIEW.BRAND_ID,
                        PRODUCT_PAGE_VIEW.PRODUCT_ID,
                        PRODUCT_PAGE_VIEW.CARD)
                .from(PRODUCT_PAGE_VIEW)
                .where(PRODUCT_PAGE_VIEW.PRIMARY_CATEGORY_ID.eq(ofAsked(slug, ASKED.PRIMARY_CATEGORY_ID)))
                .and(brand)
                .and(PRODUCT_PAGE_VIEW.SLUG.ne(slug))
                .orderBy(PRODUCT_PAGE_VIEW.BRAND_ID, PRODUCT_PAGE_VIEW.PRODUCT_ID)
                .limit(MAX_RELATED);
    }

    /** A value of the product that was asked for, as a subquery: the index can then be read in its order. */
    private static Field<UUID> ofAsked(String slug, TableField<ProductPageViewRecord, UUID> column) {
        return DSL.field(DSL.select(column).from(ASKED).where(ASKED.SLUG.eq(slug)));
    }
}
