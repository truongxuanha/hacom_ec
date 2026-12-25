package vn.oks.catalog.adapter.out.query;

import static vn.oks.jooq.catalog.Tables.CATEGORIES;
import static vn.oks.jooq.catalog.Tables.CATEGORY_PRODUCTS;
import static vn.oks.jooq.catalog.Tables.PRODUCT_PAGE_VIEW;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.jooq.Condition;
import org.jooq.DSLContext;
import org.jooq.Field;
import org.jooq.JSONB;
import org.jooq.Record1;
import org.jooq.Record2;
import org.jooq.Result;
import org.jooq.SortField;
import org.jooq.Table;
import org.jooq.impl.DSL;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.json.JsonMapper;
import vn.oks.catalog.application.ProductCardView;
import vn.oks.catalog.application.ProductOrder;
import vn.oks.catalog.application.port.out.ProductLists;
import vn.oks.shared.paging.Page;
import vn.oks.shared.paging.PageRequest;

@Repository
class JooqProductLists implements ProductLists {

    private static final Field<Integer> TOTAL = DSL.field(DSL.name("counted", "total"), Integer.class);
    private static final Field<UUID> KEY = DSL.field(DSL.name("keys", "product_id"), UUID.class);

    /** The rows of a list, and what they are sorted by. */
    private record Listed(Table<?> table, Condition condition, Field<String> name, Field<UUID> productId) {}

    private static final Listed ALL =
            new Listed(PRODUCT_PAGE_VIEW, DSL.noCondition(), PRODUCT_PAGE_VIEW.NAME, PRODUCT_PAGE_VIEW.PRODUCT_ID);

    private final DSLContext dsl;
    private final JsonMapper json;

    JooqProductLists(DSLContext dsl, JsonMapper json) {
        this.dsl = dsl;
        this.json = json;
    }

    @Override
    public Page<ProductCardView> findAll(ProductOrder order, PageRequest page) {
        return read(ALL, order, page);
    }

    @Override
    public Optional<Page<ProductCardView>> findInCategory(String slug, ProductOrder order, PageRequest page) {
        return dsl.select(CATEGORIES.ID)
                .from(CATEGORIES)
                .where(CATEGORIES.SLUG.eq(slug))
                .fetchOptional(CATEGORIES.ID)
                .map(id -> read(ofCategory(id), order, page));
    }

    /**
     * One statement, so the total and the products are of the same moment.
     * <p>
     * The keys come first and from an index alone, however many rows the offset passes over; only the products of the page
     * are then looked up. Offset and not keyset, because the address of a page has its number.
     */
    private Page<ProductCardView> read(Listed listed, ProductOrder order, PageRequest page) {
        Table<Record1<Integer>> counted = DSL.select(DSL.count().as(TOTAL.getUnqualifiedName()))
                .from(listed.table())
                .where(listed.condition())
                .asTable("counted");
        Table<Record1<UUID>> keys = DSL.select(listed.productId().as(KEY.getUnqualifiedName()))
                .from(listed.table())
                .where(listed.condition())
                .orderBy(sorting(order, listed.name(), listed.productId()))
                // Inlined: without the number, the plan of a prepared statement prepares for many more rows than this.
                .limit(DSL.inline(page.size()))
                .offset((long) (page.page() - 1) * page.size())
                .asTable("keys");
        Result<Record2<Integer, JSONB>> rows = dsl.select(TOTAL, PRODUCT_PAGE_VIEW.CARD)
                .from(counted)
                // The total is there as well when the page has no products.
                .leftJoin(keys.join(PRODUCT_PAGE_VIEW).on(PRODUCT_PAGE_VIEW.PRODUCT_ID.eq(KEY)))
                .on(DSL.trueCondition())
                .orderBy(sorting(order, PRODUCT_PAGE_VIEW.NAME, PRODUCT_PAGE_VIEW.PRODUCT_ID))
                .fetch();
        List<ProductCardView> cards = rows.stream()
                .map(Record2::value2)
                .filter(Objects::nonNull)
                .map(card -> json.readValue(card.data(), ProductCardView.class))
                .toList();
        return new Page<>(cards, page.page(), page.size(), rows.getFirst().value1());
    }

    private static Listed ofCategory(UUID id) {
        return new Listed(
                CATEGORY_PRODUCTS,
                CATEGORY_PRODUCTS.CATEGORY_ID.eq(id),
                CATEGORY_PRODUCTS.NAME,
                CATEGORY_PRODUCTS.PRODUCT_ID);
    }

    /** Ends with the id, which goes up with the time a product was made: products of the same name need an order too. */
    private static List<SortField<?>> sorting(ProductOrder order, Field<String> name, Field<UUID> productId) {
        return switch (order) {
            case NEWEST -> List.of(productId.desc());
            case NAME_ASC -> List.of(name.asc(), productId.asc());
            case NAME_DESC -> List.of(name.desc(), productId.desc());
        };
    }
}
