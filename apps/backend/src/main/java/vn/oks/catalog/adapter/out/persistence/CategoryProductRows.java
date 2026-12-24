package vn.oks.catalog.adapter.out.persistence;

import static vn.oks.jooq.catalog.Tables.CATEGORY_PRODUCTS;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.jooq.DSLContext;
import org.jooq.impl.DSL;
import vn.oks.jooq.catalog.tables.records.CategoryProductsRecord;

/** The rows the pages of categories are listed from. Only {@link JooqProductPageProjector} writes them. */
final class CategoryProductRows {

    private CategoryProductRows() {}

    /** The names in the lists of each category, by product and category. A product that is in no list is left out. */
    static Map<UUID, Map<UUID, String>> fetch(DSLContext dsl, Collection<UUID> products) {
        return dsl.selectFrom(CATEGORY_PRODUCTS).where(CATEGORY_PRODUCTS.PRODUCT_ID.in(products)).stream()
                .collect(Collectors.groupingBy(
                        CategoryProductsRecord::getProductId,
                        Collectors.toMap(CategoryProductsRecord::getCategoryId, CategoryProductsRecord::getName)));
    }

    /** Adds the rows, or gives them the name when they are there. The pages of the products must be stored already. */
    static void store(DSLContext dsl, List<CategoryProductsRecord> rows) {
        if (!rows.isEmpty()) {
            dsl.insertInto(CATEGORY_PRODUCTS)
                    .set(rows)
                    .onConflict(CATEGORY_PRODUCTS.CATEGORY_ID, CATEGORY_PRODUCTS.PRODUCT_ID)
                    .doUpdate()
                    .set(CATEGORY_PRODUCTS.NAME, DSL.excluded(CATEGORY_PRODUCTS.NAME))
                    .execute();
        }
    }

    static void delete(DSLContext dsl, List<CategoryProductsRecord> rows) {
        if (!rows.isEmpty()) {
            dsl.deleteFrom(CATEGORY_PRODUCTS)
                    .where(DSL.row(CATEGORY_PRODUCTS.CATEGORY_ID, CATEGORY_PRODUCTS.PRODUCT_ID)
                            .in(rows.stream()
                                    .map(row -> DSL.row(row.getCategoryId(), row.getProductId()))
                                    .toList()))
                    .execute();
        }
    }
}
