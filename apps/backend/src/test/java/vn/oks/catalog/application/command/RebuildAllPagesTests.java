package vn.oks.catalog.application.command;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static vn.oks.catalog.CatalogTestData.unique;
import static vn.oks.catalog.ContentBuilder.content;
import static vn.oks.jooq.catalog.Tables.PRODUCT_PAGE_VIEW;
import static vn.oks.jooq.catalog.Tables.PRODUCT_PICTURES;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.IntStream;
import org.jooq.DSLContext;
import org.jooq.JSONB;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestComponent;
import org.springframework.context.annotation.Import;
import org.springframework.context.event.EventListener;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import vn.oks.catalog.CatalogStorageTest;
import vn.oks.catalog.CatalogTestData;
import vn.oks.catalog.PageTestPictures;
import vn.oks.catalog.application.RebuildPagesJob;
import vn.oks.catalog.domain.HttpsUrl;
import vn.oks.catalog.domain.MediaItem;
import vn.oks.catalog.domain.Product;
import vn.oks.catalog.domain.ProductStatus;
import vn.oks.catalog.events.ProductsChanged;
import vn.oks.catalog.events.ProductsChanged.Change;
import vn.oks.shared.jobs.BackgroundJobHandler;

/** The job as the worker runs it. The database also has whatever other tests have left. */
@CatalogStorageTest(roles = "worker")
@Import(RebuildAllPagesTests.Events.class)
class RebuildAllPagesTests {

    /** @param transaction the number PostgreSQL has given it */
    private record Heard(String transaction, List<Change> changes) {}

    @TestComponent
    static class Events {

        private final List<Heard> heard = new ArrayList<>();
        private final DSLContext dsl;
        private @Nullable UUID refused;

        Events(DSLContext dsl) {
            this.dsl = dsl;
        }

        @EventListener
        void on(ProductsChanged event) {
            if (event.changes().stream().anyMatch(change -> change.productId().equals(refused))) {
                throw new IllegalStateException("refused");
            }
            String transaction =
                    dsl.fetchSingle("select pg_current_xact_id()::text").get(0, String.class);
            heard.add(new Heard(transaction, event.changes()));
        }
    }

    @Autowired
    private BackgroundJobHandler<RebuildPagesJob> handler;

    @Autowired
    private CatalogTestData data;

    @Autowired
    private PageTestPictures pictures;

    @Autowired
    private DSLContext dsl;

    @Autowired
    private PlatformTransactionManager transactions;

    @Autowired
    private Events events;

    private TransactionTemplate tx;

    @BeforeEach
    void nothingHeard() {
        tx = new TransactionTemplate(transactions);
        events.heard.clear();
        events.refused = null;
    }

    @Test
    void everyPageIsBuiltAgainInGroupsAndOnlyOnce() throws Exception {
        String ofDraft = address();
        AtomicReference<Product> draft = new AtomicReference<>();
        List<Product> products = tx.execute(status -> {
            draft.set(data.shown(content().status(ProductStatus.DRAFT).media(picture(ofDraft))));
            return IntStream.range(0, 230)
                    .mapToObj(i -> data.shown(content().media(picture(address()))))
                    .toList();
        });
        assertThat(products).isNotNull();
        List<UUID> ids = products.stream().map(product -> product.id().value()).toList();
        // As they were stored before this version.
        dsl.update(PRODUCT_PAGE_VIEW)
                .set(PRODUCT_PAGE_VIEW.CARD, JSONB.valueOf("{}"))
                .where(PRODUCT_PAGE_VIEW.PRODUCT_ID.in(ids))
                .execute();
        dsl.deleteFrom(PRODUCT_PICTURES).execute();
        pictures.forget(ofDraft);

        handler.handle(new RebuildPagesJob());

        assertThat(events.heard).allSatisfy(heard -> assertThat(heard.changes()).hasSizeBetween(1, 100));
        assertThat(events.heard).extracting(Heard::transaction).doesNotHaveDuplicates();
        assertThat(events.heard.stream().flatMap(heard -> heard.changes().stream()))
                .extracting(Change::productId)
                .doesNotHaveDuplicates()
                .containsAll(ids);
        assertThat(dsl.fetchCount(
                        PRODUCT_PAGE_VIEW,
                        PRODUCT_PAGE_VIEW.PRODUCT_ID.in(ids).and(PRODUCT_PAGE_VIEW.CARD.ne(JSONB.valueOf("{}")))))
                .isEqualTo(ids.size());
        assertThat(dsl.fetchCount(PRODUCT_PICTURES, PRODUCT_PICTURES.PRODUCT_ID.in(ids)))
                .isEqualTo(ids.size());
        assertThat(pictures.of(draft.get())).containsExactly(ofDraft);
        assertThat(pictures.recorded(ofDraft)).isOne();
        assertThat(events.heard.stream().flatMap(heard -> heard.changes().stream()))
                .extracting(Change::productId)
                .doesNotContain(draft.get().id().value());

        Map<UUID, Long> revisions = revisions();
        List<String> written = pictureRows();
        events.heard.clear();
        handler.handle(new RebuildPagesJob());

        assertThat(revisions()).isEqualTo(revisions);
        assertThat(pictureRows()).isEqualTo(written);
        assertThat(events.heard).isEmpty();
    }

    @Test
    void oneProductThatFailsDoesNotHoldBackTheOthers() {
        List<Product> products = tx.execute(status ->
                IntStream.range(0, 120).mapToObj(i -> data.shown(content())).toList());
        assertThat(products).isNotNull();
        List<UUID> ids = products.stream().map(product -> product.id().value()).toList();
        dsl.update(PRODUCT_PAGE_VIEW)
                .set(PRODUCT_PAGE_VIEW.CARD, JSONB.valueOf("{}"))
                .where(PRODUCT_PAGE_VIEW.PRODUCT_ID.in(ids))
                .execute();
        UUID bad = ids.get(5);
        events.refused = bad;

        assertThatThrownBy(() -> handler.handle(new RebuildPagesJob())).hasMessageContaining("1 group");

        assertThat(dsl.select(PRODUCT_PAGE_VIEW.PRODUCT_ID)
                        .from(PRODUCT_PAGE_VIEW)
                        .where(PRODUCT_PAGE_VIEW.PRODUCT_ID.in(ids))
                        .and(PRODUCT_PAGE_VIEW.CARD.eq(JSONB.valueOf("{}")))
                        .fetch(PRODUCT_PAGE_VIEW.PRODUCT_ID))
                .containsExactly(bad);

        events.refused = null;
        assertThatCode(() -> handler.handle(new RebuildPagesJob())).doesNotThrowAnyException();
        assertThat(events.heard.getLast().changes())
                .extracting(Change::productId)
                .containsExactly(bad);
    }

    /** With the transaction that has written each of them. */
    private List<String> pictureRows() {
        return dsl.fetch("select xmin || ' ' || product_id || ' ' || url from catalog.product_pictures order by 1")
                .getValues(0, String.class);
    }

    private Map<UUID, Long> revisions() {
        return dsl.select(PRODUCT_PAGE_VIEW.PRODUCT_ID, PRODUCT_PAGE_VIEW.REVISION)
                .from(PRODUCT_PAGE_VIEW)
                .fetchMap(PRODUCT_PAGE_VIEW.PRODUCT_ID, PRODUCT_PAGE_VIEW.REVISION);
    }

    private static MediaItem picture(String url) {
        return new MediaItem(new HttpsUrl(url), null, null, null);
    }

    private static String address() {
        return "https://cdn.oks.vn/" + unique("picture") + ".jpg";
    }
}
