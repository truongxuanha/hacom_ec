package vn.oks.platform.web;

import static java.nio.charset.StandardCharsets.US_ASCII;
import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.boot.test.context.SpringBootTest.WebEnvironment.RANDOM_PORT;

import java.io.IOException;
import java.net.Socket;
import java.net.URI;
import java.util.Objects;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalManagementPort;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import vn.oks.TestcontainersConfiguration;

/**
 * Errors that never reach Spring MVC: raised by a filter, by the request firewall or by the servlet container. Only a
 * real server handles the last two ways.
 */
@SpringBootTest(webEnvironment = RANDOM_PORT)
@ActiveProfiles({"api", "fixtures"})
@Import(TestcontainersConfiguration.class)
class ContainerErrorTests {

    @LocalServerPort
    private int port;

    @LocalManagementPort
    private int managementPort;

    @Autowired
    private JsonMapper json;

    @Test
    void sendErrorFromAFilterIsAProblemWithoutTheMessage() {
        ResponseEntity<String> response = send(HttpMethod.GET, "/api/v1/_fixtures/filter/send-error");

        JsonNode problem = problem(response, 429, "platform.rate-limited");
        assertThat(problem.path("detail").stringValue()).isEqualTo("Too many requests");
        assertThat(problem.path("instance").stringValue()).isEqualTo("/api/v1/_fixtures/filter/send-error");
        assertThat(response.getBody()).doesNotContain("secret");
        // Headers the filter set stay: a client needs Retry-After.
        assertThat(response.getHeaders().getFirst(HttpHeaders.RETRY_AFTER)).isEqualTo("30");
    }

    @Test
    void exceptionFromAFilterIsAnInternalErrorWithoutInternals() {
        ResponseEntity<String> response = send(HttpMethod.GET, "/api/v1/_fixtures/filter/throw");

        JsonNode problem = problem(response, 500, "platform.internal-error");
        assertThat(problem.path("detail").stringValue()).isEqualTo("An unexpected error occurred.");
        assertThat(response.getBody()).doesNotContain("secret", "java.", "Exception", "vn.oks");
    }

    /** What the firewall refuses before any filter of ours runs. */
    @ParameterizedTest
    @CsvSource({
        "GET, /api/v1/_fixtures/public-versioned;jsessionid=1",
        "GET, /api/v1//_fixtures/public-versioned",
        "GET, /api/v1/_fixtures/%25",
        "GET, /api/v1/admin;x/_fixtures/versioned/1",
        "PROPFIND, /api/v1/_fixtures/public-versioned"
    })
    void firewallRejectionIsAProblem(String method, String path) {
        ResponseEntity<String> response = send(HttpMethod.valueOf(method), path);

        problem(response, 400, "platform.malformed-request");
        assertThat(response.getBody()).doesNotContain("firewall", "StrictHttpFirewall", "jsessionid=1\"");
    }

    /**
     * What Tomcat cannot even turn into a request never enters the application: an encoded slash or NUL in the path, a
     * broken request line, headers that are too large. Sent over a raw socket, as no client library would send them.
     */
    @ParameterizedTest
    @ValueSource(strings = {"/api/v1/a%2Fb", "/api/v1/%00", "/api/v1/%zz", "/api/v1/a b", "too-large-header"})
    void connectorRejectionIsAProblem(String target) throws IOException {
        String request = target.equals("too-large-header")
                ? "GET /api/v1/x HTTP/1.1\r\nX-Large: " + "a".repeat(20_000)
                : "GET " + target + " HTTP/1.1";

        String response = sendRaw(port, request);

        assertThat(response)
                .startsWith("HTTP/1.1 400")
                .containsIgnoringCase("\r\nContent-Type: application/problem+json")
                .containsIgnoringCase("\r\nCache-Control: no-store\r\n")
                .doesNotContain("<html", "Tomcat", "Exception");
        JsonNode problem = json.readTree(response.substring(response.indexOf("\r\n\r\n") + 4));
        assertThat(problem.path("code").stringValue()).isEqualTo("platform.malformed-request");
        assertThat(problem.path("status").intValue()).isEqualTo(400);
    }

    @Test
    void errorPathAskedForDirectlyIsNotFound() {
        problem(send(HttpMethod.GET, "/error"), 404, "platform.not-found");
    }

    @Test
    void errorsAreProblemsWhateverTheClientAccepts() {
        ResponseEntity<String> response = client().get()
                .uri("/api/v1/_fixtures/filter/send-error")
                .accept(MediaType.TEXT_HTML)
                .exchange((sent, received) -> ResponseEntity.status(received.getStatusCode())
                        .headers(received.getHeaders())
                        .body(received.bodyTo(String.class)));

        problem(response, 429, "platform.rate-limited");
    }

    /**
     * The management port is a second web server with a context of its own, which does not take the error handling of
     * the first one by itself.
     */
    @ParameterizedTest
    @CsvSource({
        // Refused like every path that no rule allows, not "not found".
        "GET, /actuator/nothing, 403, platform.forbidden",
        "GET, /actuator//health, 400, platform.malformed-request",
        "PROPFIND, /actuator/health, 400, platform.malformed-request"
    })
    void managementPortErrorIsAProblem(String method, String path, int status, String code) {
        ResponseEntity<String> response = send(managementPort, HttpMethod.valueOf(method), path);

        problem(response, status, code);
    }

    @ParameterizedTest
    @ValueSource(strings = {"/actuator%2Fhealth", "/actuator/%zz"})
    void managementPortConnectorRejectionIsAProblem(String target) throws IOException {
        String response = sendRaw(managementPort, "GET " + target + " HTTP/1.1");

        assertThat(response)
                .startsWith("HTTP/1.1 400")
                .containsIgnoringCase("\r\nContent-Type: application/problem+json")
                .doesNotContain("<html", "Tomcat", "Exception");
    }

    private JsonNode problem(ResponseEntity<String> response, int status, String code) {
        assertThat(response.getStatusCode().value()).isEqualTo(status);
        assertThat(response.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_PROBLEM_JSON);
        assertThat(response.getHeaders().get(HttpHeaders.CACHE_CONTROL)).containsExactly("no-store");
        JsonNode problem = json.readTree(Objects.requireNonNull(response.getBody()));
        assertThat(problem.path("code").stringValue()).isEqualTo(code);
        assertThat(problem.path("type").stringValue()).isEqualTo("urn:oks:error:" + code);
        assertThat(problem.path("status").intValue()).isEqualTo(status);
        return problem;
    }

    private String sendRaw(int port, String request) throws IOException {
        try (Socket socket = new Socket("localhost", port)) {
            socket.getOutputStream()
                    .write((request + "\r\nHost: localhost\r\nConnection: close\r\n\r\n").getBytes(US_ASCII));
            return new String(socket.getInputStream().readAllBytes(), UTF_8);
        }
    }

    private ResponseEntity<String> send(HttpMethod method, String path) {
        return send(port, method, path);
    }

    private ResponseEntity<String> send(int port, HttpMethod method, String path) {
        // A URI, so the client sends the path exactly as written.
        return client().method(method)
                .uri(URI.create("http://localhost:" + port + path))
                .exchange((sent, response) -> ResponseEntity.status(response.getStatusCode())
                        .headers(response.getHeaders())
                        .body(response.bodyTo(String.class)));
    }

    private RestClient client() {
        return RestClient.create("http://localhost:" + port);
    }
}
