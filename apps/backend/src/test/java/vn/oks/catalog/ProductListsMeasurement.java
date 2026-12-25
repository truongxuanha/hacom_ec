package vn.oks.catalog;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.ResultSet;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.jooq.Query;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import vn.oks.catalog.application.ProductOrder;
import vn.oks.catalog.application.query.GetCategory;
import vn.oks.catalog.application.query.ListProducts;
import vn.oks.catalog.application.query.ListTopCategories;
import vn.oks.testsupport.FixtureTables;

/**
 * How long the lists take with 100,000 products, all of them in one category. Not part of the build: its name does not match
 * what Surefire looks for. To run it, on a machine with nothing else to do:
 * {@code $MVN test -Dtest=ProductListsMeasurement}
 */
@CatalogStorageTest
class ProductListsMeasurement {

    private static final int PRODUCTS = 100_000;
    private static final int SUBCATEGORIES = 20;
    private static final int LAST_PAGE = Math.ceilDiv(PRODUCTS, ListProducts.PAGE_SIZE);
    private static final int RUNS = 200;
    private static final double TARGET_MS = 50;
    private static final String BIG = "measured-big";

    @Autowired
    private ListProducts products;

    @Autowired
    private GetCategory category;

    @Autowired
    private ListTopCategories topCategories;

    @Autowired
    private StatementCounter statements;

    @Autowired
    private JdbcTemplate jdbc;

    @BeforeAll
    static void load() {
        // The container is of this run alone. As the migrator, whose statements may take longer.
        FixtureTables.execAsMigrator("""
                insert into catalog.categories (id, name, slug, parent_id, position, version, created_at, updated_at)
                values (uuidv7(), 'Big', 'measured-big', null, 0, 0, now(), now())""");
        FixtureTables.execAsMigrator("""
                insert into catalog.categories (id, name, slug, parent_id, position, version, created_at, updated_at)
                select uuidv7(), 'Part ' || i, 'measured-part-' || i, big.id, i, 0, now(), now()
                from generate_series(0, %d) i, catalog.categories big where big.slug = 'measured-big'
                """.formatted(SUBCATEGORIES - 1));
        FixtureTables.execAsMigrator("""
                insert into catalog.products
                    (id, name, slug, status, primary_category_id, specs, version, created_at, updated_at)
                select uuidv7(), 'Cảm biến ' || md5((i / 2)::text), 'measured-' || i, 'PUBLISHED', part.id, '[]', 0,
                    now(), now()
                from generate_series(1, %d) i
                join catalog.categories part on part.slug = 'measured-part-' || i %% %d
                order by i""".formatted(PRODUCTS, SUBCATEGORIES));
        // A card of about the size of one with a picture in five widths, and a page too large to be kept in the row.
        FixtureTables.execAsMigrator("""
                insert into catalog.product_page_view
                    (product_id, slug, primary_category_id, card, page, revision, updated_at)
                select id, slug, primary_category_id,
                    jsonb_build_object('id', id, 'slug', slug, 'name', name, 'brandName', null, 'variantId', id,
                        'sku', slug, 'price', null, 'image', jsonb_build_object(
                            'url', 'https://cdn.oks.vn/' || md5(slug) || '.jpg', 'alt', name, 'width', 1200,
                            'height', 1200, 'fallbackUrl', 'https://img.oks.vn/i/' || md5(slug) || '/1200.jpg',
                            'variants', (select jsonb_agg(jsonb_build_object('width', width, 'url',
                                    'https://img.oks.vn/i/' || md5(slug) || md5(id::text) || '/' || width || '.avif'))
                                from unnest(array[160, 320, 480, 800, 1200]) width))),
                    jsonb_build_object('text', (select string_agg(md5(slug || n), '') from generate_series(1, 100) n)),
                    1, now()
                from catalog.products order by id""");
        FixtureTables.execAsMigrator("""
                insert into catalog.category_products (category_id, product_id, name)
                select listed.id, page.product_id, page.name
                from catalog.product_page_view page
                join catalog.categories part on part.id = page.primary_category_id
                join catalog.categories listed on listed.id in (part.id, part.parent_id)""");
        // What autovacuum does within minutes of such a load.
        vacuum();
    }

    @AfterAll
    static void remove() {
        FixtureTables.execAsMigrator("delete from catalog.product_page_view");
        FixtureTables.execAsMigrator("delete from catalog.products");
        FixtureTables.execAsMigrator("delete from catalog.categories");
    }

    @Test
    void measure() {
        Map<String, Runnable> requests = new LinkedHashMap<>();
        for (ProductOrder order : ProductOrder.values()) {
            for (int page : new int[] {1, LAST_PAGE}) {
                requests.put("category %s page %d".formatted(order, page), () -> products.inCategory(BIG, order, page));
                requests.put("all %s page %d".formatted(order, page), () -> products.all(order, page));
            }
        }

        requests.forEach((name, request) -> explain(name, statements.lastDuring(request)));
        Map<String, Double> p95 = new LinkedHashMap<>();
        requests.forEach((name, request) -> p95.put(name, p95(name, request)));
        p95.put("page of the category", p95("page of the category", () -> category.execute(BIG)));
        p95.put("top categories", p95("top categories", topCategories::execute));

        assertThat(p95.values()).allMatch(value -> value <= TARGET_MS);
    }

    private static double p95(String name, Runnable request) {
        for (int i = 0; i < 20; i++) {
            request.run();
        }
        double[] millis = new double[RUNS];
        for (int i = 0; i < RUNS; i++) {
            long start = System.nanoTime();
            request.run();
            millis[i] = (System.nanoTime() - start) / 1e6;
        }
        Arrays.sort(millis);
        double p95 = millis[Math.ceilDiv(RUNS * 95, 100) - 1];
        print("MEASURED %-32s p50 %6.1f ms  p95 %6.1f ms  max %6.1f ms"
                .formatted(name, millis[RUNS / 2], p95, millis[RUNS - 1]));
        return p95;
    }

    /** The plan for these values, and the one PostgreSQL may keep for a prepared statement, which is for any value. */
    private void explain(String name, Query query) {
        String values =
                query.getBindValues().stream().map(value -> "'" + value + "'").collect(Collectors.joining(", "));
        String execute = values.isEmpty() ? "execute measured" : "execute measured(" + values + ")";
        for (String mode : new String[] {"force_custom_plan", "force_generic_plan"}) {
            String plan = Objects.requireNonNull(jdbc.execute((Statement statement) -> {
                statement.execute("set plan_cache_mode = " + mode);
                statement.execute("prepare measured as " + numbered(query.getSQL()));
                List<String> lines = new ArrayList<>();
                try (ResultSet rows = statement.executeQuery("explain (analyze, buffers) " + execute)) {
                    while (rows.next()) {
                        lines.add(rows.getString(1));
                    }
                }
                statement.execute("deallocate measured");
                statement.execute("reset plan_cache_mode");
                return String.join("\n", lines);
            }));
            print("PLAN " + name + ", " + mode + "\n" + plan + "\n");
            assertThat(plan).doesNotContain("Seq Scan on product_page_view");
        }
    }

    private static String numbered(String sql) {
        int[] number = {0};
        return Pattern.compile("\\?").matcher(sql).replaceAll(match -> "\\$" + ++number[0]);
    }

    private static void vacuum() {
        for (String table : new String[] {"categories", "products", "product_page_view", "category_products"}) {
            FixtureTables.execAsMigrator("vacuum (analyze) catalog." + table);
        }
    }

    @SuppressWarnings("SystemOut")
    private static void print(String text) {
        System.out.println(text);
    }
}
