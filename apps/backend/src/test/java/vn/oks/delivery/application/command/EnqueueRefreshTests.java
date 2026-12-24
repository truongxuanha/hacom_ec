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
import vn.oks.catalog.events.ProductsChanged.Change;
import vn.oks.delivery.application.RefreshPagesJob;
import vn.oks.shared.jobs.BackgroundJob;
import vn.oks.shared.jobs.BackgroundJobs;

/** Which tags and pages a change leads to, and how they are divided into jobs. */
class EnqueueRefreshTests {

    private static final UUID PRODUCT = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID PUMPS = UUID.fromString("00000000-0000-0000-0000-0000000000c1");
    private static final UUID VALVES = UUID.fromString("00000000-0000-0000-0000-0000000000c2");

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
                        List.of("product:" + PRODUCT, "category:" + PUMPS, "slug:pump-1"), List.of("pump-1")));
    }

    @Test
    void aNewSlugRefreshesTheFormerOneToo() {
        enqueueRefresh.execute(List.of(new Change(PRODUCT, Set.of("new", "old"), Set.of(), false)));

        assertThat(stored)
                .containsExactly(new RefreshPagesJob(
                        List.of("product:" + PRODUCT, "slug:new", "slug:old"), List.of("new", "old")));
    }

    @Test
    void aMoveRefreshesTheListsOfBothCategories() {
        enqueueRefresh.execute(List.of(new Change(PRODUCT, Set.of("pump-1"), Set.of(VALVES, PUMPS), false)));

        assertThat(stored)
                .singleElement()
                .extracting(RefreshPagesJob::tags)
                .isEqualTo(List.of("product:" + PRODUCT, "category:" + PUMPS, "category:" + VALVES, "slug:pump-1"));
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
                        new Change(UUID.randomUUID(), Set.of("slug-" + i), Set.of(i % 2 == 0 ? PUMPS : VALVES), false))
                .toList();

        enqueueRefresh.execute(changes);

        // Two categories and 49 products of two tags fill a job.
        assertThat(stored).hasSize(6).allSatisfy(EnqueueRefreshTests::canRunOnItsOwn);
        assertThat(stored.getFirst().tags()).hasSize(100);
        assertThat(stored.stream().flatMap(job -> job.slugs().stream()))
                .containsExactlyElementsOf(changes.stream()
                        .flatMap(change -> change.slugs().stream())
                        .toList());
        for (Change change : changes) {
            String slug = change.slugs().iterator().next();
            assertThat(jobOf(slug).tags())
                    .contains("product:" + change.productId())
                    .containsAll(change.categoryIds().stream()
                            .map(id -> "category:" + id)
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
                        .contains("product:" + PRODUCT, "category:" + PUMPS, "category:" + VALVES));
        assertThat(stored.stream().flatMap(job -> job.slugs().stream()))
                .containsExactlyInAnyOrderElementsOf(Stream.concat(slugs.stream(), Stream.of("before", "after"))
                        .toList());
    }

    /** As after a product was put into one more category: its own page is the same. */
    @Test
    void aChangeOfListsAloneRefreshesOnlyThose() {
        enqueueRefresh.execute(List.of(new Change(PRODUCT, Set.of(), Set.of(PUMPS, VALVES), false)));

        assertThat(stored)
                .containsExactly(new RefreshPagesJob(List.of("category:" + PUMPS, "category:" + VALVES), List.of()));
    }

    /** None is left out, and no page is requested in a job that has not dropped it. */
    @ParameterizedTest
    @CsvSource({"250, 3", "98, 3", "99, 1", "100, 1", "101, 0", "60, 150"})
    void categoriesThatDoNotFitIntoAJobAreDivided(int categoryCount, int slugCount) {
        Set<UUID> categories =
                Stream.generate(UUID::randomUUID).limit(categoryCount).collect(Collectors.toSet());
        Set<String> slugs = slugs(slugCount);

        enqueueRefresh.execute(List.of(new Change(PRODUCT, slugs, categories, false)));

        assertThat(stored).hasSizeGreaterThan(1).allSatisfy(EnqueueRefreshTests::canRunOnItsOwn);
        assertThat(stored)
                .allSatisfy(
                        job -> assertThat(job.slugs().isEmpty() || job.tags().contains("product:" + PRODUCT))
                                .isTrue());
        assertThat(stored.stream().flatMap(job -> job.tags().stream()).collect(Collectors.toSet()))
                .containsAll(slugs.stream().map(slug -> "slug:" + slug).toList())
                .containsAll(categories.stream().map(id -> "category:" + id).toList());
        assertThat(stored.stream().flatMap(job -> job.slugs().stream())).containsExactlyInAnyOrderElementsOf(slugs);
    }

    /** One job for each slug would be the result of repeating them all. */
    @Test
    void manyCategoriesAreNotRepeatedForEverySlug() {
        Set<UUID> categories = Stream.generate(UUID::randomUUID).limit(98).collect(Collectors.toSet());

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
                                List.of("product:" + PRODUCT, "products", "slug:pump-1"), List.of("pump-1")),
                        new RefreshPagesJob(
                                List.of("product:" + PRODUCT, "products", "category:" + PUMPS, "slug:pump-1"),
                                List.of("pump-1")));
    }

    @ParameterizedTest
    @CsvSource({"250, 3", "98, 1", "97, 1", "0, 250"})
    void theListOfAllProductsIsRefreshedHoweverTheTagsAreDivided(int categoryCount, int slugCount) {
        Set<UUID> categories =
                Stream.generate(UUID::randomUUID).limit(categoryCount).collect(Collectors.toSet());

        enqueueRefresh.execute(List.of(new Change(PRODUCT, slugs(slugCount), categories, true)));

        assertThat(stored).allSatisfy(EnqueueRefreshTests::canRunOnItsOwn);
        assertThat(stored.stream().flatMap(job -> job.tags().stream()))
                .contains("products")
                .containsAll(categories.stream().map(id -> "category:" + id).toList());
    }

    @Test
    void changedCategoriesRefreshTheirAddressesAndEveryPageThatShowsCategories() {
        enqueueRefresh.ofCategories(Set.of("valves", "pumps"));

        assertThat(stored)
                .containsExactly(new RefreshPagesJob(
                        List.of("categories", "slug:pumps", "slug:valves"), List.of("pumps", "valves")));
    }

    /** Jobs run in any order, so each drops what the pages it requests are made of. */
    @Test
    void moreCategoriesThanFitIntoAJobAreDivided() {
        Set<String> slugs = slugs(250);

        enqueueRefresh.ofCategories(slugs);

        assertThat(stored).hasSize(3).allSatisfy(EnqueueRefreshTests::canRunOnItsOwn);
        assertThat(stored).allSatisfy(job -> assertThat(job.tags()).contains("categories"));
        assertThat(stored.stream().flatMap(job -> job.slugs().stream())).containsExactlyInAnyOrderElementsOf(slugs);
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
                .containsAll(job.slugs().stream().map(slug -> "slug:" + slug).toList());
    }

    private static Set<String> slugs(int count) {
        Set<String> slugs = new HashSet<>();
        IntStream.range(0, count).forEach(i -> slugs.add("former-" + i));
        return slugs;
    }
}
