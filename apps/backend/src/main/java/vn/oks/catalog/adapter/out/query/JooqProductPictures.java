package vn.oks.catalog.adapter.out.query;

import static vn.oks.jooq.catalog.Tables.PRODUCTS;
import static vn.oks.jooq.catalog.Tables.PRODUCT_PICTURES;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import org.jooq.DSLContext;
import org.jooq.impl.DSL;
import org.springframework.stereotype.Repository;
import vn.oks.catalog.application.PictureProblem.ProductWithPicture;
import vn.oks.catalog.application.port.out.ProductPictures;

@Repository
class JooqProductPictures implements ProductPictures {

    private final DSLContext dsl;

    JooqProductPictures(DSLContext dsl) {
        this.dsl = dsl;
    }

    @Override
    public Map<String, List<ProductWithPicture>> findProducts(Collection<String> pictureUrls) {
        return dsl.select(PRODUCT_PICTURES.URL, PRODUCTS.ID, PRODUCTS.NAME, PRODUCTS.SLUG)
                .from(PRODUCT_PICTURES)
                .join(PRODUCTS)
                .on(PRODUCTS.ID.eq(PRODUCT_PICTURES.PRODUCT_ID))
                .where(PRODUCT_PICTURES.URL.eq(DSL.any(pictureUrls.toArray(String[]::new))))
                .orderBy(PRODUCTS.NAME, PRODUCTS.ID)
                .fetchGroups(
                        row -> row.value1(), row -> new ProductWithPicture(row.value2(), row.value3(), row.value4()));
    }
}
