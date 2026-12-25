package vn.oks.delivery.adapter.in.job;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.Mockito.mock;

import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.ComponentScan;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import vn.oks.delivery.application.RefreshPagesJob;
import vn.oks.shared.jobs.BackgroundJobs;
import vn.oks.testsupport.FakeServer;
import vn.oks.testsupport.FakeServer.Answer;
import vn.oks.testsupport.FakeServer.Behaviour;
import vn.oks.testsupport.FakeServer.Request;

/** The job as the worker runs it, with the whole module behind it: two storefronts and Cloudflare are played by servers. */
@ExtendWith(OutputCaptureExtension.class)
class RefreshPagesJobHandlerTests {

    private static final String KEY = "revalidate-key-of-the-tests-0123456789";
    private static final String TOKEN = "cloudflare-token-of-the-tests";
    private static final String ZONE = "0123456789abcdef0123456789abcdef";
    private static final String PURGE = "cloudflare POST /client/v4/zones/" + ZONE + "/purge_cache";
    private static final RefreshPagesJob JOB =
            new RefreshPagesJob(List.of("product:1", "slug:new", "slug:old"), List.of("new", "old"), List.of());

    @ComponentScan("vn.oks.delivery")
    static class DeliveryModule {}

    private static final Answer PURGED = Answer.of(200, "{\"success\":true,\"errors\":[],\"result\":{\"id\":\"1\"}}");

    /** What the storefront does by contract. */
    private static final Behaviour STOREFRONT =
            request -> Answer.status(request.path().equals("/internal/revalidate") ? 204 : 200);

    private final JsonMapper json = JsonMapper.builder().build();
    private final List<Request> journal = new CopyOnWriteArrayList<>();
    private FakeServer one;
    private FakeServer two;
    private FakeServer cloudflare;

    @BeforeEach
    void start() throws IOException {
        one = new FakeServer("one", journal, STOREFRONT);
        two = new FakeServer("two", journal, STOREFRONT);
        cloudflare = new FakeServer("cloudflare", journal, request -> PURGED);
    }

    @AfterEach
    void stop() {
        Stream.of(one, two, cloudflare).forEach(FakeServer::close);
    }

    @Test
    void everyInstanceIsRevalidatedThenWarmedUpAndTheEdgeIsPurgedLast() {
        withCloudflare(handler -> handler.handle(JOB));

        assertThat(journal)
                .extracting(Request::line)
                .containsExactly(
                        "one POST /internal/revalidate",
                        "two POST /internal/revalidate",
                        "one GET /new",
                        "one GET /old",
                        "two GET /new",
                        "two GET /old",
                        PURGE);
    }

    @Test
    void theStorefrontGetsTheKeyAndTheTagsAndNothingItMayStumbleOver() {
        withCloudflare(handler -> handler.handle(JOB));

        Request revalidation = journal.getFirst();
        assertThat(json.readTree(revalidation.body()))
                .isEqualTo(json.readTree("{\"tags\":[\"product:1\",\"slug:new\",\"slug:old\"]}"));
        assertThat(revalidation.headers())
                .containsEntry("x-oks-revalidate-key", KEY)
                .containsEntry("content-type", "application/json")
                // The Java client would otherwise offer HTTP/2, which a Node server can take for a WebSocket.
                .doesNotContainKey("upgrade");
        assertThat(journal.subList(2, journal.size()))
                .allSatisfy(request -> assertThat(request.headers()).doesNotContainKey("x-oks-revalidate-key"));
    }

    @Test
    void cloudflareGetsTheAddressesVisitorsUse() {
        withCloudflare(handler -> handler.handle(JOB));

        Request purge = journal.getLast();
        assertThat(json.readTree(purge.body()))
                .isEqualTo(json.readTree("{\"files\":[\"https://oks.example/new\",\"https://oks.example/old\"]}"));
        assertThat(purge.headers())
                .containsEntry("authorization", "Bearer " + TOKEN)
                .containsEntry("content-type", "application/json");
    }

    @Test
    void aPageWithoutASlugIsRequestedAndPurgedAfterTheOthers() {
        withCloudflare(handler ->
                handler.handle(new RefreshPagesJob(List.of("products"), List.of("new"), List.of("/collections/all"))));

        assertThat(journal)
                .filteredOn(request -> request.server().equals("one"))
                .extracting(Request::line)
                .containsExactly("one POST /internal/revalidate", "one GET /new", "one GET /collections/all");
        assertThat(json.readTree(journal.getLast().body()))
                .isEqualTo(json.readTree(
                        "{\"files\":[\"https://oks.example/new\",\"https://oks.example/collections/all\"]}"));
    }

    /** 200 is what a page answers that is not the endpoint at all; a redirect leads away from it. */
    @ParameterizedTest
    @ValueSource(ints = {500, 401, 400, 404, 200, 307})
    void anInstanceThatDoesNotConfirmFailsTheJobBeforeAnythingIsPurged(int status) {
        one.behave(request -> new Answer(status, "", Map.of("Location", cloudflare.origin() + "/elsewhere")));

        withCloudflare(handler -> assertThatThrownBy(() -> handler.handle(JOB))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining(one.origin())
                .hasMessageContaining(String.valueOf(status)));

        // The other instance need not serve old pages until the first one is back.
        assertThat(journal)
                .extracting(Request::line)
                .containsExactly("one POST /internal/revalidate", "two POST /internal/revalidate");
    }

    @Test
    void anInstanceThatDoesNotAnswerFailsTheJobBeforeAnythingIsPurged() {
        two.behave(request -> two.never());

        withCloudflare(handler -> assertThatThrownBy(() -> handler.handle(JOB))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining(two.origin()));

        assertThat(journal)
                .extracting(Request::line)
                .containsExactly("one POST /internal/revalidate", "two POST /internal/revalidate");
    }

    @Test
    void anInstanceThatIsDownFailsTheJobAndRunningItAgainFinishesTheWork() {
        one.behave(request -> Answer.status(503));

        withCloudflare(handler -> {
            assertThatThrownBy(() -> handler.handle(JOB)).isInstanceOf(IllegalStateException.class);
            one.behave(STOREFRONT);
            journal.clear();

            handler.handle(JOB);
        });

        assertThat(journal).hasSize(7).last().extracting(Request::line).isEqualTo(PURGE);
    }

    @ParameterizedTest
    @ValueSource(ints = {200, 308, 404})
    void aPageARedirectAndAMissingPageAreAllWarm(int status, CapturedOutput output) {
        Behaviour pages = request -> request.path().equals("/internal/revalidate")
                ? Answer.status(204)
                : new Answer(status, "", Map.of("Location", "/elsewhere"));
        one.behave(pages);
        two.behave(pages);

        withCloudflare(handler -> handler.handle(JOB));

        assertThat(journal).extracting(Request::path).doesNotContain("/elsewhere");
        assertThat(journal).hasSize(7);
        assertThat(output).doesNotContain("warm");
    }

    @Test
    void aPageThatFailsToWarmUpIsLoggedAndTheEdgePurgedAllTheSame(CapturedOutput output) {
        one.behave(request -> switch (request.path()) {
            case "/internal/revalidate" -> Answer.status(204);
            case "/new" -> Answer.status(500);
            default -> one.never();
        });

        withCloudflare(handler -> handler.handle(JOB));

        assertThat(journal).hasSize(7).last().extracting(Request::line).isEqualTo(PURGE);
        assertThat(output).containsOnlyOnce("WARN").contains("2 of 2 pages").contains(one.origin());
    }

    /** 100 pages at 10 seconds each would keep a worker for a quarter of an hour. */
    @Test
    void anInstanceThatStopsAnsweringIsNotAskedForEveryPage(CapturedOutput output) {
        one.behave(request -> request.path().equals("/internal/revalidate") ? Answer.status(204) : one.never());

        withCloudflare(handler -> handler.handle(pages(20)));

        assertThat(journal)
                .filteredOn(request -> request.line().startsWith("one GET"))
                .hasSize(3);
        assertThat(journal)
                .filteredOn(request -> request.line().startsWith("two GET"))
                .hasSize(20);
        assertThat(journal).last().extracting(Request::line).isEqualTo(PURGE);
        assertThat(output).containsOnlyOnce("WARN").contains("20 of 20 pages");
    }

    /** An error page can take as long as a page; with 98 of them the edge would keep the old pages for minutes. */
    @Test
    void anInstanceThatAnswersWithErrorsIsNotAskedForEveryPage(CapturedOutput output) {
        one.behave(request -> request.path().equals("/internal/revalidate") ? Answer.status(204) : slow(500));

        withCloudflare(handler -> handler.handle(pages(98)));

        assertThat(pagesAskedOf("one")).isEqualTo(3);
        assertThat(pagesAskedOf("two")).isEqualTo(98);
        assertThat(journal).last().extracting(Request::line).isEqualTo(PURGE);
        assertThat(output)
                .containsOnlyOnce("WARN")
                .contains("98 of 98 pages")
                .contains("95 of them were not requested")
                .contains("status 500");
    }

    @Test
    void aPageThatIsThereBetweenTheErrorsKeepsTheWarmUpGoing() {
        one.behave(request -> Answer.status(
                request.path().equals("/internal/revalidate")
                        ? 204
                        : request.path().endsWith("2") ? 200 : 500));

        withCloudflare(handler -> handler.handle(pages(5)));

        assertThat(pagesAskedOf("one")).isEqualTo(5);
    }

    /** Pages that come slowly are no failure, so only the clock can end this. Each instance has the time to itself. */
    @Test
    void slowPagesAreWarmedUpForALimitedTimeOnEachInstance(CapturedOutput output) {
        Behaviour slow = request -> request.path().equals("/internal/revalidate") ? Answer.status(204) : slow(200);
        one.behave(slow);
        two.behave(slow);

        withCloudflare(handler -> handler.handle(pages(98)), "oks.delivery.warm-up-limit=1s");

        // At 100 ms a page and with none started after the limit, there is time for ten.
        assertThat(pagesAskedOf("one")).isBetween(1L, 10L);
        assertThat(pagesAskedOf("two")).isBetween(1L, 10L);
        assertThat(journal).last().extracting(Request::line).isEqualTo(PURGE);
        assertThat(output).contains("of 98 pages").contains(one.origin()).contains(two.origin());
        assertThat(output).contains("oks.delivery.warm-up-limit");
    }

    @Test
    void aPurgeNamesAtMost100Addresses() {
        withCloudflare(handler -> handler.handle(pages(250)));

        List<JsonNode> purges = journal.stream()
                .filter(request -> request.server().equals("cloudflare"))
                .map(request -> json.readTree(request.body()).get("files"))
                .toList();
        assertThat(purges).extracting(JsonNode::size).containsExactly(100, 100, 50);
        assertThat(purges.stream().flatMap(JsonNode::valueStream).map(JsonNode::asString))
                .containsExactlyElementsOf(pages(250).slugs().stream()
                        .map(slug -> "https://oks.example/" + slug)
                        .toList());
    }

    @ParameterizedTest
    @ValueSource(ints = {429, 500, 403, 302})
    void aRefusedPurgeFailsTheJobSoThatItRunsAgain(int status) {
        cloudflare.behave(
                request -> Answer.of(status, "{\"success\":false,\"errors\":[{\"code\":1094,\"message\":\"no\"}]}"));

        withCloudflare(handler -> assertThatThrownBy(() -> handler.handle(JOB))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining(String.valueOf(status))
                .hasMessageContaining("1094"));
    }

    /** Cloudflare says whether it worked in the body; the status alone is not enough. */
    @ParameterizedTest
    @ValueSource(
            strings = {
                "{\"success\":false,\"errors\":[{\"code\":1000,\"message\":\"no\"}]}",
                "{\"success\":\"true\"}",
                "{}",
                "[]",
                "null",
                "<html>",
                ""
            })
    void anAnswerWithoutSuccessFailsTheJob(String body) {
        cloudflare.behave(request -> Answer.of(200, body));

        withCloudflare(
                handler -> assertThatThrownBy(() -> handler.handle(JOB)).isInstanceOf(IllegalStateException.class));
    }

    @Test
    void aPurgeWithoutAnswerFailsTheJob() {
        cloudflare.behave(request -> cloudflare.never());

        withCloudflare(
                handler -> assertThatThrownBy(() -> handler.handle(JOB)).isInstanceOf(IllegalStateException.class));
    }

    @Test
    void withoutCloudflareNothingIsPurged() {
        run(List.of(storefronts(), "oks.delivery.revalidate-key=" + KEY), handler -> handler.handle(JOB));

        assertThat(journal).hasSize(6).noneMatch(request -> request.server().equals("cloudflare"));
    }

    @Test
    void withoutAStorefrontTheJobIsSkippedAsAWholeWithOneLine(CapturedOutput output) {
        run(cloudflareSettings(), handler -> handler.handle(JOB));

        assertThat(journal).isEmpty();
        assertThat(output).containsOnlyOnce("oks.delivery.storefront-origins is not set");
    }

    /** JobRunr keeps the exception with its causes and shows it in the dashboard. */
    @Test
    void neitherTheKeyNorTheTokenIsInAnErrorOrTheLogWhateverTheOtherSideAnswers(CapturedOutput output) {
        Behaviour echo = request -> new Answer(
                request.path().equals("/new") ? 500 : 502, "{\"echo\":\"" + request.headers() + "\"}", Map.of());
        String echoed = "{\"success\":false,\"errors\":[{\"code\":\"" + TOKEN + "\",\"message\":\"" + TOKEN + "\"}]}";

        withCloudflare(handler -> {
            one.behave(echo);
            assertSafe(catchThrowable(() -> handler.handle(JOB)));
            one.behave(request -> one.never());
            assertSafe(catchThrowable(() -> handler.handle(JOB)));
            one.behave(request -> request.path().equals("/new") ? echo.answer(request) : STOREFRONT.answer(request));
            for (Behaviour refusal : List.<Behaviour>of(
                    request -> Answer.of(403, echoed),
                    request -> Answer.of(200, echoed),
                    request -> Answer.of(200, request.headers().toString()),
                    request -> cloudflare.never())) {
                cloudflare.behave(refusal);
                assertSafe(catchThrowable(() -> handler.handle(JOB)));
            }
        });

        assertThat(output).contains("WARN").doesNotContain(KEY).doesNotContain(TOKEN);
    }

    private static void assertSafe(Throwable failure) {
        assertThat(failure).isInstanceOf(IllegalStateException.class);
        StringWriter report = new StringWriter();
        failure.printStackTrace(new PrintWriter(report));
        assertThat(report.toString()).doesNotContain(KEY).doesNotContain(TOKEN).doesNotContain("echo");
    }

    private static Answer slow(int status) throws InterruptedException {
        Thread.sleep(100);
        return Answer.status(status);
    }

    private long pagesAskedOf(String server) {
        return journal.stream()
                .filter(request -> request.line().startsWith(server + " GET"))
                .count();
    }

    private static RefreshPagesJob pages(int count) {
        return new RefreshPagesJob(
                List.of("product:1"),
                IntStream.range(0, count).mapToObj(i -> "page-" + i).toList(),
                List.of());
    }

    private void withCloudflare(Consumer<RefreshPagesJobHandler> test, String... more) {
        run(
                Stream.of(
                                List.of(storefronts(), "oks.delivery.revalidate-key=" + KEY),
                                cloudflareSettings(),
                                List.of(more))
                        .flatMap(List::stream)
                        .toList(),
                test);
    }

    private String storefronts() {
        return "oks.delivery.storefront-origins=" + one.origin() + "," + two.origin();
    }

    private List<String> cloudflareSettings() {
        return List.of(
                "oks.delivery.public-base-url=https://oks.example",
                "oks.delivery.cloudflare.zone-id=" + ZONE,
                "oks.delivery.cloudflare.api-token=" + TOKEN,
                "oks.delivery.cloudflare.api-url=" + cloudflare.origin() + "/client/v4");
    }

    private void run(List<String> settings, Consumer<RefreshPagesJobHandler> test) {
        new ApplicationContextRunner()
                .withUserConfiguration(DeliveryModule.class)
                .withBean(BackgroundJobs.class, () -> mock(BackgroundJobs.class))
                .withBean(JsonMapper.class, () -> json)
                .withPropertyValues("spring.profiles.active=worker", "oks.delivery.read-timeout=500ms")
                .withPropertyValues(settings.toArray(String[]::new))
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    test.accept(context.getBean(RefreshPagesJobHandler.class));
                });
    }
}
