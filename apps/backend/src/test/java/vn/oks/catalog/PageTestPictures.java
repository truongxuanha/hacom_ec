package vn.oks.catalog;

import static vn.oks.jooq.catalog.Tables.PRODUCT_PICTURES;
import static vn.oks.jooq.media.Tables.SOURCES;
import static vn.oks.jooq.media.Tables.UNANNOUNCED;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.jooq.DSLContext;
import org.jooq.impl.DSL;
import org.springframework.boot.test.context.TestComponent;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import vn.oks.catalog.domain.Product;
import vn.oks.media.MediaTestData;
import vn.oks.media.application.ClaimedSource;
import vn.oks.media.application.port.out.PictureQueue;
import vn.oks.media.events.PicturesReady;

/** Does to the pictures of pages what the worker does, without any file. A picture is recorded when a page is built with it. */
@TestComponent
public class PageTestPictures {

    /** For {@code oks.media.public-base-url}. */
    public static final String BASE_URL = "https://pictures.example/shop";

    private final PictureQueue queue;
    private final DSLContext dsl;
    private final ApplicationEventPublisher events;
    private final TransactionTemplate transaction;

    PageTestPictures(
            PictureQueue queue,
            DSLContext dsl,
            ApplicationEventPublisher events,
            PlatformTransactionManager transactions) {
        this.queue = queue;
        this.dsl = dsl;
        this.events = events;
        this.transaction = new TransactionTemplate(transactions);
    }

    /** With a picture of 300 x 200 in the widths 160 and 300, whose content is named by the digit. */
    public void finish(String url, char digit) {
        queue.finish(claimed(url), MediaTestData.asset(digit));
    }

    public void reject(String url, String reason) {
        queue.reject(claimed(url), reason);
    }

    public static String fallbackUrl(char digit) {
        return BASE_URL + "/i/" + String.valueOf(digit).repeat(64) + "/300.jpg";
    }

    /** Tells of every picture that became ready. */
    public void announce() {
        transaction.executeWithoutResult(status -> {
            Map<UUID, String> ready = queue.unannounced(500, Set.of());
            queue.announced(ready.keySet());
            events.publishEvent(new PicturesReady(Set.copyOf(ready.values())));
        });
    }

    /** The addresses this product is found by. */
    public List<String> of(Product product) {
        return dsl.selectFrom(PRODUCT_PICTURES)
                .where(PRODUCT_PICTURES.PRODUCT_ID.eq(product.id().value()))
                .fetch(PRODUCT_PICTURES.URL);
    }

    public int recorded(String... urls) {
        return dsl.fetchCount(SOURCES, SOURCES.URL.in(urls));
    }

    /** As if no page had ever had them. */
    public void forget(String... urls) {
        dsl.deleteFrom(UNANNOUNCED)
                .where(UNANNOUNCED.SOURCE_ID.in(
                        DSL.select(SOURCES.ID).from(SOURCES).where(SOURCES.URL.in(urls))))
                .execute();
        dsl.deleteFrom(SOURCES).where(SOURCES.URL.in(urls)).execute();
    }

    /** The jobs that fetch pictures, whoever has asked for them. */
    public int jobs() {
        return dsl.fetchSingle("select count(*) from jobrunr.jobrunr_jobs where jobasjson like '%ProcessPicturesJob%'")
                .get(0, Integer.class);
    }

    /** By nobody else: its attempts are counted when it is taken from the queue. */
    private ClaimedSource claimed(String url) {
        return dsl.selectFrom(SOURCES)
                .where(SOURCES.URL.eq(url))
                .fetchSingle(row -> new ClaimedSource(row.getId(), row.getUrl(), row.getAttempts()));
    }
}
