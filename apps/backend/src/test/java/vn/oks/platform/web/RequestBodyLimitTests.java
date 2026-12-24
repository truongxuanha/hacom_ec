package vn.oks.platform.web;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.boot.test.context.SpringBootTest.WebEnvironment.RANDOM_PORT;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.Socket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublisher;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import vn.oks.TestcontainersConfiguration;

/** On a real server: MockMvc knows no body whose size is not told. */
@SpringBootTest(webEnvironment = RANDOM_PORT)
@ActiveProfiles({"api", "fixtures"})
@Import(TestcontainersConfiguration.class)
class RequestBodyLimitTests {

    private static final String BODY_LENGTH = "/api/v1/_fixtures/body-length";
    private static final int LIMIT = 2 * 1024 * 1024;

    @LocalServerPort
    private int port;

    @Autowired
    private JsonMapper json;

    @Test
    void aBodyOfTheGreatestSizeIsRead() throws Exception {
        for (BodyPublisher body : new BodyPublisher[] {sized(LIMIT), unsized(LIMIT)}) {
            HttpResponse<String> response = post(body);

            assertThat(response.statusCode()).isEqualTo(200);
            assertThat(response.body()).isEqualTo(Integer.toString(LIMIT - "{\"text\":\"\"}".length()));
        }
    }

    @Test
    void aLargerBodyIsRefused() throws Exception {
        expectTooLarge(post(sized(LIMIT + 1)));
    }

    /** Chunked: that it is too large only shows while it is read. */
    @Test
    void aLargerBodyThatDoesNotSayItsSizeIsRefused() throws Exception {
        expectTooLarge(post(unsized(LIMIT + 1)));
    }

    /** The answer comes although not one byte of the body has been sent. */
    @Test
    void aBodyThatSaysItIsTooLargeIsNotWaitedFor() throws IOException {
        try (Socket socket = new Socket("localhost", port)) {
            socket.setSoTimeout(5000);
            socket.getOutputStream()
                    .write(("POST " + BODY_LENGTH + " HTTP/1.1\r\nHost: localhost\r\nContent-Type: application/json\r\n"
                                    + "Content-Length: 999999999999\r\n\r\n")
                            .getBytes(UTF_8));

            byte[] start = socket.getInputStream().readNBytes("HTTP/1.1 413".length());

            assertThat(new String(start, UTF_8)).isEqualTo("HTTP/1.1 413");
        }
    }

    private void expectTooLarge(HttpResponse<String> response) {
        assertThat(response.statusCode()).isEqualTo(413);
        assertThat(response.headers().firstValue("Content-Type")).contains("application/problem+json");
        assertThat(response.headers().firstValue("Cache-Control")).contains("no-store");
        JsonNode problem = json.readTree(response.body());
        assertThat(problem.path("code").stringValue()).isEqualTo("platform.content-too-large");
        assertThat(problem.path("instance").stringValue()).isEqualTo(BODY_LENGTH);
    }

    private HttpResponse<String> post(BodyPublisher body) throws Exception {
        try (HttpClient client =
                HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build()) {
            return client.send(
                    HttpRequest.newBuilder(URI.create("http://localhost:" + port + BODY_LENGTH))
                            .header("Content-Type", "application/json")
                            .POST(body)
                            .build(),
                    BodyHandlers.ofString());
        }
    }

    private static BodyPublisher sized(int size) {
        return BodyPublishers.ofByteArray(bodyOf(size));
    }

    private static BodyPublisher unsized(int size) {
        return BodyPublishers.ofInputStream(() -> new ByteArrayInputStream(bodyOf(size)));
    }

    /** Correct to the last byte, so that nothing but its size can be wrong with it. */
    private static byte[] bodyOf(int size) {
        String frame = "{\"text\":\"%s\"}";
        return frame.formatted("a".repeat(size - frame.length() + 2)).getBytes(UTF_8);
    }
}
