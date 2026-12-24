package vn.oks.catalog.adapter.out.query;

import static vn.oks.jooq.catalog.Tables.PRODUCT_PAGE_VIEW;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.jooq.Condition;
import org.jooq.DSLContext;
import org.jooq.Field;
import org.jooq.JSONB;
import org.jooq.Record4;
import org.jooq.Select;
import org.jooq.TableField;
import org.jooq.impl.DSL;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.json.JsonMapper;
import vn.oks.catalog.application.ProductCardView;
import vn.oks.catalog.application.ProductPage;
import vn.oks.catalog.application.ProductPageView;
import vn.oks.catalog.application.port.out.ProductPages;
import vn.oks.jooq.catalog.tables.records.ProductPageViewRecord;

@Repository
class JooqProductPages implements ProductPages {

    private static final int MAX_RELATED = 5;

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
     * Two searches of five rows each, which the index on category, brand and product can answer: sorting by "is it the same
     * brand" would read the whole category.
     */
    @Override
    public List<ProductCardView> findRelated(String slug) {
        Field<UUID> brand = ofAsked(slug, ASKED.BRAND_ID);
        // A missing brand is not a brand two products share.
        Condition otherBrand = PRODUCT_PAGE_VIEW.BRAND_ID.isNull().or(PRODUCT_PAGE_VIEW.BRAND_ID.isDistinctFrom(brand));
        return dsl
                .selectFrom(inSameCategory(slug, 0, PRODUCT_PAGE_VIEW.BRAND_ID.eq(brand))
                        .unionAll(inSameCategory(slug, 1, otherBrand))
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
