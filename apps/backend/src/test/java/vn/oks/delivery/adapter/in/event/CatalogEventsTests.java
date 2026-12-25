package vn.oks.delivery.adapter.in.event;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;
import vn.oks.TestcontainersConfiguration;
import vn.oks.catalog.events.CategoriesChanged;
import vn.oks.catalog.events.ProductsChanged;
import vn.oks.catalog.events.ProductsChanged.CategoryPage;
import vn.oks.catalog.events.ProductsChanged.Change;
import vn.oks.delivery.application.RefreshPagesJob;

/** The api role, which is told of no storefront, no key and no Cloudflare: the jobs are stored all the same. */
@SpringBootTest
@ActiveProfiles("api")
@Import(TestcontainersConfiguration.class)
class CatalogEventsTests {

    @Autowired
    private ApplicationEventPublisher events;

    @Autowired
    private TransactionTemplate transaction;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private JsonMapper json;

    private final UUID product = UUID.randomUUID();
    private final UUID category = UUID.randomUUID();
    private final ProductsChanged event = new ProductsChanged(List.of(new Change(
            product, Set.of("new-" + product), Set.of(new CategoryPage(category, "group-" + category)), false)));

    @Test
    void aCommittedChangeLeavesAJobTheWorkerCanRead() {
        transaction.executeWithoutResult(status -> events.publishEvent(event));

        assertThat(jobsMentioning(product))
                .containsExactly(new RefreshPagesJob(
                        List.of("product:" + product, "category:" + category, "slug:new-" + product),
                        List.of("new-" + product, "group-" + category),
                        List.of()));
    }

    @Test
    void aChangeThatIsRolledBackLeavesNone() {
        transaction.executeWithoutResult(status -> {
            events.publishEvent(event);
            assertThat(jobsMentioning(product)).hasSize(1);
            status.setRollbackOnly();
        });

        assertThat(jobsMentioning(product)).isEmpty();
    }

    @Test
    void anImportBatchLeavesOneJobPer100Tags() {
        List<Change> changes = IntStream.range(0, 250)
                .mapToObj(i -> new Change(
                        UUID.randomUUID(),
                        Set.of("slug-" + i + "-" + category),
                        Set.of(new CategoryPage(category, "group-" + category)),
                        false))
                .toList();

        transaction.executeWithoutResult(status -> events.publishEvent(new ProductsChanged(changes)));

        assertThat(jobsMentioning(category))
                .hasSize(6)
                .allSatisfy(job -> assertThat(job.tags()).hasSizeLessThanOrEqualTo(100));
    }

    @Test
    void changedCategoriesLeaveAJobWhenTheyAreCommittedAndNoneWhenRolledBack() {
        CategoriesChanged changed =
                new CategoriesChanged(Set.of("group-" + category), Set.of("group-" + category, "other"));

        transaction.executeWithoutResult(status -> {
            events.publishEvent(changed);
            assertThat(jobsMentioning(category)).hasSize(1);
            status.setRollbackOnly();
        });
        assertThat(jobsMentioning(category)).isEmpty();

        transaction.executeWithoutResult(status -> events.publishEvent(changed));
        assertThat(jobsMentioning(category))
                .containsExactly(new RefreshPagesJob(
                        List.of("categories", "slug:group-" + category),
                        List.of("group-" + category, "other"),
                        List.of("/collections/all")));
    }

    private List<RefreshPagesJob> jobsMentioning(UUID id) {
        return jdbc
                .queryForList(
                        "select jobasjson from jobrunr.jobrunr_jobs where jobasjson like ?",
                        String.class,
                        "%" + id + "%")
                .stream()
                .map(job -> json.readValue(
                        json.readTree(job)
                                .at("/jobDetails/jobParameters/0/object/payload")
                                .asString(),
                        RefreshPagesJob.class))
                .toList();
    }
}
