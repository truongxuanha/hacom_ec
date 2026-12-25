package vn.oks.catalog.adapter.out.persistence;

import static vn.oks.jooq.catalog.Tables.CATEGORIES;

import java.util.ArrayDeque;
import java.util.Collection;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.jooq.CommonTableExpression;
import org.jooq.Condition;
import org.jooq.DSLContext;
import org.jooq.Field;
import org.jooq.Name;
import org.jooq.Record2;
import org.jooq.impl.DSL;
import org.jspecify.annotations.Nullable;
import vn.oks.catalog.domain.Category;
import vn.oks.catalog.domain.CategoryId;
import vn.oks.catalog.events.ProductsChanged.CategoryPage;

/** Some categories together with everything they are inside, read in one statement. */
public final class CategoryTree {

    private static final Name REACHED = DSL.name("reached");
    private static final Field<UUID> REACHED_ID = DSL.field(DSL.name("reached", "id"), CATEGORIES.ID.getDataType());
    private static final Field<UUID> REACHED_PARENT =
            DSL.field(DSL.name("reached", "parent_id"), CATEGORIES.PARENT_ID.getDataType());

    private final Map<CategoryId, Category> categories;

    private CategoryTree(Map<CategoryId, Category> categories) {
        this.categories = categories;
    }

    public static CategoryTree above(DSLContext dsl, Collection<UUID> ids) {
        CommonTableExpression<?> reached = reach(ids, CATEGORIES.ID.eq(REACHED_PARENT));
        return new CategoryTree(dsl
                .withRecursive(reached)
                .select(CATEGORIES.fields())
                .from(CATEGORIES)
                .where(CATEGORIES.ID.in(DSL.select(REACHED_ID).from(reached)))
                .fetchInto(CATEGORIES)
                .stream()
                .map(JooqTaxonomyRepository::toDomain)
                .collect(Collectors.toMap(Category::id, Function.identity())));
    }

    /** The ids of the categories themselves and of everything inside them. */
    static Set<UUID> below(DSLContext dsl, Collection<UUID> ids) {
        CommonTableExpression<?> reached = reach(ids, CATEGORIES.PARENT_ID.eq(REACHED_ID));
        return dsl.withRecursive(reached).select(REACHED_ID).from(reached).fetchSet(REACHED_ID);
    }

    /** From the top category down to this one; empty for null. */
    public List<Category> pathTo(@Nullable CategoryId id) {
        Deque<Category> path = new ArrayDeque<>();
        Set<CategoryId> seen = new HashSet<>();
        Category category = id == null ? null : categories.get(id);
        while (category != null && seen.add(category.id())) {
            path.addFirst(category);
            CategoryId parent = category.content().parentId();
            category = parent == null ? null : categories.get(parent);
        }
        return List.copyOf(path);
    }

    /** These categories and everything they are inside. */
    Set<UUID> withAbove(Collection<UUID> ids) {
        return ids.stream()
                .flatMap(id -> pathTo(new CategoryId(id)).stream())
                .map(category -> category.id().value())
                .collect(Collectors.toSet());
    }

    /** Where the pages of these categories are. */
    Set<CategoryPage> pagesOf(Collection<UUID> ids) {
        return ids.stream()
                .map(id -> categories.get(new CategoryId(id)))
                .filter(Objects::nonNull)
                .map(category -> new CategoryPage(
                        category.id().value(), category.content().slug()))
                .collect(Collectors.toSet());
    }

    boolean contains(CategoryId id) {
        return categories.containsKey(id);
    }

    /** Union, not union all: a category is reached once, so this ends even if the stored tree had a loop. */
    private static CommonTableExpression<Record2<UUID, UUID>> reach(Collection<UUID> start, Condition next) {
        return REACHED.fields("id", "parent_id")
                .as(DSL.select(CATEGORIES.ID, CATEGORIES.PARENT_ID)
                        .from(CATEGORIES)
                        .where(CATEGORIES.ID.in(start))
                        .union(DSL.select(CATEGORIES.ID, CATEGORIES.PARENT_ID)
                                .from(CATEGORIES)
                                .join(DSL.table(REACHED))
                                .on(next)));
    }
}
