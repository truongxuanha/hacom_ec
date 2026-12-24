package vn.oks.media.application.command;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import vn.oks.media.MediaProperties;
import vn.oks.media.MediaStorageTest;
import vn.oks.media.MediaTestData;
import vn.oks.media.Picture;
import vn.oks.media.Picture.Variant;
import vn.oks.media.PictureLibrary;
import vn.oks.media.PictureLibrary.Problem;
import vn.oks.media.application.ClaimedSource;
import vn.oks.media.application.port.out.PictureQueue;
import vn.oks.media.domain.Asset;
import vn.oks.shared.jobs.BackgroundJobs;

/** The module as catalog sees it, with real transactions and the real store of jobs. */
@MediaStorageTest
class RegisterPicturesTests {

    private static final String ONE = "https://source.example/one.jpg";
    private static final String TWO = "https://source.example/two.jpg";

    @Autowired
    private PictureLibrary library;

    @Autowired
    private PictureQueue queue;

    @Autowired
    private BackgroundJobs jobs;

    @Autowired
    private MediaTestData data;

    @Autowired
    private PlatformTransactionManager transactions;

    private TransactionTemplate tx;

    @BeforeEach
    void anEmptyQueue() {
        tx = new TransactionTemplate(transactions);
        data.clear();
    }

    @AfterEach
    void leaveNoJobs() {
        data.clear();
    }

    @Test
    void newAddressesAreStoredWithOneJobForAllOfThem() {
        assertThat(pictures(ONE, TWO)).isEmpty();

        assertThat(data.count("sources")).isEqualTo(2);
        assertThat(data.jobs()).isOne();
    }

    @Test
    void theJobBelongsToTheTransactionOfTheCaller() {
        tx.executeWithoutResult(status -> {
            library.pictures(List.of(ONE));
            assertThat(data.jobs()).isOne();
            status.setRollbackOnly();
        });

        assertThat(data.count("sources")).isZero();
        assertThat(data.jobs()).isZero();
    }

    @Test
    void knownAddressesNeedNoOtherJob() {
        pictures(ONE);

        pictures(ONE, ONE);
        assertThat(data.jobs()).isOne();

        pictures(ONE, TWO);
        assertThat(data.jobs()).isEqualTo(2);
    }

    @Test
    void nothingAskedIsNothingDone() {
        assertThat(pictures()).isEmpty();
        assertThat(data.jobs()).isZero();
    }

    /** Nothing would come of the job. */
    @Test
    void anAddressThatIsTooLongIsShownAsItIs() {
        assertThat(pictures("https://source.example/" + "ế".repeat(1900))).isEmpty();

        assertThat(data.count("sources")).isZero();
        assertThat(data.jobs()).isZero();
    }

    @Test
    void readyPicturesComeWithTheirAddresses() {
        pictures(ONE);
        Asset asset = MediaTestData.asset('a');
        queue.finish(queue.claim().orElseThrow(), asset);

        String directory = "https://pictures.example/shop/i/" + asset.hash() + "/";
        assertThat(pictures(ONE, TWO))
                .isEqualTo(Map.of(
                        ONE,
                        new Picture(
                                300,
                                200,
                                List.of(
                                        new Variant(160, directory + "160.avif"),
                                        new Variant(300, directory + "300.avif")),
                                directory + "300.jpg")));
    }

    @Test
    void withoutAnAddressOfOurOwnPicturesAreRecordedAndNotUsed() {
        pictures(ONE);
        queue.finish(queue.claim().orElseThrow(), MediaTestData.asset('a'));
        PictureLibrary unconfigured =
                new RegisterPictures(queue, jobs, new PictureAddresses(new MediaProperties(""), new MockEnvironment()));

        Map<String, Picture> pictures = tx.execute(status -> unconfigured.pictures(List.of(ONE, TWO)));

        assertThat(pictures).isEmpty();
        assertThat(data.count("sources")).isEqualTo(2);
        assertThat(data.jobs()).isEqualTo(2);
    }

    /** On its own the answer could be out of date before the caller has stored anything. */
    @Test
    void needsTheTransactionOfTheCaller() {
        assertThatThrownBy(() -> library.pictures(List.of(ONE))).isInstanceOf(IllegalTransactionStateException.class);
    }

    @Test
    void aRejectedPictureIsAProblem() {
        pictures(ONE);
        ClaimedSource claimed = queue.claim().orElseThrow();
        queue.reject(claimed, "Not a picture");

        assertThat(library.problems()).containsExactly(new Problem(ONE, true, 1, "Not a picture"));
    }

    private Map<String, Picture> pictures(String... urls) {
        Map<String, Picture> pictures = tx.execute(status -> library.pictures(List.of(urls)));
        assertThat(pictures).isNotNull();
        return pictures;
    }
}
