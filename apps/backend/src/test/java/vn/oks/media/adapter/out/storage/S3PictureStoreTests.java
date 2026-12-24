package vn.oks.media.adapter.out.storage;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import vn.oks.media.MediaProperties.Storage;
import vn.oks.media.application.UnavailableService;
import vn.oks.media.domain.ContentHash;
import vn.oks.platform.security.Sha256;
import vn.oks.testsupport.FakeServer;
import vn.oks.testsupport.FakeServer.Answer;
import vn.oks.testsupport.FakeServer.Request;
import vn.oks.testsupport.MediaContainers;

@ExtendWith(OutputCaptureExtension.class)
class S3PictureStoreTests {

    private static final Duration CONNECT = Duration.ofSeconds(2);
    private static final Duration LONG = Duration.ofSeconds(30);
    private static final byte[] CONTENT = "a file".getBytes(UTF_8);
    private static final ContentHash HASH = new ContentHash(Sha256.hex("S3PictureStoreTests".getBytes(UTF_8)));

    @Test
    void whatIsPublishedCanBeFetchedByAnybodyAndKeptForAYear() throws Exception {
        String path = "i/" + HASH + "/160.avif";
        try (S3PictureStore store = new S3PictureStore(MediaContainers.storage(), CONNECT, LONG)) {
            assertThat(store.configured()).isTrue();
            store.publish(path, "before".getBytes(UTF_8), "image/avif");
            store.publish(path, CONTENT, "image/avif");
        }

        HttpResponse<String> answer = fetch(MediaContainers.PICTURES + "/" + path);
        assertThat(answer.statusCode()).isEqualTo(200);
        assertThat(answer.body()).isEqualTo("a file");
        assertThat(answer.headers().firstValue("Content-Type")).contains("image/avif");
        assertThat(answer.headers().firstValue("Cache-Control")).contains("public, max-age=31536000, immutable");
    }

    @Test
    void theOriginalIsNotPublic() throws Exception {
        try (S3PictureStore store = new S3PictureStore(MediaContainers.storage(), CONNECT, LONG)) {
            store.storeOriginal(HASH, CONTENT, "image/png");
            store.storeOriginal(HASH, CONTENT, "image/png");
        }

        assertThat(fetch(MediaContainers.ORIGINALS + "/" + HASH).statusCode()).isEqualTo(403);
    }

    /**
     * R2 refuses the checksums the SDK adds by itself, and answers 403 to the signature of a body in chunks. The storage of
     * the tests takes both, so the request itself is looked at.
     */
    @Test
    void theRequestIsOneThatR2Accepts() throws IOException {
        List<Request> journal = new CopyOnWriteArrayList<>();
        try (FakeServer server = new FakeServer("storage", journal, request -> Answer.status(200));
                S3PictureStore store = new S3PictureStore(at(server.origin()), CONNECT, LONG)) {
            store.storeOriginal(HASH, CONTENT, "image/png");
        }

        assertThat(journal).singleElement().satisfies(request -> {
            assertThat(request.line()).isEqualTo("storage PUT /originals/" + HASH);
            assertThat(request.body()).isEqualTo("a file");
            assertThat(request.headers())
                    .containsEntry("content-type", "image/png")
                    .containsEntry("x-amz-content-sha256", Sha256.hex(CONTENT))
                    .doesNotContainKeys("x-amz-sdk-checksum-algorithm", "x-amz-trailer", "content-encoding");
            assertThat(request.headers().get("authorization")).contains("/auto/s3/");
        });
    }

    @Test
    void aStorageThatIsDownIsUnavailable(CapturedOutput output) throws IOException {
        FakeServer server = new FakeServer("storage", new CopyOnWriteArrayList<>(), request -> Answer.status(200));
        server.close();

        assertUnavailable(at(server.origin()), LONG, "no answer (");
        assertThat(output).doesNotContain("hidden-access", "hidden-secret");
    }

    @Test
    void aStorageThatDoesNotAnswerIsGivenUp() throws IOException {
        try (FakeServer server =
                new FakeServer("storage", new CopyOnWriteArrayList<>(), request -> Answer.status(200))) {
            server.behave(request -> server.never());
            long start = System.nanoTime();

            assertUnavailable(at(server.origin()), Duration.ofSeconds(1), "no answer (");
            // The limit is for every attempt together.
            assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofSeconds(10));
        }
    }

    /** Whatever the storage says against one file, it would say against the next. The answer may quote the key. */
    @Test
    void aRefusalIsUnavailableTooAndKeepsTheKeys(CapturedOutput output) throws IOException {
        for (int status : List.of(400, 403, 404, 500, 503)) {
            Answer refusal = new Answer(
                    status,
                    "<Error><Code>InvalidAccessKeyId</Code><Message>hidden-access</Message>"
                            + "<AWSAccessKeyId>hidden-access</AWSAccessKeyId></Error>",
                    Map.of("Content-Type", "application/xml"));
            try (FakeServer server = new FakeServer("storage", new CopyOnWriteArrayList<>(), request -> refusal)) {
                assertUnavailable(at(server.origin()), LONG, "status " + status);
            }
        }
        assertThat(output).doesNotContain("hidden-access", "hidden-secret");
    }

    private static void assertUnavailable(Storage settings, Duration timeout, String reason) {
        try (S3PictureStore store = new S3PictureStore(settings, CONNECT, timeout)) {
            assertThatThrownBy(() -> store.publish("i/x/160.avif", CONTENT, "image/avif"))
                    .isInstanceOf(UnavailableService.class)
                    .hasNoCause()
                    .hasMessageStartingWith("Object storage: " + reason)
                    .hasMessageNotContaining("hidden");
        }
    }

    private static Storage at(String endpoint) {
        return new Storage(endpoint, "auto", "hidden-access", "hidden-secret", "originals", "pictures");
    }

    private static HttpResponse<String> fetch(String path) throws IOException, InterruptedException {
        try (HttpClient client = HttpClient.newHttpClient()) {
            URI address = URI.create(MediaContainers.storage().endpoint() + "/" + path);
            return client.send(HttpRequest.newBuilder(address).build(), HttpResponse.BodyHandlers.ofString());
        }
    }
}
