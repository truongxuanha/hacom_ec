package vn.oks.delivery.application.command;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import vn.oks.catalog.events.CategoriesChanged;
import vn.oks.catalog.events.ProductsChanged.CategoryPage;
import vn.oks.catalog.events.ProductsChanged.Change;
import vn.oks.delivery.application.RefreshPagesJob;
import vn.oks.shared.jobs.BackgroundJob;
import vn.oks.shared.jobs.BackgroundJobs;

/** Which tags and pages a change leads to, and how they are divided into jobs. */
class EnqueueRefreshTests {

    private static final UUID PRODUCT = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final CategoryPage PUMPS =
            new CategoryPage(UUID.fromString("00000000-0000-0000-0000-0000000000c1"), "pumps");
    private static final CategoryPage VALVES =
            new CategoryPage(UUID.fromString("00000000-0000-0000-0000-0000000000c2"), "valves");

    private final List<RefreshPagesJob> stored = new ArrayList<>();
    private final EnqueueRefresh enqueueRefresh = new EnqueueRefresh(new BackgroundJobs() {
        @Override
        public void enqueue(BackgroundJob job) {
            stored.add((RefreshPagesJob) job);
        }

        @Override
        public void scheduleRecurring(String id, String cron, BackgroundJob job) {
            throw new UnsupportedOperationException();
        }
    });

    @Test
    void anEditRefreshesTheProductItsAddressAndTheListsOfItsCategory() {
        enqueueRefresh.execute(List.of(new Change(PRODUCT, Set.of("pump-1"), Set.of(PUMPS), false)));

        assertThat(stored)
                .containsExactly(new RefreshPagesJob(
                        List.of("product:" + PRODUCT, "category:" + PUMPS.id(), "slug:pump-1"),
                        List.of("pump-1", "pumps"),
                        List.of()));
    }

    @Test
    void aNewSlugRefreshesTheFormerOneToo() {
        enqueueRefresh.execute(List.of(new Change(PRODUCT, Set.of("new", "old"), Set.of(), false)));

        assertThat(stored)
                .containsExactly(new RefreshPagesJob(
                        List.of("product:" + PRODUCT, "slug:new", "slug:old"), List.of("new", "old"), List.of()));
    }

    @Test
    void aMoveRefreshesTheListsOfBothCategories() {
        enqueueRefresh.execute(List.of(new Change(PRODUCT, Set.of("pump-1"), Set.of(VALVES, PUMPS), true)));

        assertThat(stored)
                .singleElement()
                .extracting(RefreshPagesJob::tags)
                .isEqualTo(List.of(
                        "product:" + PRODUCT,
                        "products",
                        "category:" + PUMPS.id(),
                        "category:" + VALVES.id(),
                        "slug:pump-1"));
    }

    @Test
    void noChangeIsNoJob() {
        enqueueRefresh.execute(List.of());

        assertThat(stored).isEmpty();
    }

    @Test
    void anImportIsDividedIntoJobsThatEachKeepTheirProductsWhole() {
        List<Change> changes = IntStream.range(0, 250)
                .mapToObj(i ->
                        new Change(UUID.randomUUID(), Set.of("slug-" + i), Set.of(i % 2 == 0 ? PUMPS : VALVES), true))
                .toList();

        enqueueRefresh.execute(changes);

        // The list of all products, two categories and 48 products of two tags: one more would not fit into the job.
        assertThat(stored).hasSize(6).allSatisfy(EnqueueRefreshTests::canRunOnItsOwn);
        assertThat(stored.getFirst().tags()).hasSize(99);
        assertThat(stored.stream().flatMap(job -> job.slugs().stream()).filter(slug -> slug.startsWith("slug-")))
                .containsExactlyElementsOf(changes.stream()
                        .flatMap(change -> change.slugs().stream())
                        .toList());
        for (Change change : changes) {
            String slug = change.slugs().iterator().next();
            assertThat(jobOf(slug).tags())
                    .contains("product:" + change.productId())
                    .containsAll(change.categories().stream()
                            .map(category -> "category:" + category.id())
                            .toList());
        }
    }

    @Test
    void exactly100TagsAreOneJobAndOneMoreIsAnother() {
        enqueueRefresh.execute(List.of(new Change(PRODUCT, slugs(99), Set.of(), false)));
        assertThat(stored)
                .singleElement()
                .satisfies(job -> assertThat(job.tags()).hasSize(100));

        stored.clear();
        enqueueRefresh.execute(List.of(new Change(PRODUCT, slugs(99), Set.of(PUMPS), false)));
        assertThat(stored).hasSize(2);
    }

    /** Jobs run in any order. The page of any slug may be the current one, which shows the product and its category. */
    @Test
    void aProductWithMoreSlugsThanFitIntoAJobRepeatsItsOtherTagsInEach() {
        Set<String> slugs = slugs(250);

        enqueueRefresh.execute(List.of(
                new Change(UUID.randomUUID(), Set.of("before"), Set.of(), false),
                new Change(PRODUCT, slugs, Set.of(PUMPS, VALVES), false),
                new Change(UUID.randomUUID(), Set.of("after"), Set.of(), false)));

        assertThat(stored).allSatisfy(EnqueueRefreshTests::canRunOnItsOwn);
        assertThat(stored.stream()
                        .filter(job -> job.slugs().stream().anyMatch(slugs::contains))
                        .toList())
                .hasSizeGreaterThanOrEqualTo(3)
                .allSatisfy(job -> assertThat(job.tags())
                        .contains("product:" + PRODUCT, "category:" + PUMPS.id(), "category:" + VALVES.id()));
        assertThat(stored.stream().flatMap(job -> job.slugs().stream()))
                .containsExactlyInAnyOrderElementsOf(
                        Stream.concat(slugs.stream(), Stream.of("before", "after", "pumps", "valves"))
                                .toList());
    }

    /** As after a product was put into one more category: its own page is the same. */
    @Test
    void aChangeOfListsAloneRefreshesOnlyThose() {
        enqueueRefresh.execute(List.of(new Change(PRODUCT, Set.of(), Set.of(PUMPS, VALVES), true)));

        assertThat(stored)
                .containsExactly(new RefreshPagesJob(
                        List.of("products", "category:" + PUMPS.id(), "category:" + VALVES.id()),
                        List.of("pumps", "valves"),
                        List.of("/collections/all")));
    }

    /** None is left out, and no page is requested in a job that has not dropped it. */
    @ParameterizedTest
    @CsvSource({"250, 3", "98, 3", "99, 1", "100, 1", "101, 0", "60, 150"})
    void categoriesThatDoNotFitIntoAJobAreDivided(int categoryCount, int slugCount) {
        Set<CategoryPage> categories = categories(categoryCount);
        Set<String> slugs = slugs(slugCount);

        enqueueRefresh.execute(List.of(new Change(PRODUCT, slugs, categories, false)));

        assertThat(stored).hasSizeGreaterThan(1).allSatisfy(EnqueueRefreshTests::canRunOnItsOwn);
        assertThat(stored)
                .allSatisfy(job -> assertThat(job.slugs().stream().noneMatch(slugs::contains)
                                || job.tags().contains("product:" + PRODUCT))
                        .isTrue());
        assertThat(stored.stream().flatMap(job -> job.tags().stream()).collect(Collectors.toSet()))
                .containsAll(slugs.stream().map(slug -> "slug:" + slug).toList())
                .containsAll(categories.stream().map(EnqueueRefreshTests::tagOf).toList());
        // Each page once, in a job that drops its tag.
        assertThat(stored.stream().flatMap(job -> job.slugs().stream()))
                .containsExactlyInAnyOrderElementsOf(
                        Stream.concat(slugs.stream(), categories.stream().map(CategoryPage::slug))
                                .toList());
    }

    /** One job for each slug would be the result of repeating them all. */
    @Test
    void manyCategoriesAreNotRepeatedForEverySlug() {
        Set<CategoryPage> categories = categories(98);

        enqueueRefresh.execute(List.of(new Change(PRODUCT, slugs(98), categories, false)));

        assertThat(stored).hasSize(2);
    }

    /** Also for a product without a category: the list of all products has it. */
    @Test
    void aChangeOnTheListOfAllProductsRefreshesThatToo() {
        enqueueRefresh.execute(List.of(new Change(PRODUCT, Set.of("pump-1"), Set.of(), true)));
        enqueueRefresh.execute(List.of(new Change(PRODUCT, Set.of("pump-1"), Set.of(PUMPS), true)));

        assertThat(stored)
                .containsExactly(
                        new RefreshPagesJob(
                                List.of("product:" + PRODUCT, "products", "slug:pump-1"),
                                List.of("pump-1"),
                                List.of("/collections/all")),
                        new RefreshPagesJob(
                                List.of("product:" + PRODUCT, "products", "category:" + PUMPS.id(), "slug:pump-1"),
                                List.of("pump-1", "pumps"),
                                List.of("/collections/all")));
    }

    @ParameterizedTest
    @CsvSource({"250, 3", "98, 1", "97, 1", "0, 250"})
    void theListOfAllProductsIsRefreshedHoweverTheTagsAreDivided(int categoryCount, int slugCount) {
        Set<CategoryPage> categories = categories(categoryCount);

        enqueueRefresh.execute(List.of(new Change(PRODUCT, slugs(slugCount), categories, true)));

        assertThat(stored).allSatisfy(EnqueueRefreshTests::canRunOnItsOwn);
        assertThat(stored.stream().flatMap(job -> job.tags().stream()))
                .contains("products")
                .containsAll(categories.stream().map(EnqueueRefreshTests::tagOf).toList());
    }

    /** The one that does so comes last, when no other is to drop them again. The pages of the products come first. */
    @Test
    void theListsAnImportChangesAreRequestedOnceAndNotByEveryJob() {
        List<Change> changes = IntStream.range(0, 250)
                .mapToObj(i -> new Change(UUID.randomUUID(), Set.of("slug-" + i), Set.of(PUMPS, VALVES), true))
                .toList();

        enqueueRefresh.execute(changes);

        assertThat(stored).hasSizeGreaterThan(5).allSatisfy(EnqueueRefreshTests::canRunOnItsOwn);
        assertThat(stored)
                .allSatisfy(job -> assertThat(job.tags())
                        .contains("products", "category:" + PUMPS.id(), "category:" + VALVES.id()));
        assertThat(stored.subList(0, stored.size() - 1)).allSatisfy(job -> {
            assertThat(job.slugs()).doesNotContain("pumps", "valves");
            assertThat(job.paths()).isEmpty();
        });
        assertThat(stored.getLast().slugs()).contains("slug-249").endsWith("pumps", "valves");
        assertThat(stored.getLast().paths()).containsExactly("/collections/all");
    }

    @Test
    void newCategoriesRefreshTheirAddressesAndRequestThePagesOfAll() {
        enqueueRefresh.ofCategories(
                new CategoriesChanged(Set.of("valves", "pumps"), Set.of("tools", "pumps", "cables", "valves")));

        assertThat(stored)
                .containsExactly(new RefreshPagesJob(
                        List.of("categories", "slug:pumps", "slug:valves"),
                        List.of("pumps", "valves", "cables", "tools"),
                        List.of("/collections/all")));
    }

    /** As after a category got another name: its address answers with the same page as before, made of newer data. */
    @Test
    void categoriesThatKeepTheirAddressesAreOnlyRequested() {
        enqueueRefresh.ofCategories(new CategoriesChanged(Set.of(), Set.of("pumps", "valves")));

        assertThat(stored)
                .containsExactly(new RefreshPagesJob(
                        List.of("categories"), List.of("pumps", "valves"), List.of("/collections/all")));
    }

    /** Jobs run in any order, so each drops what the pages it requests are made of. */
    @ParameterizedTest
    @CsvSource({"99, 1", "100, 2", "250, 3"})
    void moreCategoriesThanFitIntoAJobAreDivided(int slugCount, int jobCount) {
        Set<String> slugs = slugs(slugCount);

        enqueueRefresh.ofCategories(new CategoriesChanged(slugs, Set.of("former-0", "pumps")));

        assertThat(stored).hasSize(jobCount).allSatisfy(job -> {
            assertThat(job.tags())
                    .hasSizeLessThanOrEqualTo(100)
                    .doesNotHaveDuplicates()
                    .contains("categories");
            assertThat(job.tags())
                    .containsAll(job.slugs().stream()
                            .filter(slugs::contains)
                            .map(slug -> "slug:" + slug)
                            .toList());
        });
        assertThat(stored.stream().flatMap(job -> job.slugs().stream()))
                .containsExactlyInAnyOrderElementsOf(
                        Stream.concat(slugs.stream(), Stream.of("pumps")).toList());
        assertThat(stored.stream().flatMap(job -> job.paths().stream())).containsExactly("/collections/all");
    }

    private static Set<CategoryPage> categories(int count) {
        return Stream.generate(UUID::randomUUID)
                .limit(count)
                .map(id -> new CategoryPage(id, "category-" + id))
                .collect(Collectors.toSet());
    }

    private static String tagOf(CategoryPage category) {
        return "category:" + category.id();
    }

    private RefreshPagesJob jobOf(String slug) {
        return stored.stream()
                .filter(job -> job.slugs().contains(slug))
                .findFirst()
                .orElseThrow();
    }

    private static void canRunOnItsOwn(RefreshPagesJob job) {
        assertThat(job.tags()).hasSizeLessThanOrEqualTo(100).doesNotHaveDuplicates();
        assertThat(job.tags())
                .containsAll(
                        job.slugs().stream().map(EnqueueRefreshTests::tagOfPage).toList());
        assertThat(job.slugs()).doesNotHaveDuplicates();
        assertThat(job.paths().isEmpty() || job.tags().contains("products")).isTrue();
    }

    private static String tagOfPage(String slug) {
        return switch (slug) {
            case "pumps" -> tagOf(PUMPS);
            case "valves" -> tagOf(VALVES);
            default ->
                slug.startsWith("category-") ? "category:" + slug.substring("category-".length()) : "slug:" + slug;
        };
    }

    private static Set<String> slugs(int count) {
        Set<String> slugs = new HashSet<>();
        IntStream.range(0, count).forEach(i -> slugs.add("former-" + i));
        return slugs;
    }
}
