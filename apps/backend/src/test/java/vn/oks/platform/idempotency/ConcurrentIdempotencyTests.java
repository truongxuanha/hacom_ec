package vn.oks.platform.idempotency;

import static java.util.concurrent.TimeUnit.SECONDS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.boot.test.context.SpringBootTest.WebEnvironment.RANDOM_PORT;

import com.jayway.jsonpath.JsonPath;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.jooq.DSLContext;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.web.client.RestClient;
import vn.oks.TestcontainersConfiguration;
import vn.oks.fixtures.IdempotentEchoFixtureController.Gate;
import vn.oks.shared.error.DomainException;
import vn.oks.shared.error.PlatformErrorCode;
import vn.oks.testsupport.FixtureTables;

/**
 * Duplicates that arrive while the first request is still being processed, the double click on a submit button. A real
 * server and database: what makes the duplicate wait is the lock on the unique index.
 */
// A shorter statement timeout than the api role's 5s, so that a duplicate can be seen giving up without a long test.
@SpringBootTest(
        webEnvironment = RANDOM_PORT,
        properties = {
            "fixtures.echo.delay=500ms",
            "spring.datasource.hikari.data-source-properties.options=-c statement_timeout=2s"
        })
@ActiveProfiles({"api", "fixtures"})
@Import(TestcontainersConfiguration.class)
class ConcurrentIdempotencyTests {

    private static final String ECHO = "/api/v1/_fixtures/idempotent-echo";
    private static final String BODY = "{\"name\":\"a\"}";

    private record Reply(
            int status,
            String body,
            @Nullable String replayed,
            @Nullable String retryAfter) {
        String id() {
            return JsonPath.read(body, "$.id");
        }
    }

    @LocalServerPort
    private int port;

    @Autowired
    private DSLContext dsl;

    @Autowired
    private Gate gate;

    private final String key = UUID.randomUUID().toString();
    private final CountDownLatch entered = new CountDownLatch(1);
    private final CountDownLatch release = new CountDownLatch(1);
    private final ExecutorService clients = Executors.newVirtualThreadPerTaskExecutor();

    @BeforeEach
    void emptyTables() {
        FixtureTables.execAsMigrator(
                "create table if not exists platform.idempotency_probe(id uuid primary key, name text)");
        FixtureTables.execAsMigrator("truncate platform.idempotency_probe, platform.idempotency_keys");
        gate.reset();
    }

    @AfterEach
    void letEveryRequestFinish() {
        release.countDown();
        clients.close();
    }

    @Test
    void concurrentDuplicatesCreateOneRecord() throws Exception {
        List<Reply> replies = sendAtOnce(2);

        assertThat(replies).extracting(Reply::status).containsExactly(201, 201);
        assertThat(replies.get(0).id()).isEqualTo(replies.get(1).id());
        assertThat(replies).extracting(Reply::replayed).containsExactlyInAnyOrder(null, "true");
        assertThat(probeCount()).isOne();
        assertThat(gate.executions()).isOne();
    }

    @Test
    void manyConcurrentDuplicatesCreateOneRecord() throws Exception {
        List<Reply> replies = sendAtOnce(8);

        assertThat(replies).extracting(Reply::status).containsOnly(201);
        assertThat(replies).extracting(Reply::body).containsOnly(replies.get(0).body());
        assertThat(replies).filteredOn(reply -> reply.replayed() == null).hasSize(1);
        assertThat(probeCount()).isOne();
        assertThat(gate.executions()).isOne();
    }

    @Test
    void duplicateOfARequestInProgressWaitsForItAndThenReplays() throws Exception {
        Future<Reply> first = sendAndHold(() -> {});
        Future<Reply> second = clients.submit(() -> send(BODY));

        awaitDuplicateWaitingForTheKey();
        assertThat(second.isDone()).isFalse();
        release.countDown();

        assertThat(first.get(10, SECONDS).replayed()).isNull();
        assertThat(second.get(10, SECONDS).replayed()).isEqualTo("true");
        assertThat(second.get().status()).isEqualTo(201);
        assertThat(second.get().body()).isEqualTo(first.get().body());
        assertThat(gate.executions()).isOne();
        assertThat(probeCount()).isOne();
    }

    @Test
    void duplicateWaitingForARequestThatFailsIsProcessedItself() throws Exception {
        Future<Reply> first = sendAndHold(() -> {
            throw new DomainException(PlatformErrorCode.CONFLICT, "The first attempt fails.");
        });
        Future<Reply> second = clients.submit(() -> send(BODY));

        awaitDuplicateWaitingForTheKey();
        release.countDown();

        assertThat(first.get(10, SECONDS).status()).isEqualTo(409);
        assertThat(second.get(10, SECONDS).status()).isEqualTo(201);
        assertThat(second.get().replayed()).isNull();
        assertThat(gate.executions()).isEqualTo(2);
        assertThat(probeCount()).isOne();
    }

    @Test
    void otherContentUnderTheKeyOfARequestInProgressIsRefused() throws Exception {
        Future<Reply> first = sendAndHold(() -> {});
        Future<Reply> second = clients.submit(() -> send("{\"name\":\"b\"}"));

        awaitDuplicateWaitingForTheKey();
        release.countDown();

        assertThat(first.get(10, SECONDS).status()).isEqualTo(201);
        assertThat(second.get(10, SECONDS).status()).isEqualTo(422);
        assertThat(probeCount()).isOne();
    }

    /**
     * The first request outlasts the statement timeout. The duplicate must not be told that something failed: the user
     * would send the form again under a new key, while the first request can still succeed.
     */
    @Test
    void duplicateThatGivesUpWaitingIsToldToSendTheSameKeyAgain() throws Exception {
        Future<Reply> first = sendAndHold(() -> {});

        Reply duplicate = clients.submit(() -> send(BODY)).get(10, SECONDS);

        assertThat(duplicate.status()).isEqualTo(409);
        assertThat(JsonPath.<String>read(duplicate.body(), "$.code"))
                .isEqualTo("platform.idempotency-request-in-progress");
        assertThat(duplicate.retryAfter()).isEqualTo("1");
        assertThat(first.isDone()).isFalse();
        release.countDown();

        assertThat(first.get(10, SECONDS).status()).isEqualTo(201);
        Reply again = send(BODY);
        assertThat(again.replayed()).isEqualTo("true");
        assertThat(again.id()).isEqualTo(first.get().id());
        assertThat(gate.executions()).isOne();
        assertThat(probeCount()).isOne();
    }

    /** Sends a request that stays inside its transaction until {@link #release}, then runs {@code outcome}. */
    private Future<Reply> sendAndHold(Runnable outcome) throws InterruptedException {
        gate.onNextExecution(() -> {
            entered.countDown();
            try {
                assertThat(release.await(10, SECONDS)).isTrue();
            } catch (InterruptedException e) {
                throw new IllegalStateException(e);
            }
            outcome.run();
        });
        Future<Reply> held = clients.submit(() -> send(BODY));
        assertThat(entered.await(10, SECONDS)).isTrue();
        return held;
    }

    /** PostgreSQL itself says that the duplicate is blocked on the insert of the key. */
    private void awaitDuplicateWaitingForTheKey() {
        await().atMost(Duration.ofSeconds(4)).until(() -> dsl.fetchSingle("""
                                        select count(*) from pg_stat_activity
                                        where datname = current_database() and wait_event_type = 'Lock'
                                          and query ilike 'insert into "platform"."idempotency_keys"%'
                                        """).get(0, Integer.class) == 1);
    }

    private List<Reply> sendAtOnce(int copies) throws Exception {
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Reply>> sent = new ArrayList<>();
        for (int i = 0; i < copies; i++) {
            sent.add(clients.submit(() -> {
                start.await();
                return send(BODY);
            }));
        }
        start.countDown();
        List<Reply> replies = new ArrayList<>();
        for (Future<Reply> reply : sent) {
            replies.add(reply.get(15, SECONDS));
        }
        return replies;
    }

    private Reply send(String body) {
        return RestClient.create("http://localhost:" + port)
                .post()
                .uri(ECHO)
                .contentType(MediaType.APPLICATION_JSON)
                .header("Idempotency-Key", key)
                .body(body)
                .exchange((request, response) -> new Reply(
                        response.getStatusCode().value(),
                        String.valueOf(response.bodyTo(String.class)),
                        response.getHeaders().getFirst("Idempotent-Replayed"),
                        response.getHeaders().getFirst("Retry-After")));
    }

    private int probeCount() {
        return dsl.fetchSingle("select count(*) from platform.idempotency_probe")
                .get(0, Integer.class);
    }
}
