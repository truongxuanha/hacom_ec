package vn.oks;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.jayway.jsonpath.JsonPath;
import java.io.IOException;
import java.net.CookieManager;
import java.net.ServerSocket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.sql.SQLException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;
import org.testcontainers.containers.GenericContainer;
import vn.oks.testsupport.FreshDatabase;
import vn.oks.testsupport.TestContainers;
import vn.oks.testsupport.TestLogging;
import vn.oks.testsupport.WithoutTestClasses;

/**
 * An instance that is started while Valkey is not there: after an out-of-memory exit, a deploy, or a host that comes up
 * with the application before it. Valkey holds sessions and counters, no domain data, so its outage is to cost the admin
 * paths only; an instance that cannot start at all would take the public pages down with it for as long as it lasts.
 * <p>
 * The application is started as a deployment starts it (profile {@code prod}, one role), against a Valkey address on
 * which nothing listens, and is asked over HTTP.
 */
class ValkeyDownAtStartupTests {

    private static final Duration PATIENCE = Duration.ofSeconds(15);

    private FreshDatabase database;

    @BeforeEach
    void createDatabase() throws SQLException {
        database = FreshDatabase.create();
    }

    /** Starting a context applies the logging configuration of the whole JVM (the {@code prod} profile asks for JSON). */
    @AfterAll
    static void releaseLoggingConfiguration() {
        TestLogging.reset();
    }

    @Test
    void theApiStartsAndAnswersWhatDoesNotNeedValkeyWhileSigningInIsRefusedAsUnavailable() throws Exception {
        try (ConfigurableApplicationContext context = start("api", unusedPort())) {
            HttpClient client = HttpClient.newBuilder()
                    .cookieHandler(new CookieManager())
                    .connectTimeout(PATIENCE)
                    .build();
            String api = "http://localhost:" + context.getEnvironment().getProperty("local.server.port");
            String management = "http://localhost:" + context.getEnvironment().getProperty("local.management.port");

            // The restart policy asks this one: it must not depend on anything outside the process.
            assertThat(send(client, get(management + "/actuator/health/liveness"))
                            .statusCode())
                    .isEqualTo(200);
            // The readiness probe has Valkey in it, on purpose (runbook, section 5): it is the one that says it is
            // down.
            assertThat(send(client, get(management + "/actuator/health/readiness"))
                            .statusCode())
                    .isEqualTo(503);

            // A public read.
            HttpResponse<String> csrf = send(client, get(api + "/api/v1/auth/csrf"));
            assertThat(csrf.statusCode()).isEqualTo(200);

            // Whoever has no session has nothing to look up.
            assertThat(send(client, get(api + "/api/v1/auth/me")).statusCode()).isEqualTo(401);

            // Signing in needs the counters and the session store: refused as unavailable, not as a fault.
            assertThat(send(client, signIn(client, api)).statusCode()).isEqualTo(503);
        }
    }

    @Test
    void theWorkerStartsAndStaysAlive() throws Exception {
        try (ConfigurableApplicationContext context = start("worker", unusedPort())) {
            HttpClient client = HttpClient.newBuilder().connectTimeout(PATIENCE).build();
            String management = "http://localhost:" + context.getEnvironment().getProperty("local.management.port");

            assertThat(send(client, get(management + "/actuator/health/liveness"))
                            .statusCode())
                    .isEqualTo(200);
        }
    }

    /**
     * What started without Valkey does not stay without it: when it comes up, the subscription to the expiry of sessions
     * is made, and the server has it.
     */
    @Test
    void theSessionListenerSubscribesAsSoonAsValkeyAnswers() throws Exception {
        int port = unusedPort();
        GenericContainer<?> valkey = TestContainers.newValkey();
        // The address the application was given, on the host.
        valkey.setPortBindings(List.of(port + ":6379"));
        try {
            try (ConfigurableApplicationContext context = start("api", port)) {
                RedisMessageListenerContainer sessions = context.getBean(
                        "springSessionRedisMessageListenerContainer", RedisMessageListenerContainer.class);
                assertThat(sessions.isListening()).isFalse();

                valkey.start();

                await().atMost(Duration.ofSeconds(30)).until(sessions::isListening);
                // The server has the subscription (a pattern, as the events of keys are subscribed to by pattern).
                await().atMost(Duration.ofSeconds(30))
                        .untilAsserted(
                                () -> assertThat(subscribedPatterns(valkey)).isPositive());
                // And the rest came back with it: the sign-in is answered by the use case again.
                HttpClient client = HttpClient.newBuilder()
                        .cookieHandler(new CookieManager())
                        .connectTimeout(PATIENCE)
                        .build();
                String api = "http://localhost:" + context.getEnvironment().getProperty("local.server.port");
                await().atMost(Duration.ofSeconds(30))
                        .untilAsserted(() -> assertThat(
                                        send(client, signIn(client, api)).statusCode())
                                .isEqualTo(401));
            }
        } finally {
            valkey.stop();
        }
    }

    private static HttpRequest signIn(HttpClient client, String api) throws Exception {
        HttpResponse<String> csrf = send(client, get(api + "/api/v1/auth/csrf"));
        return HttpRequest.newBuilder(URI.create(api + "/api/v1/auth/login"))
                .header("Content-Type", "application/json")
                .header(
                        JsonPath.<String>read(csrf.body(), "$.headerName"),
                        JsonPath.<String>read(csrf.body(), "$.token"))
                .POST(HttpRequest.BodyPublishers.ofString(
                        "{\"email\":\"nobody@oks.vn\",\"password\":\"correct horse battery\"}"))
                .timeout(PATIENCE)
                .build();
    }

    private static long subscribedPatterns(GenericContainer<?> valkey) throws Exception {
        return Long.parseLong(valkey.execInContainer("valkey-cli", "PUBSUB", "NUMPAT")
                .getStdout()
                .trim());
    }

    private static HttpRequest get(String url) {
        return HttpRequest.newBuilder(URI.create(url)).timeout(PATIENCE).GET().build();
    }

    private static HttpResponse<String> send(HttpClient client, HttpRequest request) throws Exception {
        return client.send(request, HttpResponse.BodyHandlers.ofString());
    }

    /** The role, as a deployment runs it (profile {@code prod}), with a Valkey address that nothing listens on. */
    private ConfigurableApplicationContext start(String role, int valkeyPort) {
        Map<String, String> settings = new LinkedHashMap<>();
        settings.put("spring.datasource.url", database.jdbcUrl());
        settings.put("spring.datasource.username", "oks_app");
        settings.put("spring.datasource.password", "oks_app");
        settings.put("spring.flyway.user", "oks_migrator");
        settings.put("spring.flyway.password", "oks_migrator");
        // Tests apply the schema themselves; production api/worker only validate.
        settings.put("oks.platform.flyway.mode", "migrate");
        settings.put("spring.data.redis.url", "redis://localhost:" + valkeyPort);
        // The limiter as it is in production: the group of the sign-in refuses when the counters cannot be reached.
        settings.put("oks.platform.rate-limit.enabled", "true");
        // The prod profile asks for the collector; its export is switched off for every test.
        settings.put("OTEL_TRACES_URL", "http://127.0.0.1:1/v1/traces");
        settings.put("OTEL_METRICS_URL", "http://127.0.0.1:1/v1/metrics");
        settings.put("jobrunr.dashboard.username", "test");
        settings.put("jobrunr.dashboard.password", "test");
        // The prod worker asks for a storefront; nothing is refreshed here.
        settings.put("OKS_STOREFRONT_ORIGINS", "http://localhost:1");
        settings.put("OKS_REVALIDATE_KEY", "a-key-of-32-characters-for-tests");
        settings.put("OKS_MEDIA_PUBLIC_BASE_URL", "https://pictures.example");
        settings.put("OKS_MEDIA_STORAGE_ENDPOINT", "http://localhost:1");
        settings.put("OKS_MEDIA_STORAGE_ACCESS_KEY", "access-key");
        settings.put("OKS_MEDIA_STORAGE_SECRET_KEY", "secret-key");
        settings.put("OKS_MEDIA_STORAGE_ORIGINALS_BUCKET", "originals");
        settings.put("OKS_MEDIA_STORAGE_PICTURES_BUCKET", "pictures");
        settings.put("OKS_MEDIA_IMGPROXY_URL", "http://localhost:1");
        settings.put("OKS_MEDIA_IMGPROXY_SECRET", "a-secret-of-32-characters-for-imgproxy");
        settings.put("server.port", "0");
        settings.put("management.server.port", "0");
        List<String> args = new ArrayList<>();
        settings.forEach((name, value) -> args.add("--" + name + "=" + value));
        return new SpringApplicationBuilder(OksApplication.class)
                .profiles("prod", role)
                .initializers(context ->
                        context.getBeanFactory().registerSingleton("withoutTestClasses", new WithoutTestClasses()))
                .run(args.toArray(String[]::new));
    }

    /** A port that was free a moment ago: connecting to it is refused at once. */
    private static int unusedPort() throws IOException {
        try (ServerSocket socket = new ServerSocket(0)) {
            return socket.getLocalPort();
        }
    }
}
