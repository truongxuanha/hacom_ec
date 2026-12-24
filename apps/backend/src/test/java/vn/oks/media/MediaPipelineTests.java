package vn.oks.media;

import static java.nio.charset.StandardCharsets.ISO_8859_1;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import javax.imageio.ImageIO;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import vn.oks.media.MediaProperties.Storage;
import vn.oks.media.Picture.Variant;
import vn.oks.media.adapter.out.imgproxy.ImgproxyRenderer;
import vn.oks.media.adapter.out.storage.S3PictureStore;
import vn.oks.media.application.ProcessPicturesJob;
import vn.oks.media.application.port.out.PictureRenderer;
import vn.oks.media.application.port.out.PictureStore;
import vn.oks.media.domain.ContentHash;
import vn.oks.platform.http.OutgoingHttp;
import vn.oks.shared.jobs.BackgroundJobHandler;
import vn.oks.testsupport.MediaContainers;

/** From the address a page has to the files a visitor loads, with the object storage and imgproxy themselves. */
@MediaStorageTest(roles = "worker")
@Import({
    FakePictureSource.class,
    ReadyListener.class,
    MediaPipelineTests.WatchedStore.class,
    MediaPipelineTests.WatchedRenderer.class
})
class MediaPipelineTests {

    private static final String BASE = "https://pictures.example/shop/";
    private static final String WIDE = "https://bizweb.dktcdn.net/100/wide.jpg";
    private static final String NARROW = "https://bizweb.dktcdn.net/100/narrow.jpg";
    private static final String THUMBNAIL = "https://bizweb.dktcdn.net/thumb/grande/100/wide.jpg";
    private static final Duration LEASE = Duration.ofMinutes(5);

    @Autowired
    private PictureLibrary library;

    @Autowired
    private BackgroundJobHandler<ProcessPicturesJob> handler;

    @Autowired
    private FakePictureSource source;

    @Autowired
    private WatchedStore store;

    @Autowired
    private WatchedRenderer renderer;

    @Autowired
    private ReadyListener listener;

    @Autowired
    private MediaTestData data;

    @Autowired
    private SettableClock clock;

    @Autowired
    private PlatformTransactionManager transactions;

    @BeforeEach
    void startOver() {
        data.clear();
        source.reset();
        store.reset();
        renderer.asked.clear();
        listener.reset();
    }

    @AfterEach
    void leaveNoJobs() {
        data.clear();
    }

    @Test
    void everyFileOfAPictureCanBeOpened() throws Exception {
        source.put(WIDE, () -> PictureFiles.read("sideways-with-position.jpg"));
        source.put(NARROW, () -> PictureFiles.read("narrow.jpg"));
        assertThat(pictures(WIDE, NARROW)).isEmpty();

        run();

        Map<String, Picture> pictures = pictures(WIDE, NARROW);
        assertThat(pictures).containsOnlyKeys(WIDE, NARROW);
        assertPicture(pictures.get(WIDE), 400, 600, 160, 320, 400);
        assertPicture(pictures.get(NARROW), 100, 60, 100);
        assertThat(listener.heard()).containsExactly(Set.of(WIDE, NARROW));
    }

    @Test
    void doingItAgainChangesNothing() throws Exception {
        source.put(WIDE, () -> PictureFiles.read("sideways-with-position.jpg"));
        pictures(WIDE);
        run();
        Map<String, Picture> before = pictures(WIDE);
        int files = store.files.size();

        for (int i = 0; i < 2; i++) {
            clock.advance(Duration.ofDays(1));
            assertThat(pictures(WIDE)).isEqualTo(before);
            run();
        }

        assertThat(data.count("sources")).isOne();
        assertThat(data.count("assets")).isOne();
        assertThat(store.files).hasSize(files);
        assertThat(source.asked()).hasSize(1);
        assertThat(listener.heard()).hasSize(1);
    }

    @Test
    void twoAddressesWithTheSameContentShareTheFiles() throws Exception {
        source.put(WIDE, () -> PictureFiles.read("narrow.jpg"));
        source.put(NARROW, () -> PictureFiles.read("narrow.jpg"));
        pictures(WIDE, NARROW);

        run();

        Map<String, Picture> pictures = pictures(WIDE, NARROW);
        assertThat(pictures).containsOnlyKeys(WIDE, NARROW);
        assertThat(pictures.get(WIDE)).isEqualTo(pictures.get(NARROW));
        assertThat(data.count("assets")).isOne();
        assertThat(renderer.asked).containsExactlyInAnyOrder("JPEG 1200", "AVIF 1280");
    }

    /** The worker is killed: it says nothing, and leaves its lease behind. */
    @Test
    void whatAWorkerLeftInTheMiddleIsFinishedLater() throws Exception {
        source.put(WIDE, () -> PictureFiles.read("sideways-with-position.jpg"));
        pictures(WIDE);
        store.afterOriginal = () -> {
            throw new Error("killed");
        };
        assertThatThrownBy(this::run).isInstanceOf(Error.class).hasMessage("killed");
        assertThat(store.files).hasSize(1);
        store.afterOriginal = () -> {};

        run();
        assertThat(pictures(WIDE)).isEmpty();

        clock.advance(LEASE);
        run();
        assertPicture(pictures(WIDE).get(WIDE), 400, 600, 160, 320, 400);
        assertThat(listener.heard()).containsExactly(Set.of(WIDE));
    }

    @Test
    void whenTheStorageIsBackThePictureIsDone() throws Exception {
        source.put(WIDE, () -> PictureFiles.read("sideways-with-position.jpg"));
        pictures(WIDE);
        store.stop();

        run();
        assertThat(pictures(WIDE)).isEmpty();
        assertThat(listener.heard()).isEmpty();

        store.start();
        clock.advance(Duration.ofMinutes(1));
        run();
        assertPicture(pictures(WIDE).get(WIDE), 400, 600, 160, 320, 400);
        assertThat(listener.heard()).containsExactly(Set.of(WIDE));
    }

    @Test
    void withoutTheOriginalTheThumbnailIsTaken() throws Exception {
        source.put(THUMBNAIL, () -> PictureFiles.read("narrow.jpg"));
        pictures(THUMBNAIL);

        run();

        assertThat(source.asked()).containsExactly(WIDE, THUMBNAIL);
        assertPicture(pictures(THUMBNAIL).get(THUMBNAIL), 100, 60, 100);
    }

    private void run() throws Exception {
        handler.handle(new ProcessPicturesJob());
    }

    private Map<String, Picture> pictures(String... urls) {
        Map<String, Picture> pictures =
                new TransactionTemplate(transactions).execute(status -> library.pictures(List.of(urls)));
        assertThat(pictures).isNotNull();
        return pictures;
    }

    private static void assertPicture(@Nullable Picture found, int width, int height, Integer... widths)
            throws Exception {
        Picture picture = Objects.requireNonNull(found);
        assertThat(List.of(picture.width(), picture.height())).containsExactly(width, height);
        assertThat(picture.variants()).extracting(Variant::width).containsExactly(widths);
        for (Variant variant : picture.variants()) {
            assertThat(new String(open(variant.url(), "image/avif"), ISO_8859_1))
                    .contains("ftypavif");
        }
        var jpeg = ImageIO.read(new ByteArrayInputStream(open(picture.fallbackUrl(), "image/jpeg")));
        assertThat(List.of(jpeg.getWidth(), jpeg.getHeight())).containsExactly(width, height);
    }

    /** As a visitor, without a key. The storage takes the place of the public address. */
    private static byte[] open(String url, String mediaType) throws IOException, InterruptedException {
        assertThat(url).startsWith(BASE);
        URI address = URI.create(MediaContainers.storage().endpoint() + "/" + MediaContainers.PICTURES + "/"
                + url.substring(BASE.length()));
        try (HttpClient client = HttpClient.newHttpClient()) {
            HttpResponse<byte[]> answer =
                    client.send(HttpRequest.newBuilder(address).build(), HttpResponse.BodyHandlers.ofByteArray());
            assertThat(answer.statusCode()).isEqualTo(200);
            assertThat(answer.headers().firstValue("Content-Type")).contains(mediaType);
            return answer.body();
        }
    }

    /** The real one, which can be out of reach for a while. */
    @Primary
    static class WatchedStore implements PictureStore, AutoCloseable {

        private static final Duration LIMIT = Duration.ofSeconds(30);

        private final S3PictureStore running =
                new S3PictureStore(MediaContainers.storage(), Duration.ofSeconds(2), LIMIT);
        private final S3PictureStore stopped = new S3PictureStore(
                new Storage("http://localhost:1", "auto", "key", "secret", "originals", "pictures"),
                Duration.ofSeconds(2),
                LIMIT);
        private final List<String> files = new CopyOnWriteArrayList<>();
        private volatile S3PictureStore current = running;
        private volatile Runnable afterOriginal = () -> {};

        void reset() {
            files.clear();
            current = running;
            afterOriginal = () -> {};
        }

        void stop() {
            current = stopped;
        }

        void start() {
            current = running;
        }

        @Override
        public boolean configured() {
            return true;
        }

        @Override
        public void storeOriginal(ContentHash hash, byte[] content, String mediaType) {
            current.storeOriginal(hash, content, mediaType);
            files.add("original " + hash);
            afterOriginal.run();
        }

        @Override
        public void publish(String path, byte[] content, String mediaType) {
            current.publish(path, content, mediaType);
            files.add(path);
        }

        @Override
        public void close() {
            running.close();
            stopped.close();
        }
    }

    @Primary
    static class WatchedRenderer implements PictureRenderer {

        private final PictureRenderer imgproxy = new ImgproxyRenderer(
                MediaContainers.imgproxy(),
                MediaContainers.ORIGINALS,
                OutgoingHttp.client(Duration.ofSeconds(2), Duration.ofSeconds(30)));
        private final List<String> asked = new CopyOnWriteArrayList<>();

        @Override
        public boolean configured() {
            return true;
        }

        @Override
        public Rendered render(ContentHash original, int maxWidth, Format format) throws IOException {
            asked.add(format + " " + maxWidth);
            return imgproxy.render(original, maxWidth, format);
        }
    }
}
