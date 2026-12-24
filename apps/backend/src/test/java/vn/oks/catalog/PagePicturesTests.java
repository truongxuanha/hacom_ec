package vn.oks.catalog;

import static org.assertj.core.api.Assertions.assertThat;
import static vn.oks.catalog.CatalogTestData.unique;
import static vn.oks.catalog.ContentBuilder.content;
import static vn.oks.jooq.catalog.Tables.PRODUCT_PAGE_VIEW;

import java.util.Set;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.jooq.DSLContext;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.annotation.Transactional;
import vn.oks.TestcontainersConfiguration;
import vn.oks.catalog.domain.HttpsUrl;
import vn.oks.catalog.domain.MediaItem;
import vn.oks.catalog.domain.Product;
import vn.oks.media.events.PicturesReady;

/**
 * From the news that pictures are ready to the job that refreshes the pages. All of it in the one transaction of the test,
 * which sees the jobs although nothing is committed.
 */
@SpringBootTest
@ActiveProfiles("api")
@TestPropertySource(properties = "oks.media.public-base-url=" + PageTestPictures.BASE_URL)
@Import({TestcontainersConfiguration.class, CatalogTestData.class, PageTestPictures.class})
@Transactional
class PagePicturesTests {

    @Autowired
    private ApplicationEventPublisher events;

    @Autowired
    private CatalogTestData data;

    @Autowired
    private PageTestPictures pictures;

    @Autowired
    private DSLContext dsl;

    @Test
    void fivePicturesOfAProductRebuildItsPageOnce() {
        String[] urls = IntStream.range(0, 5).mapToObj(i -> address()).toArray(String[]::new);
        // First, because all pages take their revisions from one sequence.
        Product other = data.shown(content().media(picture(address())));
        Product product = data.shown(content()
                .media(Stream.of(urls).limit(4).map(PagePicturesTests::picture).toArray(MediaItem[]::new))
                .description("<p><img src=\"" + urls[4] + "\"></p>"));
        long revision = revision(product);
        long ofOther = revision(other);
        for (int i = 0; i < urls.length; i++) {
            pictures.finish(urls[i], Character.forDigit(i, 10));
        }

        events.publishEvent(new PicturesReady(Set.of(urls)));

        assertThat(revision(product)).isEqualTo(revision + 1);
        assertThat(refreshJobs(product)).isOne();
        assertThat(revision(other)).isEqualTo(ofOther);
        assertThat(refreshJobs(other)).isZero();

        events.publishEvent(new PicturesReady(Set.of(urls)));

        assertThat(revision(product)).isEqualTo(revision + 1);
        assertThat(refreshJobs(product)).isOne();
    }

    private static MediaItem picture(String url) {
        return new MediaItem(new HttpsUrl(url), null, null, null);
    }

    private static String address() {
        return "https://cdn.oks.vn/" + unique("picture") + ".jpg";
    }

    private long revision(Product product) {
        return dsl.select(PRODUCT_PAGE_VIEW.REVISION)
                .from(PRODUCT_PAGE_VIEW)
                .where(PRODUCT_PAGE_VIEW.PRODUCT_ID.eq(product.id().value()))
                .fetchSingle()
                .value1();
    }

    private int refreshJobs(Product product) {
        return dsl.fetchSingle(
                        "select count(*) from jobrunr.jobrunr_jobs where jobasjson like '%RefreshPagesJob%' and jobasjson like ?",
                        "%" + product.id().value() + "%")
                .get(0, Integer.class);
    }
}
