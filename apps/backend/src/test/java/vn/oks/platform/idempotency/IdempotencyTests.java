package vn.oks.platform.idempotency;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.jayway.jsonpath.JsonPath;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.Map;
import java.util.UUID;
import org.jooq.DSLContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.RequestBuilder;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.support.TransactionTemplate;
import vn.oks.TestcontainersConfiguration;
import vn.oks.fixtures.IdempotentEchoFixtureController;
import vn.oks.fixtures.IdempotentEchoFixtureController.Gate;
import vn.oks.testsupport.FixtureTables;

/** {@code @Idempotent} endpoints: one business write per key, the same response for every duplicate. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles({"api", "fixtures"})
@Import(TestcontainersConfiguration.class)
class IdempotencyTests {

    private static final String ECHO = "/api/v1/_fixtures/idempotent-echo";
    private static final String REPLAYED = "Idempotent-Replayed";

    @Autowired
    private MockMvc mvc;

    @Autowired
    private DSLContext dsl;

    @Autowired
    private IdempotencyStore store;

    @Autowired
    private TransactionTemplate tx;

    @Autowired
    private MeterRegistry meters;

    @Autowired
    private Gate gate;

    private final String key = UUID.randomUUID().toString();

    @BeforeEach
    void emptyTables() {
        // Not @BeforeAll: the platform schema only exists once the Spring context has run Flyway.
        FixtureTables.execAsMigrator(
                "create table if not exists platform.idempotency_probe(id uuid primary key, name text)");
        FixtureTables.execAsMigrator("truncate platform.idempotency_probe, platform.idempotency_keys");
        gate.reset();
    }

    @Test
    void missingKeyReturns400() throws Exception {
        MockHttpServletResponse response =
                perform(post(ECHO).contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"a\"}"));

        expectProblem(response, 400, "platform.idempotency-key-missing");
        assertThat(probeCount()).isZero();
    }

    /** {@code UUID.fromString} alone would take the second one, and then "1-1-1-1-1" and "01-1-1-1-1" are one key. */
    @ParameterizedTest
    @ValueSource(strings = {"abc", "1-1-1-1-1", "", "018f0000-0000-7000-8000-00000000000g"})
    void nonUuidKeyReturns400(String notAUuid) throws Exception {
        MockHttpServletResponse response = send(notAUuid, "{\"name\":\"a\"}");

        expectProblem(response, 400, "platform.idempotency-key-missing");
        assertThat(probeCount()).isZero();
    }

    @Test
    void replayReturnsSameResponseWithReplayedHeader() throws Exception {
        MockHttpServletResponse first = send(key, "{\"name\":\"a\"}");
        MockHttpServletResponse second = send(key, "{\"name\":\"a\"}");

        assertThat(first.getStatus()).isEqualTo(201);
        assertThat(first.getHeader(REPLAYED)).isNull();
        assertThat(second.getStatus()).isEqualTo(201);
        assertThat(second.getContentAsString()).isEqualTo(first.getContentAsString());
        assertThat(second.getContentType()).isEqualTo("application/json");
        assertThat(second.getHeader("Location")).startsWith(ECHO + "/").isEqualTo(first.getHeader("Location"));
        assertThat(second.getHeader(REPLAYED)).isEqualTo("true");
        assertThat(probeCount()).isOne();
        assertThat(gate.executions()).isOne();
    }

    /** A client that keeps the {@code ETag} of a created resource for its next conditional request needs it on a replay. */
    @Test
    void replayCarriesTheETagOfTheFirstResponse() throws Exception {
        MockHttpServletResponse first = send(key, "{\"name\":\"a\"}");
        MockHttpServletResponse second = send(key, "{\"name\":\"a\"}");

        assertThat(first.getHeader(HttpHeaders.ETAG)).isNotNull();
        assertThat(second.getHeader(REPLAYED)).isEqualTo("true");
        assertThat(second.getHeader(HttpHeaders.ETAG)).isEqualTo(first.getHeader(HttpHeaders.ETAG));
    }

    /** What the controller chose is what the duplicate gets, and not the default of the converter. */
    @Test
    void replayCarriesTheContentTypeOfTheFirstResponse() throws Exception {
        MockHttpServletResponse first = send(key, "{\"name\":\"vendor\"}");
        MockHttpServletResponse second = send(key, "{\"name\":\"vendor\"}");

        assertThat(first.getContentType()).isEqualTo(IdempotentEchoFixtureController.VENDOR_JSON.toString());
        assertThat(second.getContentType()).isEqualTo(first.getContentType());
        assertThat(second.getContentAsString()).isEqualTo(first.getContentAsString());
    }

    /** Only the headers of the allowlist are kept: a response may carry what must not be handed out twice. */
    @Test
    void replayDoesNotCarryHeadersOutsideTheAllowlist() throws Exception {
        MockHttpServletResponse first = send(key, "{\"name\":\"a\"}");
        MockHttpServletResponse second = send(key, "{\"name\":\"a\"}");

        assertThat(first.getHeader(IdempotentEchoFixtureController.PRIVATE_HEADER))
                .isNotNull();
        assertThat(second.getHeader(REPLAYED)).isEqualTo("true");
        assertThat(second.getHeader(IdempotentEchoFixtureController.PRIVATE_HEADER))
                .isNull();
    }

    /** The rows that were stored before the headers were kept have none: they replay what they have, as they did. */
    @Test
    void rowStoredWithoutHeadersStillReplays() throws Exception {
        MockHttpServletResponse first = send(key, "{\"name\":\"a\"}");
        assertThat(dsl.execute("update platform.idempotency_keys set response_headers = null"))
                .isOne();

        MockHttpServletResponse second = send(key, "{\"name\":\"a\"}");

        assertThat(second.getStatus()).isEqualTo(201);
        assertThat(second.getHeader(REPLAYED)).isEqualTo("true");
        assertThat(second.getContentAsString()).isEqualTo(first.getContentAsString());
        assertThat(second.getContentType()).isEqualTo("application/json");
        assertThat(second.getHeader(HttpHeaders.LOCATION)).isEqualTo(first.getHeader(HttpHeaders.LOCATION));
        assertThat(second.getHeader(HttpHeaders.ETAG)).isNull();
        assertThat(gate.executions()).isOne();
    }

    @Test
    void replayIsByteForByteTheSameForNonAsciiText() throws Exception {
        String body = "{\"name\":\"Nguyễn Thị Ánh – 3.000.000 ₫\"}";

        byte[] first = send(key, body).getContentAsByteArray();
        byte[] second = send(key, body).getContentAsByteArray();

        assertThat(second).isEqualTo(first);
        assertThat(new String(second, java.nio.charset.StandardCharsets.UTF_8)).contains("Nguyễn Thị Ánh");
    }

    /** The key is a UUID, not a piece of text. */
    @Test
    void keyIsComparedAsAUuid() throws Exception {
        send(key, "{\"name\":\"a\"}");

        assertThat(send(key.toUpperCase(java.util.Locale.ROOT), "{\"name\":\"a\"}")
                        .getHeader(REPLAYED))
                .isEqualTo("true");
        assertThat(probeCount()).isOne();
    }

    /** The fingerprint is taken from the parsed body in a canonical form, not from the bytes. */
    @Test
    void formattingAndMemberOrderDoNotChangeTheRequest() throws Exception {
        send(note("x"), key, "{\"a\":1,\"b\":{\"c\":2,\"d\":3}}");

        MockHttpServletResponse again = send(note("x"), key, "{ \"b\" : {\"d\":3, \"c\":2}, \"a\" : 1 }");

        assertThat(again.getHeader(REPLAYED)).isEqualTo("true");
        assertThat(probeCount()).isOne();
    }

    @Test
    void sameKeyDifferentBodyReturns422() throws Exception {
        send(key, "{\"name\":\"a\"}");

        expectProblem(send(key, "{\"name\":\"b\"}"), 422, "platform.idempotency-key-reused");
        assertThat(probeCount()).isOne();
    }

    /** The scope holds the path pattern, so the fingerprint has to tell the resources behind it apart. */
    @Test
    void sameKeyForAnotherResourceOrQueryReturns422() throws Exception {
        send(note("x"), key, "{}");

        expectProblem(send(note("y"), key, "{}"), 422, "platform.idempotency-key-reused");
        expectProblem(send(note("x") + "?draft=true", key, "{}"), 422, "platform.idempotency-key-reused");
        assertThat(probeCount()).isOne();
    }

    @Test
    void failedRequestReleasesKey() throws Exception {
        expectProblem(send(key, "{\"name\":\"fail\"}"), 409, "platform.conflict");
        // The business write of the failed request is rolled back together with the key.
        assertThat(probeCount()).isZero();
        assertThat(keyCount()).isZero();

        assertThat(send(key, "{\"name\":\"ok\"}").getStatus()).isEqualTo(201);
        assertThat(probeCount()).isOne();
    }

    /** Validation runs before the key is claimed. */
    @Test
    void invalidRequestClaimsNoKey() throws Exception {
        expectProblem(send(key, "{\"name\":\"\"}"), 400, "platform.validation-failed");

        assertThat(keyCount()).isZero();
    }

    /** Only an exception releases the key: a response the controller returns is stored, whatever its status. */
    @Test
    void returnedErrorResponseIsStoredAndReplayed() throws Exception {
        MockHttpServletResponse first = send(key, "{\"name\":\"refused\"}");
        MockHttpServletResponse second = send(key, "{\"name\":\"refused\"}");

        assertThat(first.getStatus()).isEqualTo(409);
        assertThat(second.getStatus()).isEqualTo(409);
        assertThat(second.getContentAsString()).isEqualTo(first.getContentAsString());
        assertThat(second.getHeader(REPLAYED)).isEqualTo("true");
        assertThat(gate.executions()).isOne();
    }

    @Test
    void responseWithoutBodyIsReplayedWithoutBody() throws Exception {
        send(key, "{\"name\":\"empty\"}");

        MockHttpServletResponse second = send(key, "{\"name\":\"empty\"}");

        assertThat(second.getStatus()).isEqualTo(204);
        assertThat(second.getContentAsString()).isEmpty();
        assertThat(second.getHeader("Location")).isNull();
        assertThat(second.getHeader(REPLAYED)).isEqualTo("true");
        assertThat(gate.executions()).isOne();
    }

    @Test
    void methodNotReturningAResponseEntityIsRefusedAndNothingIsWritten() throws Exception {
        MockHttpServletResponse response = send(ECHO + "-unsupported", key, "{\"name\":\"a\"}");

        expectProblem(response, 500, "platform.internal-error");
        assertThat(probeCount()).isZero();
        assertThat(keyCount()).isZero();
    }

    /** Such a body is not part of the fingerprint, so two different requests would look like one. */
    @ParameterizedTest
    @ValueSource(strings = {"-entity", "-request-entity"})
    void bodyTakenAsAnHttpEntityIsRefusedAndNothingIsWritten(String endpoint) throws Exception {
        MockHttpServletResponse response = send(ECHO + endpoint, key, "{\"name\":\"a\"}");

        expectProblem(response, 500, "platform.internal-error");
        assertThat(probeCount()).isZero();
        assertThat(keyCount()).isZero();
    }

    @Test
    void bodyTakenAsARequestPartIsRefusedAndNothingIsWritten() throws Exception {
        var part = new MockMultipartFile(
                "request", "", MediaType.APPLICATION_JSON_VALUE, "{\"name\":\"a\"}".getBytes(UTF_8));

        MockHttpServletResponse response =
                perform(multipart(ECHO + "-part").file(part).header("Idempotency-Key", key));

        expectProblem(response, 500, "platform.internal-error");
        assertThat(probeCount()).isZero();
        assertThat(keyCount()).isZero();
    }

    @Test
    void keysAreScopedPerCaller() throws Exception {
        MockHttpServletResponse first = send(key, "{\"name\":\"a\"}", from("10.0.0.1"));
        MockHttpServletResponse other = send(key, "{\"name\":\"a\"}", from("10.0.0.2"));

        assertThat(other.getStatus()).isEqualTo(201);
        assertThat(other.getHeader(REPLAYED)).isNull();
        assertThat(other.getContentAsString()).isNotEqualTo(first.getContentAsString());
        assertThat(probeCount()).isEqualTo(2);
    }

    /** A signed-in user stays the same caller on another network, and two users behind one address are two. */
    @Test
    void signedInCallersAreScopedByUserName() throws Exception {
        perform(echo(key, "{\"name\":\"a\"}").with(user("alice")).with(from("10.0.0.1")));

        MockHttpServletResponse sameUser =
                perform(echo(key, "{\"name\":\"a\"}").with(user("alice")).with(from("10.0.0.2")));
        MockHttpServletResponse otherUser =
                perform(echo(key, "{\"name\":\"a\"}").with(user("bob")).with(from("10.0.0.1")));

        assertThat(sameUser.getHeader(REPLAYED)).isEqualTo("true");
        assertThat(otherUser.getHeader(REPLAYED)).isNull();
        assertThat(probeCount()).isEqualTo(2);
    }

    @Test
    void keysAreScopedPerEndpoint() throws Exception {
        send(key, "{\"name\":\"a\"}");

        MockHttpServletResponse other = send(note("a"), key, "{\"name\":\"a\"}");

        assertThat(other.getStatus()).isEqualTo(201);
        assertThat(other.getHeader(REPLAYED)).isNull();
        assertThat(probeCount()).isEqualTo(2);
        assertThat(dsl.fetch("select scope from platform.idempotency_keys order by scope")
                        .getValues(0, String.class))
                .containsExactly("POST " + ECHO + "/{target}/notes|127.0.0.1", "POST " + ECHO + "|127.0.0.1");
    }

    @Test
    void replayCounterIsIncremented() throws Exception {
        double before = meters.counter("oks.idempotency.replayed").count();

        send(key, "{\"name\":\"a\"}");
        assertThat(meters.counter("oks.idempotency.replayed").count()).isEqualTo(before);
        send(key, "{\"name\":\"a\"}");

        assertThat(meters.counter("oks.idempotency.replayed").count()).isEqualTo(before + 1);
    }

    @Test
    void keyIsKeptForTwentyFourHours() throws Exception {
        send(key, "{\"name\":\"a\"}");

        var row = dsl.fetchSingle("select created_at, expires_at from platform.idempotency_keys");

        assertThat(Duration.between(
                        row.get("created_at", OffsetDateTime.class), row.get("expires_at", OffsetDateTime.class)))
                .isCloseTo(Duration.ofHours(24), Duration.ofSeconds(30));
    }

    /** The cleanup job runs now and then; until it has, an expired key must behave as if it were gone. */
    @Test
    void expiredKeyCountsAsFreeForAnotherBody() throws Exception {
        send(key, "{\"name\":\"old\"}");
        expireAllKeys();

        MockHttpServletResponse reused = send(key, "{\"name\":\"new\"}");
        MockHttpServletResponse replay = send(key, "{\"name\":\"new\"}");

        assertThat(reused.getStatus()).isEqualTo(201);
        assertThat(reused.getHeader(REPLAYED)).isNull();
        assertThat(replay.getHeader(REPLAYED)).isEqualTo("true");
        assertThat(replay.getContentAsString()).isEqualTo(reused.getContentAsString());
        assertThat(probeCount()).isEqualTo(2);
        assertThat(keyCount()).isOne();
    }

    @Test
    void expiredKeyDoesNotReplayStaleData() throws Exception {
        MockHttpServletResponse first = send(key, "{\"name\":\"a\"}");
        expireAllKeys();

        MockHttpServletResponse again = send(key, "{\"name\":\"a\"}");

        assertThat(again.getHeader(REPLAYED)).isNull();
        assertThat(again.getContentAsString()).isNotEqualTo(first.getContentAsString());
        assertThat(probeCount()).isEqualTo(2);
    }

    @Test
    void deleteExpiredRemovesOnlyExpiredKeys() throws Exception {
        send(key, "{\"name\":\"a\"}");
        expireAllKeys();
        String live = UUID.randomUUID().toString();
        send(live, "{\"name\":\"b\"}");

        assertThat(store.deleteExpired(Instant.now())).isOne();

        assertThat(send(live, "{\"name\":\"b\"}").getHeader(REPLAYED)).isEqualTo("true");
        assertThat(keyCount()).isOne();
    }

    /** Outside a transaction a claim would be committed at once and survive the failure of the business write. */
    @Test
    void storeRefusesToWorkWithoutATransaction() {
        Instant expiresAt = Instant.now().plusSeconds(60);

        assertThatThrownBy(() -> store.claimOrReplay(UUID.randomUUID(), "test", "hash", expiresAt))
                .isInstanceOf(IllegalTransactionStateException.class);
        assertThatThrownBy(() -> store.complete(UUID.randomUUID(), "test", new StoredResponse(201, "", null, Map.of())))
                .isInstanceOf(IllegalTransactionStateException.class);
        assertThat(keyCount()).isZero();
    }

    @Test
    void claimIsRolledBackWithTheTransaction() {
        UUID claimed = UUID.randomUUID();
        Instant expiresAt = Instant.now().plusSeconds(60);

        tx.executeWithoutResult(status -> {
            assertThat(store.claimOrReplay(claimed, "test", "hash", expiresAt)).isEmpty();
            status.setRollbackOnly();
        });

        assertThat(keyCount()).isZero();
    }

    private static String note(String target) {
        return ECHO + "/" + target + "/notes";
    }

    private MockHttpServletRequestBuilder echo(String idempotencyKey, String body) {
        return post(ECHO)
                .contentType(MediaType.APPLICATION_JSON)
                .header("Idempotency-Key", idempotencyKey)
                .content(body);
    }

    private MockHttpServletResponse send(String idempotencyKey, String body) throws Exception {
        return perform(echo(idempotencyKey, body));
    }

    private MockHttpServletResponse send(String idempotencyKey, String body, RequestPostProcessor caller)
            throws Exception {
        return perform(echo(idempotencyKey, body).with(caller));
    }

    private MockHttpServletResponse send(String path, String idempotencyKey, String body) throws Exception {
        return perform(post(java.net.URI.create(path))
                .contentType(MediaType.APPLICATION_JSON)
                .header("Idempotency-Key", idempotencyKey)
                .content(body));
    }

    private MockHttpServletResponse perform(RequestBuilder request) throws Exception {
        return mvc.perform(request).andReturn().getResponse();
    }

    private static RequestPostProcessor from(String address) {
        return request -> {
            request.setRemoteAddr(address);
            return request;
        };
    }

    private void expireAllKeys() {
        dsl.execute("update platform.idempotency_keys set expires_at = now() - interval '1 second'");
    }

    private int probeCount() {
        return count("select count(*) from platform.idempotency_probe");
    }

    private int keyCount() {
        return count("select count(*) from platform.idempotency_keys");
    }

    private int count(String sql) {
        return dsl.fetchSingle(sql).get(0, Integer.class);
    }

    private static void expectProblem(MockHttpServletResponse response, int status, String code) throws Exception {
        assertThat(response.getStatus()).isEqualTo(status);
        assertThat(response.getContentType()).isEqualTo("application/problem+json");
        assertThat(JsonPath.<String>read(response.getContentAsString(), "$.code"))
                .isEqualTo(code);
    }
}
