package vn.oks.catalog.adapter.out.query;

import static vn.oks.jooq.catalog.Tables.CATEGORIES;
import static vn.oks.jooq.catalog.Tables.CATEGORY_PRODUCTS;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.jooq.Condition;
import org.jooq.DSLContext;
import org.jooq.Field;
import org.jooq.impl.DSL;
import org.springframework.stereotype.Repository;
import vn.oks.catalog.adapter.out.persistence.CategoryTree;
import vn.oks.catalog.application.CategoryPageView;
import vn.oks.catalog.application.CategoryPageView.BreadcrumbView;
import vn.oks.catalog.application.CategoryPageView.CategoryLinkView;
import vn.oks.catalog.application.port.out.CategoryPages;
import vn.oks.catalog.domain.Category;
import vn.oks.catalog.domain.CategoryId;

@Repository
class JooqCategoryPages implements CategoryPages {

    private static final Field<Integer> PRODUCT_COUNT =
            DSL.field(DSL.selectCount().from(CATEGORY_PRODUCTS).where(CATEGORY_PRODUCTS.CATEGORY_ID.eq(CATEGORIES.ID)));

    private final DSLContext dsl;

    JooqCategoryPages(DSLContext dsl) {
        this.dsl = dsl;
    }

    @Override
    public Optional<CategoryPageView> findBySlug(String slug) {
        return dsl.select(CATEGORIES.ID)
                .from(CATEGORIES)
                .where(CATEGORIES.SLUG.eq(slug))
                .fetchOptional(CATEGORIES.ID)
                .flatMap(this::find);
    }

    @Override
    public List<CategoryLinkView> findTop() {
        return links(CATEGORIES.PARENT_ID.isNull());
    }

    private Optional<CategoryPageView> find(UUID id) {
        List<Category> path = CategoryTree.above(dsl, List.of(id)).pathTo(new CategoryId(id));
        if (path.isEmpty()) {
            // Deleted since its id was read.
            return Optional.empty();
        }
        Category.Content content = path.getLast().content();
        return Optional.of(new CategoryPageView(
                id,
                content.name(),
                content.slug(),
                content.seoTitle(),
                content.seoDescription(),
                path.subList(0, path.size() - 1).stream()
                        .map(Category::content)
                        .map(above -> new BreadcrumbView(above.name(), above.slug()))
                        .toList(),
                links(CATEGORIES.PARENT_ID.eq(id))));
    }

    private List<CategoryLinkView> links(Condition which) {
        return dsl.select(CATEGORIES.ID, CATEGORIES.NAME, CATEGORIES.SLUG, PRODUCT_COUNT)
                .from(CATEGORIES)
                .where(which)
                // Nothing keeps two of them from having the same position.
                .orderBy(CATEGORIES.POSITION, CATEGORIES.ID)
                .fetch(row -> new CategoryLinkView(row.value1(), row.value2(), row.value3(), row.value4()));
    }
}
