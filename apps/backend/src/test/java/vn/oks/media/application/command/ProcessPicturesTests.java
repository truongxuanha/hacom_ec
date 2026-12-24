package vn.oks.media.application.command;

import static java.nio.charset.StandardCharsets.ISO_8859_1;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

import com.zaxxer.hikari.HikariDataSource;
import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.stream.IntStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import vn.oks.media.FakePictureSource;
import vn.oks.media.MediaStorageTest;
import vn.oks.media.MediaTestData;
import vn.oks.media.ReadyListener;
import vn.oks.media.SettableClock;
import vn.oks.media.application.ClaimedSource;
import vn.oks.media.application.RejectedPicture;
import vn.oks.media.application.SourceProblem;
import vn.oks.media.application.UnavailableService;
import vn.oks.media.application.port.out.PictureQueue;
import vn.oks.media.application.port.out.PictureRenderer;
import vn.oks.media.application.port.out.PictureStore;
import vn.oks.media.domain.Asset;
import vn.oks.media.domain.ContentHash;
import vn.oks.platform.security.Sha256;
import vn.oks.shared.jobs.BackgroundJobs;

/** One pass of a worker with the real queue. The servers around it are fakes. */
@MediaStorageTest(roles = "worker")
@Import({
    FakePictureSource.class,
    ReadyListener.class,
    ProcessPicturesTests.FakeStore.class,
    ProcessPicturesTests.FakeRenderer.class
})
@ExtendWith(OutputCaptureExtension.class)
class ProcessPicturesTests {

    private static final String A = "https://source.example/a.jpg";
    private static final String B = "https://source.example/b.jpg";
    private static final String C = "https://source.example/c.jpg";
    private static final String ORIGINAL = "https://bizweb.dktcdn.net/100/p.jpg";
    private static final String THUMBNAIL = "https://bizweb.dktcdn.net/thumb/grande/100/p.jpg";
    private static final String PASS = "ProcessPictures ";

    @Autowired
    private ProcessPictures processPictures;

    @Autowired
    private ProcessPicture processPicture;

    @Autowired
    private AnnouncePictures announcePictures;

    @Autowired
    private AnnounceTogether announceTogether;

    @Autowired
    private RetryRejectedPictures retryRejected;

    @Autowired
    private BackgroundJobs jobs;

    @Autowired
    private PictureQueue queue;

    @Autowired
    private FakePictureSource source;

    @Autowired
    private FakeStore store;

    @Autowired
    private FakeRenderer renderer;

    @Autowired
    private ReadyListener listener;

    @Autowired
    private MediaTestData data;

    @Autowired
    private SettableClock clock;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private HikariDataSource connections;

    @Autowired
    private PlatformTransactionManager transactions;

    private TransactionTemplate tx;

    @BeforeEach
    void startOver() {
        tx = new TransactionTemplate(transactions);
        data.clear();
        source.reset();
        store.reset();
        renderer.reset();
        listener.reset();
    }

    @AfterEach
    void leaveNoJobs() {
        data.clear();
    }

    /** The schedule comes every five minutes, so it is said once. */
    @ParameterizedTest
    @ValueSource(strings = {"source", "store", "renderer"})
    void withoutOneOfTheServicesNothingIsClaimed(String missing, CapturedOutput output) {
        register(A);
        switch (missing) {
            case "source" -> source.setConfigured(false);
            case "store" -> store.configured = false;
            default -> renderer.configured = false;
        }
        ProcessPictures justStarted =
                new ProcessPictures(source, store, renderer, queue, processPicture, announcePictures, jobs, clock);

        justStarted.execute();
        justStarted.execute();

        assertThat(linesOfPasses(output)).singleElement().asString().contains("INFO", "No pictures are fetched");
        assertThat(source.asked()).isEmpty();
        assertThat(queue.claim()).map(ClaimedSource::attempts).contains(1);
    }

    @Test
    void everythingThatIsDueIsDoneAndAnnouncedOnce(CapturedOutput output) {
        String[] urls = IntStream.range(0, 5)
                .mapToObj(number -> "https://source.example/" + number + ".gif")
                .toArray(String[]::new);
        register(urls);
        for (String url : urls) {
            source.put(url, () -> gif(300, 200, url));
        }

        processPictures.execute();

        assertThat(ready(urls)).containsOnlyKeys(urls);
        assertThat(listener.heard()).containsExactly(Set.of(urls));
        assertThat(data.count("unannounced")).isZero();
        assertThat(data.jobs()).isZero();
        assertThat(linesOfPasses(output))
                .singleElement()
                .asString()
                .contains("5 ready", "0 rejected", "0 to be tried again");
    }

    @Test
    void aPassWithNothingToDoSaysNothing(CapturedOutput output) {
        processPictures.execute();

        assertThat(linesOfPasses(output)).isEmpty();
        assertThat(listener.heard()).isEmpty();
        assertThat(data.jobs()).isZero();
    }

    /** The size comes from the widest AVIF, which is the right way up; the header may be of a picture on its side. */
    @Test
    void theSizesAreMadeAndStoredBeforeThePictureIsReady() {
        register(A);
        byte[] file = gif(500, 1000, "");
        source.put(A, () -> file);
        renderer.width = 1000;
        renderer.height = 500;
        List<Integer> readyMeanwhile = new ArrayList<>();
        store.before = () -> readyMeanwhile.add(data.count("assets"));

        processPictures.execute();

        ContentHash hash = new ContentHash(Sha256.hex(file));
        assertThat(ready(A))
                .isEqualTo(Map.of(A, new Asset(hash, 1000, 500, List.of(160, 320, 480, 640, 960, 1000), 1000)));
        assertThat(store.files.getFirst()).isEqualTo("original " + hash + " image/gif");
        assertThat(store.files.subList(1, store.files.size()))
                .containsExactlyInAnyOrder(
                        "i/" + hash + "/1000.jpg image/jpeg",
                        "i/" + hash + "/160.avif image/avif",
                        "i/" + hash + "/320.avif image/avif",
                        "i/" + hash + "/480.avif image/avif",
                        "i/" + hash + "/640.avif image/avif",
                        "i/" + hash + "/960.avif image/avif",
                        "i/" + hash + "/1000.avif image/avif");
        assertThat(renderer.asked)
                .containsExactlyInAnyOrder(
                        "JPEG 1200", "AVIF 1280", "AVIF 160", "AVIF 320", "AVIF 480", "AVIF 640", "AVIF 960");
        assertThat(readyMeanwhile).hasSize(8).containsOnly(0);
    }

    /** The JPEG is narrower than the widest AVIF then. */
    @Test
    void aWidePictureIsMadeSmaller() {
        register(A);
        byte[] file = gif(4000, 2000, "");
        source.put(A, () -> file);
        renderer.width = 4000;
        renderer.height = 2000;

        processPictures.execute();

        ContentHash hash = new ContentHash(Sha256.hex(file));
        assertThat(ready(A))
                .isEqualTo(Map.of(A, new Asset(hash, 1280, 640, List.of(160, 320, 480, 640, 960, 1280), 1200)));
        assertThat(renderer.asked)
                .containsExactlyInAnyOrder(
                        "JPEG 1200", "AVIF 1280", "AVIF 160", "AVIF 320", "AVIF 480", "AVIF 640", "AVIF 960");
        assertThat(store.files)
                .hasSize(8)
                .contains("i/" + hash + "/1200.jpg image/jpeg", "i/" + hash + "/1280.avif image/avif");
    }

    @Test
    void aPictureAsWideAsTheNarrowestSizeHasOnlyThatOne() {
        register(A);
        byte[] file = gif(160, 80, "");
        source.put(A, () -> file);
        renderer.width = 160;
        renderer.height = 80;

        processPictures.execute();

        assertThat(ready(A))
                .isEqualTo(Map.of(A, new Asset(new ContentHash(Sha256.hex(file)), 160, 80, List.of(160), 160)));
        assertThat(renderer.asked).containsExactly("JPEG 1200", "AVIF 1280");
        assertThat(store.files).hasSize(3);
    }

    /** The other server can take half a minute. */
    @Test
    void noConnectionToTheDatabaseIsHeldMeanwhile() {
        register(A);
        List<Integer> held = new CopyOnWriteArrayList<>();
        Runnable count = () -> held.add(connections.getHikariPoolMXBean().getActiveConnections());
        source.put(A, () -> {
            count.run();
            return gif(100, 100, A);
        });
        store.before = count;
        renderer.before = count;

        processPictures.execute();

        // One fetch, JPEG and AVIF, and the original with them.
        assertThat(held).hasSize(6).containsOnly(0);
    }

    @Test
    void contentThatIsThereAlreadyIsNotMadeAgain() {
        register(A, B);
        source.put(A, () -> gif(300, 200, "same"));
        source.put(B, () -> gif(300, 200, "same"));

        processPictures.execute();

        assertThat(ready(A, B)).containsOnlyKeys(A, B);
        assertThat(data.count("assets")).isOne();
        assertThat(store.files).hasSize(3).doesNotHaveDuplicates();
        assertThat(renderer.asked).containsExactly("JPEG 1200", "AVIF 1280");
    }

    @Test
    void aFailureThatMayPassDoesNotStopTheNextPicture(CapturedOutput output) {
        registerInOrder(A, B);
        source.put(A, () -> {
            throw new IOException("status 503");
        });
        source.put(B, () -> gif(300, 200, B));

        processPictures.execute();

        assertThat(ready(A, B)).containsOnlyKeys(B);
        assertThat(reasonOf(A)).isEqualTo("Failed this time: status 503");
        assertThat(statusOf(A)).isEqualTo("PENDING");
        assertThat(queue.claim()).isEmpty();
        assertThat(listener.heard()).containsExactly(Set.of(B));
        assertThat(linesOfPasses(output)).singleElement().asString().contains("1 ready", "1 to be tried again");
    }

    @Test
    void anUnexpectedErrorIsAFailureOfThisPictureOnly(CapturedOutput output) {
        String forging = "https://source.example/a.jpg\nFORGED";
        registerInOrder(forging, B);
        source.put(forging, () -> {
            throw new IllegalStateException("internal text");
        });
        source.put(B, () -> gif(300, 200, B));

        processPictures.execute();

        assertThat(ready(B)).containsOnlyKeys(B);
        assertThat(reasonOf(forging)).isEqualTo("Unexpected error (IllegalStateException)");
        assertThat(output.getAll().lines().filter(line -> line.contains("https://source.example/a.jpg FORGED")))
                .hasSize(1);
    }

    @Test
    void aServiceThatIsDownEndsThePass(CapturedOutput output) {
        registerInOrder(A, B, C);
        source.put(A, () -> gif(300, 200, A));
        source.put(B, () -> gif(300, 200, B));
        source.put(C, () -> gif(300, 200, C));
        store.before = () -> {
            if (source.asked().contains(B)) {
                throw new UnavailableService("Object storage: status 503");
            }
        };

        processPictures.execute();

        assertThat(source.asked()).containsExactly(A, B);
        assertThat(reasonOf(B)).isEqualTo("Object storage: status 503");
        assertThat(statusOf(B)).isEqualTo("PENDING");
        assertThat(listener.heard()).containsExactly(Set.of(A));
        assertThat(data.jobs()).isZero();
        assertThat(linesOfPasses(output))
                .singleElement()
                .asString()
                .contains("1 ready", "1 to be tried again", "Object storage: status 503");
    }

    /** Even in a pass that is out of time: the schedule starts the next one. */
    @Test
    void aServiceThatIsDownAfterTheTimeIsUpBringsNoJob() {
        registerInOrder(A, B);
        source.put(A, () -> {
            clock.advance(Duration.ofSeconds(31));
            throw new UnavailableService("imgproxy: status 504");
        });

        processPictures.execute();

        assertThat(queue.anyDue()).isTrue();
        assertThat(data.jobs()).isZero();
    }

    /** Somebody else is at work, but there may be thousands left, and the pages should not wait for the last one. */
    @Test
    void afterThirtySecondsTheRestIsLeftToANewJob(CapturedOutput output) {
        registerInOrder(C, A, B);
        ClaimedSource ofAnother = queue.claim().orElseThrow();
        assertThat(ofAnother.url()).isEqualTo(C);
        source.put(A, () -> {
            clock.advance(Duration.ofSeconds(30));
            return gif(300, 200, A);
        });

        processPictures.execute();

        assertThat(source.asked()).containsExactly(A);
        assertThat(listener.heard()).containsExactly(Set.of(A));
        assertThat(data.jobs()).isOne();
        assertThat(linesOfPasses(output)).singleElement().asString().contains("1 ready", "30 s");
    }

    @Test
    void withinThirtySecondsThePassGoesOn() {
        registerInOrder(A, B);
        source.put(A, () -> {
            clock.advance(Duration.ofSeconds(29));
            return gif(300, 200, A);
        });
        source.put(B, () -> gif(300, 200, B));

        processPictures.execute();

        assertThat(listener.heard()).containsExactly(Set.of(A, B));
        assertThat(data.jobs()).isZero();
    }

    @Test
    void afterThirtySecondsWithNothingLeftThereIsNoNewJob() {
        register(A);
        source.put(A, () -> {
            clock.advance(Duration.ofSeconds(40));
            return gif(300, 200, A);
        });

        processPictures.execute();

        assertThat(listener.heard()).containsExactly(Set.of(A));
        assertThat(data.jobs()).isZero();
    }

    @Test
    void whoeverIsStillAtWorkAnnouncesForTheOthers() {
        registerInOrder(A, B);
        source.put(B, () -> gif(300, 200, B));
        ClaimedSource ofAnother = queue.claim().orElseThrow();
        assertThat(ofAnother.url()).isEqualTo(A);

        processPictures.execute();
        assertThat(ready(B)).containsOnlyKeys(B);
        assertThat(listener.heard()).isEmpty();

        queue.finish(ofAnother, MediaTestData.asset('a'));
        processPictures.execute();
        assertThat(listener.heard()).containsExactly(Set.of(A, B));
    }

    /** The pass ends normally: a job that failed would keep the schedule waiting for its next attempt, for hours. */
    @Test
    void whenAListenerFailsThePictureStaysReadyAndIsAnnouncedAgain(CapturedOutput output) {
        register(A);
        source.put(A, () -> gif(300, 200, A));
        listener.first(addresses -> {
            throw new IllegalStateException("the listener fails");
        });

        processPictures.execute();

        assertThat(ready(A)).containsOnlyKeys(A);
        assertThat(data.count("unannounced")).isOne();
        assertThat(errors(output)).singleElement().asString().contains("1 ", A);
        assertThat(output).contains("the listener fails");

        listener.reset();
        processPictures.execute();
        assertThat(listener.heard()).containsExactly(Set.of(A));
        assertThat(data.count("unannounced")).isZero();
        assertThat(source.asked()).containsExactly(A);
    }

    @Test
    void aListenerThatFailsDoesNotKeepTheRestOfTheQueueWaiting() {
        registerInOrder(A, B);
        source.put(A, () -> {
            clock.advance(Duration.ofSeconds(30));
            return gif(300, 200, A);
        });
        List<Integer> jobsBefore = new ArrayList<>();
        listener.first(addresses -> {
            jobsBefore.add(data.jobs());
            throw new IllegalStateException("the listener fails");
        });

        processPictures.execute();

        assertThat(source.asked()).containsExactly(A);
        // Together, and then on its own.
        assertThat(jobsBefore).containsExactly(1, 1);
        assertThat(data.jobs()).isOne();
        assertThat(data.count("unannounced")).isOne();
    }

    @Test
    void onePictureAListenerFailsForDoesNotHoldBackTheOthers(CapturedOutput output) {
        String[] urls = IntStream.range(0, 5)
                .mapToObj(number -> "https://source.example/" + number)
                .toArray(String[]::new);
        finished(urls);
        String bad = urls[2];
        listener.first(failingFor(Set.of(bad)));

        processPictures.execute();

        assertThat(listener.heard())
                .containsExactlyInAnyOrder(Set.of(urls[0]), Set.of(urls[1]), Set.of(urls[3]), Set.of(urls[4]));
        assertThat(data.count("unannounced")).isOne();
        assertThat(errors(output)).singleElement().asString().contains("1 ", bad);

        listener.reset();
        processPictures.execute();
        assertThat(listener.heard()).containsExactly(Set.of(bad));
        assertThat(data.count("unannounced")).isZero();
    }

    /** They are left out of the next batch, which would have them again and again otherwise. */
    @Test
    void failuresDoNotKeepTheNextBatchWaiting(CapturedOutput output) {
        Set<String> bad = Set.of(finishedMany("bad", 5));
        clock.advance(Duration.ofSeconds(1));
        String[] good = finishedMany("good", 500);
        listener.first(failingFor(bad));

        assertTimeoutPreemptively(Duration.ofSeconds(60), () -> announcePictures.execute());

        assertThat(listener.heard().stream().flatMap(Set::stream)).containsExactlyInAnyOrder(good);
        assertThat(data.count("unannounced")).isEqualTo(5);
        assertThat(errors(output)).singleElement().asString().contains("5 pictures");
    }

    /** Whoever has finished it announces it. Otherwise the pages of a product would be built once for each of its pictures. */
    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void whatBecomesReadyMeanwhileIsLeftToTheOthers(boolean failing) {
        finished(A, B);
        register(C);
        AtomicBoolean told = new AtomicBoolean();
        listener.first(addresses -> {
            if (!told.getAndSet(true)) {
                CompletableFuture.runAsync(() -> queue.finish(queue.claim().orElseThrow(), MediaTestData.asset('a')))
                        .orTimeout(10, TimeUnit.SECONDS)
                        .join();
                if (failing) {
                    throw new IllegalStateException("only this time");
                }
            }
        });

        announcePictures.execute();

        assertThat(listener.heard().stream().flatMap(Set::stream)).containsExactlyInAnyOrder(A, B);
        assertThat(data.count("unannounced")).isOne();
    }

    /** Several passes would wait for each other, and nothing else would be done meanwhile. */
    @Test
    void aListenerThatAlwaysFailsIsNotAskedForEveryPicture(CapturedOutput output) {
        finishedMany("picture", 100);
        List<Integer> asked = new ArrayList<>();
        listener.first(addresses -> {
            asked.add(addresses.size());
            throw new IllegalStateException("the listener fails");
        });

        announcePictures.execute();

        assertThat(asked).hasSize(21).startsWith(100, 1);
        assertThat(asked.subList(1, 21)).containsOnly(1);
        assertThat(data.count("unannounced")).isEqualTo(100);
        assertThat(errors(output)).singleElement().asString().contains("20 pictures", "given up");
    }

    @Test
    void picturesThatAlwaysFailAreNotAlwaysTheFirstToBeTried() {
        Set<String> bad = Set.of(finishedMany("bad", 20));
        clock.advance(Duration.ofSeconds(1));
        String[] good = finishedMany("good", 20);
        listener.first(failingFor(bad));
        List<Consumer<List<UUID>>> orders = new ArrayList<>(List.of(ids -> {}, Collections::reverse));
        AnnouncePictures inThisOrder = new AnnouncePictures(
                queue, announceTogether, ids -> orders.removeFirst().accept(ids));

        // Oldest first: all the bad ones, and then it gives up.
        inThisOrder.execute();
        assertThat(listener.heard()).isEmpty();

        inThisOrder.execute();
        assertThat(listener.heard().stream().flatMap(Set::stream)).containsExactlyInAnyOrder(good);
        assertThat(data.count("unannounced")).isEqualTo(20);
    }

    /** By itself the order is another one each time. That the first 20 of 40 are the bad ones is next to impossible. */
    @Test
    void theGoodOnesBehindManyBadOnesAreAnnounced() {
        Set<String> bad = Set.of(finishedMany("bad", 20));
        clock.advance(Duration.ofSeconds(1));
        String[] good = finishedMany("good", 20);
        listener.first(failingFor(bad));

        for (int pass = 0; pass < 3; pass++) {
            announcePictures.execute();
        }

        assertThat(listener.heard().stream().flatMap(Set::stream)).containsExactlyInAnyOrder(good);
        assertThat(data.count("unannounced")).isEqualTo(20);
    }

    /** It announces one of them after the first has failed with all of them, and before that one gets to it. */
    @Test
    void whatAnotherWorkerHasAnnouncedMeanwhileIsNotAnnouncedAgain() throws Exception {
        finished(A, B, C);
        List<Set<String>> tried = new CopyOnWriteArrayList<>();
        AtomicReference<CompletableFuture<Void>> other = new AtomicReference<>();
        listener.first(addresses -> {
            tried.add(addresses);
            if (tried.size() == 1) {
                // It has read the list and waits for the lock, which it gets as soon as this fails.
                other.set(CompletableFuture.runAsync(processPictures::execute));
                awaitWaitingForThisSession();
                throw new IllegalStateException("only this time");
            }
        });

        processPictures.execute();
        other.get().get(10, TimeUnit.SECONDS);

        assertThat(listener.heard().stream().flatMap(Set::stream)).containsExactlyInAnyOrder(A, B, C);
        assertThat(data.count("unannounced")).isZero();
    }

    /** Each of the others would wait for a connection as well, and that takes half a minute. */
    @Test
    void withoutTheDatabaseTheAnnouncementIsGivenUpAtOnce(CapturedOutput output) {
        finished(A, B, C);
        List<Map<UUID, String>> tried = new ArrayList<>();
        AnnounceTogether withoutDatabase = new AnnounceTogether(queue, event -> {}) {
            @Override
            public void execute(Map<UUID, String> pictures) {
                tried.add(pictures);
                throw new CannotCreateTransactionException("no connection");
            }
        };
        ProcessPictures pass = new ProcessPictures(
                source,
                store,
                renderer,
                queue,
                processPicture,
                new AnnouncePictures(queue, withoutDatabase),
                jobs,
                clock);

        pass.execute();

        assertThat(tried).hasSize(1);
        assertThat(data.count("unannounced")).isEqualTo(3);
        assertThat(errors(output)).hasSize(1);
    }

    @Test
    void noEventHasMoreThanFiveHundredPictures() {
        String[] urls = IntStream.range(0, 501)
                .mapToObj(number -> "https://source.example/" + number)
                .toArray(String[]::new);
        finished(urls);

        processPictures.execute();

        assertThat(listener.heard()).extracting(Set::size).containsExactly(500, 1);
        assertThat(listener.heard().stream().flatMap(Set::stream)).containsExactlyInAnyOrder(urls);
        assertThat(data.count("unannounced")).isZero();
    }

    /** Both are done with their picture and see nobody else at work. */
    @Test
    void ofTwoThatAnnounceAtOnceOneDoes() throws Exception {
        register(A);
        source.put(A, () -> gif(300, 200, A));
        AtomicReference<CompletableFuture<Void>> other = new AtomicReference<>();
        listener.first(addresses -> {
            other.set(CompletableFuture.runAsync(processPictures::execute));
            awaitWaitingForThisSession();
        });

        processPictures.execute();
        other.get().get(10, TimeUnit.SECONDS);

        assertThat(listener.heard()).containsExactly(Set.of(A));
    }

    /** Whoever asks last whether others are at work must see that they are not. */
    @Test
    void twoWorkersThatEndTogetherAnnounceEachPictureOnce() throws Exception {
        for (int round = 0; round < 25; round++) {
            data.clear();
            listener.reset();
            register(A, B);
            CyclicBarrier bothHaveOne = new CyclicBarrier(2);
            for (String url : List.of(A, B)) {
                source.put(url, () -> {
                    awaitAt(bothHaveOne);
                    return gif(300, 200, url);
                });
            }

            CompletableFuture<Void> other = CompletableFuture.runAsync(processPictures::execute);
            processPictures.execute();
            other.get(30, TimeUnit.SECONDS);

            assertThat(listener.heard().stream().flatMap(Set::stream)).containsExactlyInAnyOrder(A, B);
            assertThat(data.count("unannounced")).isZero();
        }
    }

    @Test
    void withoutTheOriginalTheThumbnailIsTaken() {
        register(THUMBNAIL);
        source.put(THUMBNAIL, () -> gif(300, 200, ""));

        processPictures.execute();

        assertThat(source.asked()).containsExactly(ORIGINAL, THUMBNAIL);
        assertThat(ready(THUMBNAIL)).containsOnlyKeys(THUMBNAIL);
        assertThat(listener.heard()).containsExactly(Set.of(THUMBNAIL));
    }

    /** Some servers answer 200 with a page that says there is nothing. */
    @Test
    void anOriginalThatIsNoPictureLeadsToTheThumbnailToo() {
        register(THUMBNAIL);
        source.put(ORIGINAL, () -> "<html>".getBytes(ISO_8859_1));
        source.put(THUMBNAIL, () -> gif(300, 200, ""));

        processPictures.execute();

        assertThat(ready(THUMBNAIL)).containsOnlyKeys(THUMBNAIL);
    }

    /** The report has the address of the thumbnail, so the reason is about that one. */
    @Test
    void whenBothAreRejectedTheReasonIsTheOneOfTheAddressInTheReport() {
        register(THUMBNAIL);
        source.put(ORIGINAL, () -> {
            throw new RejectedPicture("The file is larger than 20 MB");
        });

        processPictures.execute();

        assertThat(queue.problems())
                .containsExactly(
                        new SourceProblem(THUMBNAIL, true, 1, "There is no picture at this address (status 404)"));
    }

    @Test
    void anOriginalThatFailedThisTimeIsNotReplacedByTheThumbnail() {
        register(THUMBNAIL);
        source.put(ORIGINAL, () -> {
            throw new IOException("status 503");
        });
        source.put(THUMBNAIL, () -> gif(300, 200, ""));

        processPictures.execute();

        assertThat(source.asked()).containsExactly(ORIGINAL);
        assertThat(statusOf(THUMBNAIL)).isEqualTo("PENDING");
    }

    @Test
    void whatIsNoPictureIsRejected(CapturedOutput output) {
        register(A);
        source.put(A, () -> "<svg/>".getBytes(ISO_8859_1));

        processPictures.execute();

        assertThat(queue.problems())
                .containsExactly(new SourceProblem(A, true, 1, "The file is not a JPEG, PNG, WebP or GIF picture"));
        assertThat(store.files).isEmpty();
        assertThat(listener.heard()).isEmpty();
        assertThat(linesOfPasses(output)).singleElement().asString().contains("1 rejected");
    }

    /** The product of the largest sizes does not fit into an int, where it is a negative number. */
    @Test
    void moreThanFiftyMillionPixelsAreRejected() {
        registerInOrder(A, B, C);
        source.put(A, () -> gif(65_535, 65_535, A));
        source.put(B, () -> gif(10_000, 5_001, B));
        source.put(C, () -> gif(10_000, 5_000, C));

        processPictures.execute();

        assertThat(List.of(reasonOf(A), reasonOf(B))).containsOnly("The picture has more than 50 million pixels");
        assertThat(ready(A, B, C)).containsOnlyKeys(C);
    }

    @Test
    void aPictureThatCannotBeRenderedIsRejected() {
        register(A);
        source.put(A, () -> gif(300, 200, A));
        renderer.before = () -> {
            throw new RejectedPicture("The file is damaged, or has too many pixels");
        };

        processPictures.execute();

        assertThat(statusOf(A)).isEqualTo("REJECTED");
        assertThat(reasonOf(A)).isEqualTo("The file is damaged, or has too many pixels");
    }

    @Test
    void rejectedPicturesAreTriedAgainWhenToldTo() {
        register(A);
        processPictures.execute();
        assertThat(statusOf(A)).isEqualTo("REJECTED");
        source.put(A, () -> gif(300, 200, A));

        retryRejected.execute();

        assertThat(data.jobs()).isOne();
        processPictures.execute();
        assertThat(ready(A)).containsOnlyKeys(A);

        data.clear();
        retryRejected.execute();
        assertThat(data.jobs()).isZero();
    }

    /** Ready, and nobody was told. */
    private void finished(String... urls) {
        register(urls);
        for (int i = 0; i < urls.length; i++) {
            queue.finish(queue.claim().orElseThrow(), MediaTestData.asset('a'));
        }
    }

    /** @return their addresses */
    private String[] finishedMany(String name, int pictures) {
        String[] urls = IntStream.range(0, pictures)
                .mapToObj(number -> "https://source.example/" + name + "-" + number)
                .toArray(String[]::new);
        finished(urls);
        return urls;
    }

    private static Consumer<Set<String>> failingFor(Set<String> bad) {
        return addresses -> {
            if (!Collections.disjoint(addresses, bad)) {
                throw new IllegalStateException("the listener fails");
            }
        };
    }

    /** Until somebody else waits for a lock this transaction has. */
    private void awaitWaitingForThisSession() {
        int session = number("select pg_backend_pid()");
        await().atMost(Duration.ofSeconds(10))
                .until(() -> number("select count(*) from pg_stat_activity where " + session
                                + " = any(pg_blocking_pids(pid))")
                        == 1);
    }

    private void register(String... urls) {
        tx.executeWithoutResult(status -> queue.register(List.of(urls)));
    }

    /** The one that has waited longest comes first. */
    private void registerInOrder(String... urls) {
        for (String url : urls) {
            register(url);
            clock.advance(Duration.ofSeconds(1));
        }
    }

    private Map<String, Asset> ready(String... urls) {
        Map<String, Asset> ready = tx.execute(status -> queue.ready(List.of(urls)));
        assertThat(ready).isNotNull();
        return ready;
    }

    private String statusOf(String url) {
        return text("select status from media.sources where url = ?", url);
    }

    private String reasonOf(String url) {
        return text("select coalesce(reason, '') from media.sources where url = ?", url);
    }

    private String text(String sql, String url) {
        return Objects.requireNonNull(jdbc.queryForObject(sql, String.class, url));
    }

    private int number(String sql) {
        return Objects.requireNonNull(jdbc.queryForObject(sql, Integer.class));
    }

    private static List<String> linesOfPasses(CapturedOutput output) {
        return output.getAll().lines().filter(line -> line.contains(PASS)).toList();
    }

    private static List<String> errors(CapturedOutput output) {
        return output.getAll().lines().filter(line -> line.contains(" ERROR ")).toList();
    }

    private static void awaitAt(CyclicBarrier barrier) {
        try {
            barrier.await(10, TimeUnit.SECONDS);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    /** As much of one as is looked at. The text makes one content differ from another. */
    private static byte[] gif(int width, int height, String text) {
        String size = "" + (char) (width & 0xff) + (char) (width >> 8) + (char) (height & 0xff) + (char) (height >> 8);
        return ("GIF89a" + size + text).getBytes(ISO_8859_1);
    }

    @Primary
    static class FakeStore implements PictureStore {

        private final List<String> files = new CopyOnWriteArrayList<>();
        private volatile Runnable before = () -> {};
        private volatile boolean configured = true;

        void reset() {
            files.clear();
            before = () -> {};
            configured = true;
        }

        @Override
        public boolean configured() {
            return configured;
        }

        @Override
        public void storeOriginal(ContentHash hash, byte[] content, String mediaType) {
            before.run();
            files.add("original " + hash + " " + mediaType);
        }

        @Override
        public void publish(String path, byte[] content, String mediaType) {
            before.run();
            files.add(path + " " + mediaType);
        }
    }

    /** Has one picture, of the size the test sets. */
    @Primary
    static class FakeRenderer implements PictureRenderer {

        private final List<String> asked = new CopyOnWriteArrayList<>();
        private volatile Runnable before = () -> {};
        private volatile boolean configured = true;
        private volatile int width;
        private volatile int height;

        void reset() {
            asked.clear();
            before = () -> {};
            configured = true;
            width = 100;
            height = 50;
        }

        @Override
        public boolean configured() {
            return configured;
        }

        @Override
        public Rendered render(ContentHash original, int maxWidth, Format format) {
            before.run();
            asked.add(format + " " + maxWidth);
            int actual = Math.min(maxWidth, width);
            return new Rendered(new byte[] {1}, actual, Math.max(1, height * actual / width));
        }
    }
}
