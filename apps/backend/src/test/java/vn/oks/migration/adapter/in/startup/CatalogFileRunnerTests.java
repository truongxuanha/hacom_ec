package vn.oks.migration.adapter.in.startup;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.postgresql.PGConnection;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.dao.QueryTimeoutException;
import tools.jackson.databind.json.JsonMapper;
import vn.oks.OksApplication;
import vn.oks.catalog.CatalogBatch;
import vn.oks.catalog.CatalogBatch.BrandRecord;
import vn.oks.catalog.CatalogBatch.ProductRecord;
import vn.oks.catalog.CatalogImport;
import vn.oks.catalog.CatalogImport.ImportResult;
import vn.oks.catalog.CatalogImport.Rejected;
import vn.oks.catalog.CatalogImport.Warning;
import vn.oks.catalog.ImportRecords;
import vn.oks.migration.MigrationProperties;
import vn.oks.shared.runtime.WorkerRole;
import vn.oks.testsupport.FreshDatabase;
import vn.oks.testsupport.TestContainers;
import vn.oks.testsupport.WithoutTestClasses;

@ExtendWith(OutputCaptureExtension.class)
class CatalogFileRunnerTests {

    @TempDir
    private Path folder;

    private final List<CatalogBatch> batches = new ArrayList<>();

    @Test
    void onlyTheWorkerImports() {
        assertThat(CatalogFileRunner.class.getAnnotation(WorkerRole.class)).isNotNull();
    }

    @Test
    void doesNothingWithoutAFile() {
        for (String none : new String[] {null, "", " "}) {
            new CatalogFileRunner(new MigrationProperties(none), this::keep).run(new DefaultApplicationArguments());
        }

        assertThat(batches).isEmpty();
    }

    /** Short transactions, and the brands and categories before the products that refer to them. */
    @Test
    void theProductsComeFiftyAtATimeAfterTheBrandsAndCategories(CapturedOutput output) throws IOException {
        run(this::keep, 101);

        assertThat(batches).extracting(batch -> batch.brands().size()).containsExactly(1, 0, 0, 0);
        assertThat(batches).extracting(batch -> batch.products().size()).containsExactly(0, 50, 50, 1);
        assertThat(batches.stream().flatMap(batch -> batch.products().stream()).map(ProductRecord::sourceId))
                .doesNotHaveDuplicates()
                .hasSize(101);
        assertThat(output)
                .contains("brands and categories: 1 created, 0 updated, 0 unchanged, 0 rejected")
                .contains("products: 101 created, 0 updated, 0 unchanged, 0 rejected");
    }

    /** Whoever takes the batch sees that they are the same product, and stores the first one. */
    @Test
    void recordsOfOneProductAreNeverInDifferentBatches() throws IOException {
        List<ProductRecord> products = new ArrayList<>(numbered(120));
        products.add(ImportRecords.product("p3", record -> record.put("name", "Second")));
        products.add(ImportRecords.product("p49", record -> record.put("name", "Second")));
        products.add(ImportRecords.product("p49", record -> record.put("name", "Third")));
        products.add(ImportRecords.product("x", record -> record.putNull("sourceId")));
        products.add(ImportRecords.product("y", record -> record.putNull("sourceId")));

        run(this::keep, products);

        List<List<ProductRecord>> taken =
                batches.stream().skip(1).map(CatalogBatch::products).toList();
        assertThat(taken.stream().flatMap(List::stream)).containsExactlyInAnyOrderElementsOf(products);
        assertThat(taken).allSatisfy(batch -> assertThat(batch).hasSizeBetween(1, 52));
        for (String repeated : List.of("p3", "p49")) {
            assertThat(taken)
                    .filteredOn(batch -> batch.stream().anyMatch(product -> repeated.equals(product.sourceId())))
                    .singleElement()
                    .satisfies(batch -> assertThat(batch)
                            .filteredOn(product -> repeated.equals(product.sourceId()))
                            .extracting(ProductRecord::name)
                            .first()
                            .isEqualTo("Passbox"));
        }
    }

    @Test
    void everyRejectionAndWarningIsALineOfItsOwn(CapturedOutput output) throws IOException {
        run(
                batch -> new ImportResult(
                        0,
                        0,
                        0,
                        List.of(
                                new Rejected("7", "routing.slug-taken", "Taken.\nFORGED"),
                                new Rejected("8", "x.y", "Bad.")),
                        List.of(new Warning("9", "A picture is gone."))),
                1);

        assertThat(lines(output, "WARN", "7", "routing.slug-taken", "Taken. FORGED"))
                .isEqualTo(2);
        assertThat(lines(output, "WARN", "8", "x.y", "Bad.")).isEqualTo(2);
        assertThat(lines(output, "WARN", "9", "A picture is gone.")).isEqualTo(2);
    }

    @Test
    void aBatchThatFailsStopsTheStartAndSaysHowFarItGot() {
        CatalogImport failing = batch -> {
            if (batches.size() == 2) {
                throw new IllegalStateException("the disk is full");
            }
            return keep(batch);
        };

        assertThatThrownBy(() -> run(failing, 101))
                .hasMessageContaining("after 50 of 101 products")
                .hasRootCauseMessage("the disk is full");
    }

    @ParameterizedTest
    @MethodSource("failuresOfTheMoment")
    void aBatchThatGetsInTheWayOfOthersIsTakenOnceMore(RuntimeException failure, CapturedOutput output)
            throws IOException {
        AtomicInteger calls = new AtomicInteger();
        CatalogImport catalog = batch -> {
            // The second batch of products.
            if (calls.incrementAndGet() == 3) {
                throw failure;
            }
            return keep(batch);
        };

        run(catalog, 101);

        assertThat(calls).hasValue(5);
        assertThat(batches).extracting(batch -> batch.products().size()).containsExactly(0, 50, 50, 1);
        assertThat(output).containsOnlyOnce("WARN").contains("products: 101 created");
    }

    @ParameterizedTest
    @MethodSource("failuresOfTheMoment")
    void aBatchThatFailsTwiceStopsTheStart(RuntimeException failure) {
        AtomicInteger calls = new AtomicInteger();
        CatalogImport catalog = batch -> {
            if (calls.incrementAndGet() >= 3) {
                throw failure;
            }
            return keep(batch);
        };

        assertThatThrownBy(() -> run(catalog, 101))
                .hasMessageContaining("after 50 of 101 products")
                .hasCause(failure);
        assertThat(calls).hasValue(4);
    }

    static List<RuntimeException> failuresOfTheMoment() {
        return List.of(new CannotAcquireLockException("deadlock"), new QueryTimeoutException("too long"));
    }

    @Test
    void anyOtherFailureIsNotTriedAgain() {
        AtomicInteger calls = new AtomicInteger();

        assertThatThrownBy(() -> run(
                        batch -> {
                            calls.incrementAndGet();
                            throw new IllegalStateException("the disk is full");
                        },
                        1))
                .hasMessageContaining("after 0 of 1 products");
        assertThat(calls).hasValue(1);
    }

    /**
     * An editor holds the product, and the server ends the statement that waits for it, with the error it has for a statement
     * that takes too long. The start has to go on, with a transaction of its own for the second attempt.
     */
    @Test
    void anImportWhoseStatementIsCutOffStartsTheBatchAgain(CapturedOutput output) throws Exception {
        FreshDatabase database = FreshDatabase.create();
        start(database, file(List.of(ImportRecords.product("one")))).close();
        Path changed = file(List.of(
                ImportRecords.product("one", record -> record.put("name", "Imported")), ImportRecords.product("two")));

        try (Connection editor = database.connect();
                Statement statement = editor.createStatement()) {
            editor.setAutoCommit(false);
            statement.execute("select from catalog.products for update");
            int session = editor.unwrap(PGConnection.class).getBackendPID();
            String waiting = "select %s from pg_stat_activity where " + session + " = any(pg_blocking_pids(pid))";
            CompletableFuture<ConfigurableApplicationContext> starting =
                    CompletableFuture.supplyAsync(() -> start(database, changed));

            List<String> first = await().atMost(Duration.ofMinutes(1))
                    .until(() -> database.query(waiting.formatted("xact_start")), found -> !found.isEmpty());
            database.query(waiting.formatted("pg_cancel_backend(pid)"));
            await().atMost(Duration.ofSeconds(20))
                    .until(
                            () -> database.query(waiting.formatted("xact_start")),
                            found -> !found.isEmpty() && !found.equals(first));
            editor.rollback();
            starting.get(1, TimeUnit.MINUTES).close();
        }

        assertThat(database.query("select name from catalog.products order by slug"))
                .containsExactly("Imported", "Passbox");
        assertThat(output).contains("products: 1 created, 1 updated, 0 unchanged, 0 rejected");
    }

    /** The development data set, into an empty database, by the application as it is deployed. */
    @Test
    void theDevelopmentDataIsTakenOnceAndThenFoundUnchanged(CapturedOutput output) throws SQLException {
        FreshDatabase database = FreshDatabase.create();
        // Relative and upwards, as the README has it: Spring's own conversion to a path refuses that in a web
        // application.
        Path seed = Path.of("").toAbsolutePath().relativize(repositoryFile("tools/seed/catalog-dev.json"));
        assertThat(seed).startsWithRaw(Path.of(".."));
        String pages = "select string_agg(slug || revision, ',' order by slug) from catalog.product_page_view";

        start(database, seed).close();
        List<String> first = database.query(pages);
        start(database, seed).close();

        assertThat(output)
                .contains("products: 66 created, 0 updated, 0 unchanged, 0 rejected")
                .contains("brands and categories: 0 created, 0 updated, 33 unchanged, 0 rejected")
                .contains("products: 0 created, 0 updated, 66 unchanged, 0 rejected");
        assertThat(database.query("select count(*) from catalog.product_page_view"))
                .containsExactly("66");
        assertThat(database.query(pages)).isEqualTo(first);
        assertThat(database.query("select count(seo_title) || ' ' || count(seo_description) from catalog.categories"))
                .containsExactly("31 31");
        // The pictures of the only description that loses some, once for each start.
        assertThat(lines(output, "WARN", "24892406", "vesinhkhuon.com")).isEqualTo(2);
        assertThat(
                        database.query(
                                "select count(*) from catalog.products where description_html like '%https://bizweb.dktcdn.net/%'"))
                .containsExactly("4");
    }

    @Test
    void aFileThatCannotBeReadStopsTheStart() throws IOException, SQLException {
        FreshDatabase database = FreshDatabase.create();
        Path broken = Files.writeString(folder.resolve("broken.json"), "{\"formatVersion\": 9}");

        assertThatThrownBy(() -> start(database, broken)).hasStackTraceContaining("formatVersion");

        assertThat(database.query("select count(*) from catalog.products")).containsExactly("0");
    }

    private ImportResult keep(CatalogBatch batch) {
        batches.add(batch);
        return new ImportResult(batch.brands().size() + batch.products().size(), 0, 0, List.of(), List.of());
    }

    private static List<ProductRecord> numbered(int products) {
        return IntStream.range(0, products)
                .mapToObj(number -> ImportRecords.product("p" + number))
                .toList();
    }

    private void run(CatalogImport catalog, int products) throws IOException {
        run(catalog, numbered(products));
    }

    private void run(CatalogImport catalog, List<ProductRecord> products) throws IOException {
        new CatalogFileRunner(new MigrationProperties(file(products).toString()), catalog)
                .run(new DefaultApplicationArguments());
    }

    private Path file(List<ProductRecord> products) throws IOException {
        CatalogFile content = new CatalogFile(1, List.of(new BrandRecord("b", "B")), List.of(), products);
        return Files.writeString(
                folder.resolve("catalogue.json"), JsonMapper.shared().writeValueAsString(content));
    }

    private static long lines(CapturedOutput output, String... parts) {
        return output.getAll()
                .lines()
                .filter(line -> List.of(parts).stream().allMatch(line::contains))
                .count();
    }

    private static Path repositoryFile(String name) {
        for (Path folder = Path.of("").toAbsolutePath(); folder != null; folder = folder.getParent()) {
            if (Files.isRegularFile(folder.resolve(name))) {
                return folder.resolve(name);
            }
        }
        throw new IllegalStateException(name + " not found; run the tests from inside the repository checkout");
    }

    private static ConfigurableApplicationContext start(FreshDatabase database, Path file) {
        Map<String, String> settings = new LinkedHashMap<>();
        settings.put("spring.profiles.active", "worker");
        settings.put("spring.datasource.url", database.jdbcUrl());
        settings.put("spring.datasource.username", "oks_app");
        settings.put("spring.datasource.password", "oks_app");
        settings.put("spring.flyway.user", "oks_migrator");
        settings.put("spring.flyway.password", "oks_migrator");
        settings.put("oks.platform.flyway.mode", "migrate");
        settings.put(
                "spring.data.redis.url",
                "redis://%s:%d".formatted(TestContainers.VALKEY.getHost(), TestContainers.VALKEY.getMappedPort(6379)));
        settings.put("jobrunr.dashboard.username", "test");
        settings.put("jobrunr.dashboard.password", "test");
        settings.put("server.port", "0");
        settings.put("management.server.port", "0");
        settings.put("OKS_CATALOG_FILE", file.toString());
        return new SpringApplicationBuilder(OksApplication.class)
                .initializers(context ->
                        context.getBeanFactory().registerSingleton("withoutTestClasses", new WithoutTestClasses()))
                .run(settings.entrySet().stream()
                        .map(setting -> "--" + setting.getKey() + "=" + setting.getValue())
                        .toArray(String[]::new));
    }
}
