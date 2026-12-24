package vn.oks.platform.http;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import java.io.IOException;
import java.net.URI;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClientException;
import vn.oks.testsupport.FakeServer;
import vn.oks.testsupport.FakeServer.Answer;
import vn.oks.testsupport.FakeServer.Request;

class OutgoingHttpTests {

    private static final Duration LONG = Duration.ofSeconds(30);
    private static final Duration SHORT = Duration.ofMillis(200);

    private final List<Request> journal = new CopyOnWriteArrayList<>();
    private FakeServer server;

    @BeforeEach
    void start() throws IOException {
        server = new FakeServer("server", journal, request -> Answer.status(204));
    }

    @AfterEach
    void stop() {
        server.close();
    }

    @Test
    void aRedirectIsAnAnswerLikeAnyOther() {
        server.behave(request -> new Answer(302, "", Map.of("Location", "/elsewhere")));

        assertThat(status("/here", LONG)).isEqualTo(302);
        assertThat(journal).extracting(Request::path).containsExactly("/here");
    }

    /** A Node server can take the offer of HTTP/2 for a WebSocket. */
    @Test
    void noUpgradeOfTheConnectionIsOffered() {
        status("/", LONG);

        assertThat(journal)
                .singleElement()
                .satisfies(request -> assertThat(request.headers()).doesNotContainKeys("upgrade", "http2-settings"));
    }

    @Test
    void anErrorStatusIsReturnedAndNotThrown() {
        server.behave(request -> Answer.of(500, "what went wrong"));

        assertThat(status("/", LONG)).isEqualTo(500);
    }

    @Test
    void aServerThatDoesNotAnswerIsGivenUpAfterTheReadTimeout() {
        server.behave(request -> server.never());

        RestClientException failure = failure("/", SHORT);

        assertThat(OutgoingHttp.reason(failure)).startsWith("no answer (").containsIgnoringCase("timeout");
    }

    /** The message of the cause may quote what was sent or what came back, and names the address. */
    @Test
    void theReasonIsTheNameOfTheCauseOnly() {
        server.close();

        RestClientException failure = failure("/with-a-secret", LONG);

        assertThat(OutgoingHttp.reason(failure)).matches("no answer \\(\\w+\\)");
        assertThat(OutgoingHttp.reason(new RestClientException("top", new IOException("sent secret"))))
                .isEqualTo("no answer (IOException)");
    }

    private int status(String path, Duration readTimeout) {
        Integer status = OutgoingHttp.client(LONG, readTimeout)
                .get()
                .uri(URI.create(server.origin() + path))
                .exchange((request, response) -> OutgoingHttp.status(response));
        return status == null ? -1 : status;
    }

    private RestClientException failure(String path, Duration readTimeout) {
        return catchThrowableOfType(RestClientException.class, () -> status(path, readTimeout));
    }
}
