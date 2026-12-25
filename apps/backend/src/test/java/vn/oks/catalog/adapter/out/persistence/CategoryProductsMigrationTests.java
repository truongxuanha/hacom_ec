package vn.oks.catalog.adapter.out.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static vn.oks.jooq.catalog.Tables.CATEGORIES;
import static vn.oks.jooq.catalog.Tables.CATEGORY_PRODUCTS;
import static vn.oks.jooq.catalog.Tables.PRODUCTS;
import static vn.oks.jooq.catalog.Tables.PRODUCT_CATEGORIES;
import static vn.oks.jooq.catalog.Tables.PRODUCT_PAGE_VIEW;
import static vn.oks.jooq.catalog.Tables.PRODUCT_VARIANTS;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Clock;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.FlywayException;
import org.jooq.DSLContext;
import org.jooq.JSONB;
import org.jooq.SQLDialect;
import org.jooq.impl.DSL;
import org.jooq.impl.DataSourceConnectionProvider;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.jdbc.datasource.TransactionAwareDataSourceProxy;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;
import vn.oks.catalog.application.port.out.DescriptionPictures;
import vn.oks.catalog.domain.ProductId;
import vn.oks.jooq.catalog.tables.records.CategoryProductsRecord;
import vn.oks.media.Picture;
import vn.oks.media.PictureLibrary;
import vn.oks.testsupport.FreshDatabase;

/** The lists of the products that were there before the table was, in a database that is migrated in two steps. */
class CategoryProductsMigrationTests {

    private static final String VERSION_BEFORE = "2026.12.24.2310";
    private static final String VERSION = "2026.12.25.0900";
    private static final String VERSION_OF_SEO = "2026.12.25.0910";
    private static final OffsetDateTime NOW = OffsetDateTime.parse("2026-12-25T00:00:00Z");

    private static final UUID TOP = id(0xc1);
    private static final UUID MIDDLE = id(0xc2);
    private static final UUID BOTTOM = id(0xc3);
    private static final UUID ELSEWHERE = id(0xc4);

    @Test
    void fillsTheListsAsTheProjectorDoes() throws Exception {
        FreshDatabase database = FreshDatabase.create();
        migrate(database, VERSION_BEFORE);
        try (Connection connection = database.connect()) {
            TransactionAwareDataSourceProxy source =
                    new TransactionAwareDataSourceProxy(new SingleConnectionDataSource(connection, true));
            DSLContext dsl = DSL.using(new DataSourceConnectionProvider(source), SQLDialect.POSTGRES);
            category(dsl, TOP, null);
            category(dsl, MIDDLE, TOP);
            category(dsl, BOTTOM, MIDDLE);
            category(dsl, ELSEWHERE, null);
            UUID inBottom = product(dsl, 1, "Ắc quy", "PUBLISHED", BOTTOM);
            UUID inBoth = product(dsl, 2, "Dao", "PUBLISHED", TOP, BOTTOM, ELSEWHERE);
            UUID nowhere = product(dsl, 3, "Đèn", "PUBLISHED");
            UUID draft = product(dsl, 4, "Ong", "DRAFT", BOTTOM);

            migrate(database, VERSION);

            assertThat(dsl.select(PRODUCT_PAGE_VIEW.PRODUCT_ID, PRODUCT_PAGE_VIEW.NAME)
                            .from(PRODUCT_PAGE_VIEW)
                            .fetchMap(PRODUCT_PAGE_VIEW.PRODUCT_ID, PRODUCT_PAGE_VIEW.NAME))
                    .isEqualTo(Map.of(inBottom, "Ắc quy", inBoth, "Dao", nowhere, "Đèn"));
            List<CategoryProductsRecord> filled = lists(dsl);
            assertThat(filled)
                    .extracting(
                            CategoryProductsRecord::getCategoryId,
                            CategoryProductsRecord::getProductId,
                            CategoryProductsRecord::getName)
                    .containsExactly(
                            tuple(TOP, inBottom, "Ắc quy"),
                            tuple(TOP, inBoth, "Dao"),
                            tuple(MIDDLE, inBottom, "Ắc quy"),
                            tuple(MIDDLE, inBoth, "Dao"),
                            tuple(BOTTOM, inBottom, "Ắc quy"),
                            tuple(BOTTOM, inBoth, "Dao"),
                            tuple(ELSEWHERE, inBoth, "Dao"));

            // The projector is that of today, and reads columns that came later.
            migrate(database, "latest");
            // From nothing, so that every row is the projector's own.
            dsl.deleteFrom(CATEGORY_PRODUCTS).execute();
            new TransactionTemplate(new DataSourceTransactionManager(source))
                    .executeWithoutResult(status -> projector(dsl)
                            .rebuild(List.of(
                                    new ProductId(inBottom),
                                    new ProductId(inBoth),
                                    new ProductId(nowhere),
                                    new ProductId(draft))));

            assertThat(lists(dsl)).isEqualTo(filled);
        }
    }

    /**
     * As a backup does for as long as it runs. Every reader that comes after the ALTER TABLE waits behind it, so the
     * migration has to give up soon, and can be run again.
     */
    @ParameterizedTest
    @CsvSource({
        VERSION_BEFORE + ", " + VERSION + ", catalog.product_page_view",
        VERSION + ", " + VERSION_OF_SEO + ", catalog.categories"
    })
    void givesUpSoonWhileSomebodyReadsTheTableAndLeavesNothing(String before, String version, String table)
            throws Exception {
        FreshDatabase database = FreshDatabase.create();
        migrate(database, before);
        List<String> schema = schemaOf(database);
        try (Connection backup = database.connect();
                Statement statement = backup.createStatement()) {
            backup.setAutoCommit(false);
            statement.execute("lock table " + table + " in access share mode");

            assertTimeoutPreemptively(
                    Duration.ofSeconds(20),
                    () -> assertThatThrownBy(() -> migrate(database, version))
                            .isInstanceOf(FlywayException.class)
                            .hasStackTraceContaining("lock timeout"));
        }

        assertThat(schemaOf(database)).isEqualTo(schema);
        migrate(database, version);
        assertThat(schemaOf(database)).isNotEqualTo(schema);
    }

    /** The tables with their columns, and which migrations have run. */
    private static List<String> schemaOf(FreshDatabase database) throws SQLException {
        return database.query(
                "select table_name || '.' || column_name from information_schema.columns where table_schema = 'catalog'"
                        + " union all select version || ' ' || success from platform.flyway_schema_history"
                        + " where version is not null order by 1");
    }

    private static void migrate(FreshDatabase database, String version) {
        Flyway.configure()
                .dataSource(database.jdbcUrl(), "oks_migrator", "oks_migrator")
                .locations("classpath:db/migration")
                .defaultSchema("platform")
                .schemas("platform", "identity", "jobrunr")
                .placeholders(Map.of("app_role", "oks_app"))
                .target(version)
                .load()
                .migrate();
    }

    private static List<CategoryProductsRecord> lists(DSLContext dsl) {
        return dsl.selectFrom(CATEGORY_PRODUCTS)
                .orderBy(CATEGORY_PRODUCTS.CATEGORY_ID, CATEGORY_PRODUCTS.PRODUCT_ID)
                .fetch();
    }

    private static JooqProductPageProjector projector(DSLContext dsl) {
        return new JooqProductPageProjector(
                dsl, Clock.systemUTC(), JsonMapper.builder().build(), new NoPictures(), new NoDescriptions());
    }

    private static UUID id(int number) {
        return new UUID(0, number);
    }

    private static void category(DSLContext dsl, UUID id, @Nullable UUID parent) {
        dsl.insertInto(CATEGORIES)
                .set(CATEGORIES.ID, id)
                .set(CATEGORIES.NAME, "Category")
                .set(CATEGORIES.SLUG, "category-" + id)
                .set(CATEGORIES.PARENT_ID, parent)
                .set(CATEGORIES.POSITION, 0)
                .set(CATEGORIES.VERSION, 0L)
                .set(CATEGORIES.CREATED_AT, NOW)
                .set(CATEGORIES.UPDATED_AT, NOW)
                .execute();
    }

    /** With the page of a published one, as the version before stored it: it did not know the new column. */
    private static UUID product(DSLContext dsl, int number, String name, String status, UUID... categories) {
        UUID id = id(number);
        dsl.insertInto(PRODUCTS)
                .set(PRODUCTS.ID, id)
                .set(PRODUCTS.NAME, name)
                .set(PRODUCTS.SLUG, "product-" + number)
                .set(PRODUCTS.STATUS, status)
                .set(PRODUCTS.SPECS, JSONB.valueOf("[]"))
                .set(PRODUCTS.VERSION, 0L)
                .set(PRODUCTS.CREATED_AT, NOW)
                .set(PRODUCTS.UPDATED_AT, NOW)
                .execute();
        dsl.insertInto(PRODUCT_VARIANTS)
                .set(PRODUCT_VARIANTS.PRODUCT_ID, id)
                .set(PRODUCT_VARIANTS.ID, id)
                .set(PRODUCT_VARIANTS.POSITION, 0)
                .set(PRODUCT_VARIANTS.PRICE_VISIBLE, true)
                .execute();
        for (UUID category : categories) {
            dsl.insertInto(PRODUCT_CATEGORIES)
                    .set(PRODUCT_CATEGORIES.PRODUCT_ID, id)
                    .set(PRODUCT_CATEGORIES.CATEGORY_ID, category)
                    .execute();
        }
        if (status.equals("PUBLISHED")) {
            dsl.insertInto(PRODUCT_PAGE_VIEW)
                    .set(PRODUCT_PAGE_VIEW.PRODUCT_ID, id)
                    .set(PRODUCT_PAGE_VIEW.SLUG, "product-" + number)
                    .set(PRODUCT_PAGE_VIEW.CARD, JSONB.valueOf("{\"name\": \"" + name + "\"}"))
                    .set(PRODUCT_PAGE_VIEW.PAGE, JSONB.valueOf("{}"))
                    .set(PRODUCT_PAGE_VIEW.REVISION, 1L)
                    .set(PRODUCT_PAGE_VIEW.UPDATED_AT, NOW)
                    .execute();
        }
        return id;
    }

    private static final class NoPictures implements PictureLibrary {
        @Override
        public Map<String, Picture> pictures(Collection<String> sourceUrls) {
            return Map.of();
        }

        @Override
        public List<Problem> problems() {
            return List.of();
        }
    }

    private static final class NoDescriptions implements DescriptionPictures {
        @Override
        public Set<String> addressesIn(@Nullable String html) {
            return Set.of();
        }

        @Override
        public @Nullable String withPictures(@Nullable String html, Map<String, Picture> ready) {
            return html;
        }
    }
}
