package vn.oks.media.adapter.out.http;

import static java.nio.charset.StandardCharsets.ISO_8859_1;
import static java.nio.charset.StandardCharsets.US_ASCII;
import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import vn.oks.media.application.RejectedPicture;
import vn.oks.platform.http.OutgoingHttp;
import vn.oks.testsupport.FakeServer;
import vn.oks.testsupport.FakeServer.Answer;
import vn.oks.testsupport.FakeServer.Request;

@Timeout(60)
class HttpPictureSourceTests {

    private static final Duration LONG = Duration.ofSeconds(30);
    private static final Duration SHORT = Duration.ofMillis(300);
    private static final int LIMIT = 20 * 1024 * 1024;

    private final List<Request> journal = new CopyOnWriteArrayList<>();
    private final AtomicLong now = new AtomicLong();
    private FakeServer allowed;
    private FakeServer other;

    @BeforeEach
    void start() throws IOException {
        allowed = new FakeServer("allowed", journal, request -> Answer.of(200, "the picture"));
        other = new FakeServer("other", journal, request -> Answer.of(200, "a secret of the internal network"));
    }

    @AfterEach
    void stop() {
        allowed.close();
        other.close();
    }

    /** Not for WebP: the CDN of Sapo would answer with a picture it has compressed once more, in place of the original. */
    @Test
    void theFileIsFetchedAskingForTheOriginal() throws IOException {
        assertThat(source(LONG).fetch(allowed.origin() + "/a.jpg?v=1"))
                .asString()
                .isEqualTo("the picture");

        assertThat(journal).singleElement().satisfies(request -> {
            assertThat(request.line()).isEqualTo("allowed GET /a.jpg?v=1");
            assertThat(request.headers()).containsEntry("accept", "image/jpeg, image/png, image/gif, */*;q=0.1");
        });
    }

    @Test
    void aNameWithAccentsIsEncoded() throws IOException {
        source(LONG).fetch(allowed.origin() + "/động-cơ.jpg");

        assertThat(journal).extracting(Request::path).containsExactly("/%C4%91%E1%BB%99ng-c%C6%A1.jpg");
    }

    /** A browser loads all of these, so they are in the pages of the shop. */
    @ParameterizedTest
    @CsvSource(
            quoteCharacter = '"',
            value = {
                "/a b.jpg, /a%20b.jpg",
                "/a|b.jpg, /a%7Cb.jpg",
                "/a[1].jpg?b[]=1, /a%5B1%5D.jpg?b[]=1",
                "/100%.jpg, /100%25.jpg",
                "/a%2.jpg?b=%zz, /a%252.jpg?b=%25zz",
                "/a%20b%2Fc.jpg, /a%20b%2Fc.jpg",
                "/a.jpg?b=c d|e, /a.jpg?b=c%20d%7Ce",
                "/a.jpg#b c#d, /a.jpg",
                "/đ\u00a0.jpg, /%C4%91%C2%A0.jpg"
            })
    void whatAnAddressMayNotHoldIsEncoded(String path, String sent) throws IOException {
        source(LONG).fetch(" " + allowed.origin() + path + " ");
        assertThat(journal).extracting(Request::path).containsExactly(sent);

        journal.clear();
        // A header has the bytes of the letters, one character for each.
        String location = new String(path.getBytes(UTF_8), ISO_8859_1);
        allowed.behave(
                request -> request.path().equals("/1") ? redirect(302, location) : Answer.of(200, "the picture"));
        source(LONG).fetch(allowed.origin() + "/1");
        assertThat(journal).extracting(Request::path).containsExactly("/1", sent);
    }

    @Test
    void whatIsNoAddressAtAllSaysSo() {
        assertThatThrownBy(() -> source(LONG).fetch("://a.jpg"))
                .isInstanceOf(RejectedPicture.class)
                .hasMessage("The address cannot be read as one");

        allowed.behave(request -> redirect(302, "://a.jpg"));
        assertThatThrownBy(() -> source(LONG).fetch(allowed.origin() + "/"))
                .isInstanceOf(RejectedPicture.class)
                .hasMessage("The address it redirects to cannot be read as one");
    }

    @ParameterizedTest
    @CsvSource({
        "?v=2, /p/a.jpg?v=2",
        "?v=2#top, /p/a.jpg?v=2",
        "?, /p/a.jpg",
        "b.jpg?v=2, /p/b.jpg?v=2",
        "/b.jpg, /b.jpg"
    })
    void aRedirectMayChangeAPartOfTheAddress(String location, String sent) throws IOException {
        allowed.behave(request ->
                request.path().equals("/p/a.jpg?v=1") ? redirect(302, location) : Answer.of(200, "the picture"));

        source(LONG).fetch(allowed.origin() + "/p/a.jpg?v=1");

        assertThat(journal).extracting(Request::path).containsExactly("/p/a.jpg?v=1", sent);
    }

    /** As in production: https, and hosts from the settings. A request would fail with another exception. */
    @ParameterizedTest
    @ValueSource(
            strings = {
                "http://bizweb.dktcdn.net/a.jpg",
                "ftp://bizweb.dktcdn.net/a.jpg",
                "file:///etc/passwd",
                "https://127.0.0.1/",
                "https://169.254.169.254/",
                "https://[::1]/a.jpg",
                "https://localhost/a.jpg",
                "https://pictures.example/a.jpg",
                "https://dktcdn.net/a.jpg",
                "https://bizweb.dktcdn.net.evil.example/a.jpg",
                "https://bizweb.dktcdn.net./a.jpg",
                "https://user@bizweb.dktcdn.net/a.jpg",
                "https://user:password@bizweb.dktcdn.net/a.jpg",
                "https://bizweb.dktcdn.net@evil.example/a.jpg",
                "https://bizweb.dktcdn.net:8443/a.jpg",
                "https://bizweb.dktcdn.net:80/a.jpg",
                "//bizweb.dktcdn.net/a.jpg",
                "/a.jpg",
                "https:bizweb.dktcdn.net/a.jpg",
                "https://bizweb.dktcdn.net\\@evil.example/a.jpg",
                "https://bizweb .dktcdn.net/a.jpg",
                "https://bizweb.dktcdn.net /a.jpg",
                "https://bizweb.dktcdn.net|/a.jpg",
                "https://bizweb.dktcdn.net|.evil.example/a.jpg",
                "https://bizweb.dktcdn.net%/a.jpg",
                "https://bizweb.dktcdn.net%2f.evil.example/a.jpg",
                "https://%62izweb.dktcdn.net/a.jpg",
                "https://bizweb.dktcdn.net^@evil.example/a.jpg",
                "https://bizweb.dktcdn.net\u3002evil.example/a.jpg",
                "https://bizweb\u3002dktcdn.net/a.jpg",
                "https://bizweb.dktcdn.net\t/a.jpg",
                "https:// bizweb.dktcdn.net/a.jpg",
                "ht tps://bizweb.dktcdn.net/a.jpg",
                "https://",
                ""
            })
    void anAddressThatIsNotAllowedIsRejected(String address) {
        HttpPictureSource source = new HttpPictureSource(List.of("bizweb.dktcdn.net"), SHORT, SHORT);

        assertThatThrownBy(() -> source.fetch(address))
                .isInstanceOf(RejectedPicture.class)
                .hasMessageStartingWith("The address")
                .hasMessageNotContaining("password");
    }

    @ParameterizedTest
    @ValueSource(strings = {"https://BizWeb.dktcdn.net:443/a.jpg", "https://bizweb.dktcdn.net/a.jpg"})
    void anAllowedAddressIsAsked(String address) {
        // No time to connect: enough to see that it tried.
        HttpPictureSource source =
                new HttpPictureSource(List.of("bizweb.dktcdn.net"), Duration.ofNanos(1), Duration.ofMillis(1));

        assertThatThrownBy(() -> source.fetch(address)).isInstanceOf(IOException.class);
    }

    @Test
    void nothingIsSentToAnAddressThatIsNotAllowed() {
        for (String address : List.of(
                other.origin() + "/a.jpg",
                allowed.origin().replace("localhost", "127.0.0.1") + "/a.jpg",
                allowed.origin().replace("//", "//user@") + "/a.jpg",
                allowed.origin() + " /a.jpg",
                allowed.origin() + "|/a.jpg",
                allowed.origin() + "%/a.jpg",
                allowed.origin().replace("localhost", "local%68ost") + "/a.jpg",
                allowed.origin().replace("localhost", "localhost |%") + "/a.jpg")) {
            assertThatThrownBy(() -> source(LONG).fetch(address)).isInstanceOf(RejectedPicture.class);
        }
        assertThat(journal).isEmpty();
    }

    @Test
    void withoutAHostNothingCanBeFetched() {
        assertThat(new HttpPictureSource(List.of(), SHORT, SHORT).configured()).isFalse();
        assertThat(source(SHORT).configured()).isTrue();
    }

    @ParameterizedTest
    @ValueSource(ints = {301, 302, 303, 307, 308})
    void aRedirectToAnAllowedAddressIsFollowed(int status) throws IOException {
        allowed.behave(request -> switch (request.path()) {
            case "/1" -> redirect(status, "/2");
            case "/2" -> redirect(status, allowed.origin() + "/3");
            case "/3" -> redirect(status, "4");
            default -> Answer.of(200, "the picture");
        });

        assertThat(source(LONG).fetch(allowed.origin() + "/1")).asString().isEqualTo("the picture");
        assertThat(journal).extracting(Request::path).containsExactly("/1", "/2", "/3", "/4");
    }

    @Test
    void aFourthRedirectIsNotFollowed() {
        allowed.behave(request -> redirect(302, request.path() + "x"));

        assertThatThrownBy(() -> source(LONG).fetch(allowed.origin() + "/"))
                .isInstanceOf(RejectedPicture.class)
                .hasMessageContaining("redirect");
        assertThat(journal).extracting(Request::path).containsExactly("/", "/x", "/xx", "/xxx");
    }

    @Test
    void aRedirectElsewhereIsRejectedAndNotFollowed() {
        for (String target : List.of(
                other.origin() + "/internal",
                other.origin().replace("http:", "") + "/internal",
                "https://169.254.169.254/",
                "file:///etc/passwd",
                allowed.origin().replace("//", "//user@") + "/a.jpg",
                allowed.origin() + " /a.jpg",
                allowed.origin() + "|/a.jpg",
                allowed.origin() + "%/a.jpg",
                "//localhost |%/a.jpg",
                "http://not an address/")) {
            allowed.behave(request -> redirect(302, target));

            assertThatThrownBy(() -> source(LONG).fetch(allowed.origin() + "/a.jpg"))
                    .as(target)
                    .isInstanceOf(RejectedPicture.class)
                    .hasMessageContaining("redirect");
        }
        assertThat(journal).extracting(Request::server).containsOnly("allowed");
    }

    @Test
    void aRedirectWithoutATargetMayPass() {
        allowed.behave(request -> Answer.status(302));

        assertThatThrownBy(() -> source(LONG).fetch(allowed.origin() + "/")).isInstanceOf(IOException.class);
    }

    @ParameterizedTest
    @ValueSource(ints = {404, 410})
    void aPictureThatIsNotThereIsRejected(int status) {
        allowed.behave(request -> Answer.of(status, "gone"));

        assertThatThrownBy(() -> source(LONG).fetch(allowed.origin() + "/"))
                .isInstanceOf(RejectedPicture.class)
                .hasMessageContaining(String.valueOf(status));
    }

    /** Also 403: a CDN answers that to somebody who asks too often. */
    @ParameterizedTest
    @ValueSource(ints = {204, 403, 408, 429, 500, 503})
    void anyOtherAnswerMayPass(int status) {
        allowed.behave(request -> Answer.status(status));

        assertThatThrownBy(() -> source(LONG).fetch(allowed.origin() + "/"))
                .isInstanceOf(IOException.class)
                .hasMessage("status " + status);
    }

    @Test
    void noAnswerMayPass() {
        allowed.behave(request -> allowed.never());
        assertThatThrownBy(() -> source(SHORT).fetch(allowed.origin() + "/"))
                .isInstanceOf(IOException.class)
                .hasMessageStartingWith("no answer (")
                .hasNoCause();

        String address = allowed.origin() + "/";
        allowed.close();
        assertThatThrownBy(() -> source(LONG).fetch(address))
                .isInstanceOf(IOException.class)
                .hasMessageStartingWith("no answer (");
    }

    @Test
    void noRedirectIsFollowedOnceTheTimeIsOver() {
        allowed.behave(request -> {
            now.addAndGet(LONG.toNanos());
            return redirect(302, request.path() + "x");
        });

        assertThatThrownBy(() -> sourceWithClock(allowed.origin()).fetch(allowed.origin() + "/"))
                .isInstanceOf(IOException.class);
        assertThat(journal).extracting(Request::path).containsExactly("/");
    }

    /**
     * The limit is for the whole call: what a redirect has used up is not there for the next answer. Here it uses up all but
     * half a second, by a clock of the test; whoever gave the next answer the whole limit would wait for 30 seconds.
     */
    @Test
    void aSlowRedirectAndItsTargetShareTheLimit() {
        allowed.behave(request -> {
            if (request.path().equals("/1")) {
                now.addAndGet(LONG.minusMillis(500).toNanos());
                return redirect(302, "/2");
            }
            return allowed.never();
        });
        long start = System.nanoTime();

        assertThatThrownBy(() -> sourceWithClock(allowed.origin()).fetch(allowed.origin() + "/1"))
                .isInstanceOf(IOException.class);
        assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofSeconds(15));
    }

    @Test
    void aSlowRedirectAndASlowFileShareTheLimit() throws IOException {
        try (RawServer server = new RawServer(HttpPictureSourceTests::dribble)) {
            allowed.behave(request -> {
                now.addAndGet(LONG.minusMillis(500).toNanos());
                return redirect(302, server.origin());
            });

            assertThatThrownBy(() ->
                            sourceWithClock(allowed.origin(), server.origin()).fetch(allowed.origin()))
                    .isInstanceOf(IOException.class);
            assertThat(server.elapsed()).isLessThan(Duration.ofSeconds(15));
        }
    }

    /** The exceptions of the client are not the ones it declares here, and quote what the server has sent. */
    @ParameterizedTest
    @ValueSource(
            strings = {
                "Content-Length: remote-text",
                "Content-Length: remote-text\r\nTransfer-Encoding: chunked",
                "Content-Length: 99999999999999999999999999",
                "Content-Length: -5",
                "Transfer-Encoding: chunked\r\nContent-Length: 99999999999999999999999999"
            })
    void aMalformedAnswerMayPass(String header) throws IOException {
        try (RawServer server = new RawServer(out -> out.write(head(header)))) {
            assertThatThrownBy(() -> server.source(LONG).fetch(server.origin()))
                    .isInstanceOf(IOException.class)
                    .hasMessageMatching("no answer \\(\\w+\\)")
                    .hasNoCause();
        }
    }

    @Test
    void aFileOfTheLimitIsAcceptedByteForByte() throws IOException {
        byte[] file = new byte[LIMIT];
        file[0] = (byte) 0xff;
        file[LIMIT - 1] = (byte) 0xd9;
        try (RawServer server = new RawServer(out -> {
            out.write(head("Content-Length: " + LIMIT));
            out.write(file);
        })) {
            assertThat(server.source(LONG).fetch(server.origin())).isEqualTo(file);
        }
    }

    /** Nothing follows the headers here: whoever waited for the body would end with a timeout. */
    @Test
    void aFileThatSaysItIsTooLargeIsRejectedAtOnce() throws IOException {
        try (RawServer server = new RawServer(out -> {
            out.write(head("Content-Length: " + (LIMIT + 1)));
            out.flush();
            Thread.sleep(LONG);
        })) {
            assertThatThrownBy(() -> server.source(LONG).fetch(server.origin()))
                    .isInstanceOf(RejectedPicture.class)
                    .hasMessageContaining("20 MB");
            assertThat(server.elapsed()).isLessThan(Duration.ofSeconds(10));
        }
    }

    @Test
    void aFileWithoutAnEndIsLeftAtTheLimit() throws IOException {
        AtomicLong sent = new AtomicLong();
        try (RawServer server = new RawServer(out -> {
            out.write(head("Connection: close"));
            byte[] part = new byte[64 * 1024];
            while (true) {
                out.write(part);
                sent.addAndGet(part.length);
            }
        })) {
            assertThatThrownBy(() -> server.source(LONG).fetch(server.origin()))
                    .isInstanceOf(RejectedPicture.class)
                    .hasMessageContaining("20 MB");
            assertThat(server.elapsed()).isLessThan(Duration.ofSeconds(10));
            // What is on its way in the buffers of both sides comes on top.
            assertThat(sent.get()).isLessThan(2L * LIMIT);
        }
    }

    /** Half a picture must not pass for a whole one. */
    @Test
    void aFileThatBreaksOffMayPass() throws IOException {
        try (RawServer server = new RawServer(out -> {
            out.write(head("Content-Length: 100"));
            out.write(new byte[50]);
        })) {
            assertThatThrownBy(() -> server.source(LONG).fetch(server.origin())).isInstanceOf(IOException.class);
        }
    }

    @Test
    void aFileThatComesTooSlowlyMayPass() throws IOException {
        try (RawServer server = new RawServer(HttpPictureSourceTests::dribble)) {
            assertThatThrownBy(() -> server.source(SHORT).fetch(server.origin()))
                    .isInstanceOf(IOException.class);
            assertThat(server.elapsed()).isLessThan(Duration.ofSeconds(10));
        }
    }

    private HttpPictureSource source(Duration timeout) {
        return sourceFrom(Set.of(allowed.origin()), timeout);
    }

    private static HttpPictureSource sourceFrom(Set<String> origins, Duration timeout) {
        return new HttpPictureSource(OutgoingHttp.connections(LONG), origins, timeout, System::nanoTime);
    }

    /** With a limit of 30 seconds by a clock that only this test moves. */
    private HttpPictureSource sourceWithClock(String... origins) {
        return new HttpPictureSource(OutgoingHttp.connections(LONG), Set.of(origins), LONG, now::get);
    }

    private static Answer redirect(int status, String target) {
        return new Answer(status, "", Map.of("Location", target));
    }

    /** One byte after the other, without an end. */
    private static void dribble(OutputStream out) throws IOException, InterruptedException {
        out.write(head("Connection: close"));
        while (true) {
            out.write(1);
            out.flush();
            Thread.sleep(20);
        }
    }

    private static byte[] head(String header) {
        return ("HTTP/1.1 200 OK\r\n" + header + "\r\n\r\n").getBytes(US_ASCII);
    }

    /** Sends what a real HTTP server would not. Answers one request. */
    private static final class RawServer implements AutoCloseable {

        @FunctionalInterface
        interface Behaviour {
            void answer(OutputStream out) throws IOException, InterruptedException;
        }

        private final ServerSocket socket = new ServerSocket(0, 1, InetAddress.getLoopbackAddress());
        private final Thread thread;
        private final long start = System.nanoTime();

        RawServer(Behaviour behaviour) throws IOException {
            thread = Thread.ofVirtual().start(() -> {
                try (Socket connection = socket.accept()) {
                    byte[] request = new byte[8192];
                    if (connection.getInputStream().read(request) > 0) {
                        behaviour.answer(connection.getOutputStream());
                    }
                } catch (IOException e) {
                    // The client has hung up, as it should.
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            });
        }

        String origin() {
            return "http://localhost:" + socket.getLocalPort();
        }

        HttpPictureSource source(Duration timeout) {
            return sourceFrom(Set.of(origin()), timeout);
        }

        Duration elapsed() {
            return Duration.ofNanos(System.nanoTime() - start);
        }

        @Override
        public void close() throws IOException {
            thread.interrupt();
            socket.close();
        }
    }
}
