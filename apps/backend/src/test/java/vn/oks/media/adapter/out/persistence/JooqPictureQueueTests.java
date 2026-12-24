package vn.oks.media.adapter.out.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;
import static vn.oks.jooq.media.Tables.ASSETS;
import static vn.oks.jooq.media.Tables.SOURCES;
import static vn.oks.jooq.media.Tables.UNANNOUNCED;
import static vn.oks.media.MediaTestData.asset;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;
import org.jooq.DSLContext;
import org.jooq.Query;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import vn.oks.jooq.media.tables.records.SourcesRecord;
import vn.oks.media.MediaStorageTest;
import vn.oks.media.MediaTestData;
import vn.oks.media.SettableClock;
import vn.oks.media.application.ClaimedSource;
import vn.oks.media.application.SourceProblem;
import vn.oks.media.application.port.out.PictureQueue;
import vn.oks.media.domain.Asset;
import vn.oks.platform.persistence.Utc;

/** The queue with real transactions, because leases and row locks are what it is made of. */
@MediaStorageTest
class JooqPictureQueueTests {

    private static final String A = "https://source.example/a.jpg";
    private static final String B = "https://source.example/b.jpg";
    private static final String C = "https://source.example/c.jpg";
    private static final Duration LEASE = Duration.ofMinutes(5);

    @Autowired
    private PictureQueue queue;

    @Autowired
    private MediaTestData data;

    @Autowired
    private SettableClock clock;

    @Autowired
    private DSLContext dsl;

    @Autowired
    private PlatformTransactionManager transactions;

    private TransactionTemplate tx;

    @BeforeEach
    void anEmptyQueue() {
        tx = new TransactionTemplate(transactions);
        data.clear();
    }

    @Test
    void anAddressIsNewOnce() {
        assertThat(register(B, A, B)).containsExactlyInAnyOrder(A, B);
        assertThat(register(A, C)).containsExactly(C);
        assertThat(register(A, B, C)).isEmpty();
        assertThat(register()).isEmpty();

        assertThat(data.count("sources")).isEqualTo(3);
    }

    @Test
    void ofTwoWhoAddTheSameAddressAtOnceOneDoes() throws Exception {
        whileUncommitted(
                () -> assertThat(queue.register(List.of(A))).containsExactly(A),
                () -> assertThat(queue.register(List.of(A))).isEmpty());

        assertThat(data.count("sources")).isOne();
    }

    /**
     * Both have to get past an address that a third one is about to give up. In the order they were given, each would have
     * added one by then that the other still wants.
     */
    @Test
    void twoWhoAddTheSameAddressesInAnotherOrderDoNotEndInADeadlock() throws Exception {
        List<CompletableFuture<List<String>>> both = tx.execute(status -> {
            queue.register(List.of(B));
            CompletableFuture<List<String>> one = CompletableFuture.supplyAsync(() -> register(A, B, C));
            awaitWaiting(1);
            CompletableFuture<List<String>> other = CompletableFuture.supplyAsync(() -> register(C, B, A));
            awaitWaiting(2);
            status.setRollbackOnly();
            return List.of(one, other);
        });

        assertThat(both).isNotNull();
        assertThat(both.get(0).get(10, TimeUnit.SECONDS)).containsExactlyInAnyOrder(A, B, C);
        assertThat(both.get(1).get(10, TimeUnit.SECONDS)).isEmpty();
    }

    @Test
    void twoPicturesAreWorkedOnAtOnceAndNoThird() {
        register(A, B, C);

        ClaimedSource first = claimed();
        ClaimedSource second = claimed();

        assertThat(first.url()).isNotEqualTo(second.url());
        assertThat(first.attempts()).isOne();
        assertThat(queue.claim()).isEmpty();

        queue.finish(first, asset('a'));
        assertThat(claimed().url()).isNotIn(first.url(), second.url());
    }

    /** Each of them would see one lease only, its own not counted yet. */
    @Test
    void twoWorkersThatClaimAtOnceDoNotGoOverTheLimit() throws Exception {
        register(A, B, C);
        claimed();
        AtomicReference<Optional<ClaimedSource>> other = new AtomicReference<>();

        whileUncommitted(() -> claimed(), () -> other.set(queue.claim()));

        assertThat(other.get()).isEmpty();
    }

    @Test
    void aLeaseThatHasRunOutIsTakenOver() {
        register(A);
        ClaimedSource first = claimed();

        clock.advance(LEASE.minusSeconds(1));
        assertThat(queue.claim()).isEmpty();
        assertThat(queue.othersAreWorking()).isTrue();

        clock.advance(Duration.ofSeconds(1));
        assertThat(queue.othersAreWorking()).isFalse();
        assertThat(claimed()).isEqualTo(new ClaimedSource(first.id(), A, 2));
    }

    @Test
    void whatHasWaitedLongestComesFirst() {
        register(B);
        clock.advance(Duration.ofSeconds(1));
        register(A);

        assertThat(claimed().url()).isEqualTo(B);
    }

    /** Such as two that stop the worker each time. They would take both leases again and again. */
    @Test
    void picturesNobodyComesBackFromDoNotHoldUpTheOthers() {
        register(A, B);
        claimed();
        claimed();
        clock.advance(Duration.ofSeconds(1));
        register(C);

        clock.advance(LEASE);

        assertThat(claimed().url()).isEqualTo(C);
        assertThat(claimed().url()).isIn(A, B);
    }

    @ParameterizedTest
    @CsvSource({"1, 1", "2, 2", "3, 4", "9, 256", "10, 360", "1000, 360"})
    void aFailedPictureWaitsLongerEachTime(int attempts, int minutes) {
        register(A);
        dsl.update(SOURCES).set(SOURCES.ATTEMPTS, attempts - 1).execute();

        ClaimedSource claimed = claimed();
        assertThat(claimed.attempts()).isEqualTo(attempts);
        queue.retryLater(claimed, "No answer");

        assertThat(source(A).getStatus()).isEqualTo("PENDING");
        assertThat(source(A).getReason()).isEqualTo("No answer");
        assertThat(queue.othersAreWorking()).isFalse();
        clock.advance(Duration.ofMinutes(minutes).minusSeconds(1));
        assertThat(queue.claim()).isEmpty();
        clock.advance(Duration.ofSeconds(1));
        assertThat(claimed().attempts()).isEqualTo(attempts + 1);
    }

    @Test
    void aFinishedPictureIsReadyAndWaitsToBeAnnounced() {
        register(A, B);
        ClaimedSource claimed = claimed();
        Asset asset = asset('a');

        queue.finish(claimed, asset);

        String other = claimed.url().equals(A) ? B : A;
        assertThat(ready(A, B, C)).isEqualTo(Map.of(claimed.url(), asset));
        assertThat(ready(other)).isEmpty();
        assertThat(ready()).isEmpty();
        assertThat(queue.asset(asset.hash())).contains(asset);
        assertThat(queue.asset(asset('b').hash())).isEmpty();
        assertThat(queue.othersAreWorking()).isFalse();
        assertThat(dsl.fetchValues(UNANNOUNCED.SOURCE_ID)).containsExactly(claimed.id());
    }

    /** A worker that was slower than its lease comes back when somebody else has done the work. */
    @Test
    void aReadyPictureStaysAsItIs() {
        register(A);
        ClaimedSource claim = claimed();
        queue.finish(claim, asset('a'));
        dsl.deleteFrom(UNANNOUNCED).execute();
        SourcesRecord before = source(A);
        clock.advance(Duration.ofMinutes(1));

        queue.finish(claim, asset('b'));
        queue.reject(claim, "Too late");
        queue.retryLater(claim, "Too late");

        assertThat(source(A)).isEqualTo(before);
        assertThat(data.count("assets")).isOne();
        assertThat(data.count("unannounced")).isZero();
    }

    /** Its lease has run out and somebody else is at it: that lease stays, and so does the number of fetches at once. */
    @Test
    void aLateWorkerCannotEndTheLeaseOfAnother() {
        register(A);
        ClaimedSource late = claimed();
        clock.advance(LEASE);
        ClaimedSource current = claimed();
        SourcesRecord before = source(A);
        clock.advance(Duration.ofMinutes(1));

        queue.retryLater(late, "Too late");
        queue.reject(late, "Too late");

        assertThat(source(A)).isEqualTo(before);
        assertThat(queue.othersAreWorking()).isTrue();

        queue.reject(current, "Not a picture");
        assertThat(source(A).getStatus()).isEqualTo("REJECTED");
    }

    /** It has to wait for the claim: what it reads before that says the picture is still its own. */
    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void aLateWorkerCannotEndALeaseThatIsJustBeingTaken(boolean rejecting) throws Exception {
        register(A);
        ClaimedSource late = claimed();
        clock.advance(LEASE);

        whileUncommitted(() -> claimed(), () -> {
            if (rejecting) {
                queue.reject(late, "Too late");
            } else {
                queue.retryLater(late, "Too late");
            }
        });

        assertThat(queue.othersAreWorking()).isTrue();
        assertThat(source(A).getStatus()).isEqualTo("PENDING");
        assertThat(source(A).getReason()).isNull();
    }

    /** Nobody has taken over, so what the worker says is the latest there is. */
    @Test
    void aLateWorkerIsHeardWhileThePictureIsStillItsOwn() {
        register(A);
        ClaimedSource late = claimed();
        clock.advance(LEASE.multipliedBy(2));

        queue.retryLater(late, "No answer");

        assertThat(source(A).getReason()).isEqualTo("No answer");
        assertThat(queue.claim()).isEmpty();
    }

    @Test
    void aLateWorkerThatHasThePictureFinishesIt() {
        register(A);
        ClaimedSource late = claimed();
        clock.advance(LEASE);
        ClaimedSource current = claimed();

        queue.finish(late, asset('a'));
        queue.reject(current, "Not a picture");

        assertThat(ready(A)).isEqualTo(Map.of(A, asset('a')));
        assertThat(data.count("unannounced")).isOne();
    }

    /** Having the picture proves the rejection wrong. */
    @Test
    void aPictureRejectedInTheMeantimeIsReadyOnceSomebodyHasIt() {
        register(A);
        ClaimedSource late = claimed();
        clock.advance(LEASE);
        queue.reject(claimed(), "Status 404");

        queue.finish(late, asset('a'));

        assertThat(ready(A)).isEqualTo(Map.of(A, asset('a')));
        assertThat(source(A).getReason()).isNull();
        assertThat(queue.problems()).isEmpty();
        assertThat(data.count("unannounced")).isOne();
    }

    /** The unique index has no room for it, and would fail everything the caller does. */
    @Test
    void anAddressThatIsTooLongIsLeftOut() {
        String vietnamese = "https://source.example/" + "ế".repeat(1900);
        String longest = "https://source.example/" + "a".repeat(2000 - 23);

        assertThat(register(A, vietnamese, longest, longest + "a")).containsExactlyInAnyOrder(A, longest);
        assertThat(register(vietnamese)).isEmpty();

        assertThat(data.count("sources")).isEqualTo(2);
        assertThat(ready(A, vietnamese)).isEmpty();
    }

    @Test
    void theSameContentFromTwoAddressesIsStoredOnce() {
        register(A, B);

        queue.finish(claimed(), asset('a'));
        queue.finish(claimed(), asset('a'));

        assertThat(data.count("assets")).isOne();
        assertThat(data.count("unannounced")).isEqualTo(2);
        assertThat(ready(A, B)).isEqualTo(Map.of(A, asset('a'), B, asset('a')));
    }

    @Test
    void aRejectedPictureIsNotTriedAgainUntilItIsReset() {
        register(A, B);
        ClaimedSource rejected = claimed();
        queue.reject(rejected, "Not a picture");
        ClaimedSource ready = claimed();
        queue.finish(ready, asset('a'));

        clock.advance(Duration.ofDays(30));
        assertThat(queue.claim()).isEmpty();
        assertThat(queue.othersAreWorking()).isFalse();

        assertThat(queue.resetRejected()).isOne();
        assertThat(queue.resetRejected()).isZero();
        assertThat(source(rejected.url()).getReason()).isNull();
        assertThat(claimed()).isEqualTo(new ClaimedSource(rejected.id(), rejected.url(), 1));
        assertThat(source(ready.url()).getStatus()).isEqualTo("READY");
    }

    @Test
    void aPictureIsAProblemOnceItIsRejectedOrHasFailedThreeTimes() {
        register(B);
        failTimes(2);
        assertThat(queue.problems()).isEmpty();

        // The third attempt has not failed yet.
        clock.advance(Duration.ofHours(6));
        ClaimedSource third = claimed();
        assertThat(queue.problems()).isEmpty();
        queue.retryLater(third, "Status 503");
        SourceProblem failing = new SourceProblem(B, false, 3, "Status 503");
        assertThat(queue.problems()).containsExactly(failing);

        register(A);
        queue.reject(claimed(), "Not a picture");
        assertThat(queue.problems()).containsExactly(new SourceProblem(A, true, 1, "Not a picture"), failing);
    }

    /** A picture that stops the worker each time: nobody was left to say why. */
    @Test
    void aPictureNobodyComesBackFromIsAProblemToo() {
        register(A);
        for (int i = 0; i < 3; i++) {
            claimed();
            clock.advance(LEASE);
        }

        assertThat(queue.problems()).singleElement().satisfies(problem -> {
            assertThat(problem.attempts()).isEqualTo(3);
            assertThat(problem.reason()).isNotBlank();
        });
    }

    /** The page is stored before the picture is ready, so the announcement that follows finds it. */
    @Test
    void aPictureBecomesReadyOnlyAfterThePageThatSawItPending() throws Exception {
        register(A);
        ClaimedSource claim = claimed();

        whileUncommitted(() -> assertThat(queue.ready(List.of(A))).isEmpty(), () -> queue.finish(claim, asset('a')));

        assertThat(ready(A)).containsKey(A);
    }

    /** The other way round: whoever had to wait for the row must see the asset that came with it. */
    @Test
    void aPageThatWaitsForAPictureGetsIt() throws Exception {
        register(A);
        ClaimedSource claim = claimed();
        AtomicReference<Map<String, Asset>> seen = new AtomicReference<>();

        whileUncommitted(() -> queue.finish(claim, asset('a')), () -> seen.set(queue.ready(List.of(A))));

        assertThat(seen.get()).isEqualTo(Map.of(A, asset('a')));
    }

    @Test
    void claimingTakesAnotherPictureInsteadOfWaitingForAPage() {
        register(A);
        clock.advance(Duration.ofSeconds(1));
        register(B);

        tx.executeWithoutResult(status -> {
            queue.ready(List.of(A));
            assertThat(elsewhere(queue::claim)).map(ClaimedSource::url).contains(B);
            assertThat(elsewhere(queue::claim)).isEmpty();
        });

        assertThat(claimed().url()).isEqualTo(A);
    }

    @Test
    void registeringAndReadingNeedTheTransactionOfTheCaller() {
        assertThatThrownBy(() -> queue.register(List.of(A))).isInstanceOf(IllegalTransactionStateException.class);
        assertThatThrownBy(() -> queue.ready(List.of(A))).isInstanceOf(IllegalTransactionStateException.class);
    }

    /** The one that has been ready longest comes first, not the one that was registered first. */
    @Test
    void readyPicturesAreAnnouncedOldestFirstAndThenForgotten() {
        register(A, B, C);
        ClaimedSource first = claimed();
        ClaimedSource second = claimed();
        queue.finish(second, asset('a'));
        clock.advance(Duration.ofSeconds(1));
        queue.finish(first, asset('b'));

        assertThat(unannounced())
                .containsExactly(Map.entry(second.id(), second.url()), Map.entry(first.id(), first.url()));
        assertThat(queue.unannounced(1, Set.of())).containsOnlyKeys(second.id());
        assertThat(queue.unannounced(1, Set.of(second.id()))).containsOnlyKeys(first.id());

        assertThat(announced(second.id())).containsExactly(second.id());
        assertThat(unannounced()).containsOnlyKeys(first.id());
        assertThat(announced()).isEmpty();
        assertThat(announced(second.id(), first.id())).containsExactly(first.id());
        assertThat(unannounced()).isEmpty();
    }

    @Test
    void whoeverAnnouncesAtTheSameTimeWaitsAndFindsNothingLeft() throws Exception {
        register(A);
        ClaimedSource claimed = claimed();
        queue.finish(claimed, asset('a'));

        whileUncommitted(
                () -> assertThat(queue.announced(Set.of(claimed.id()))).containsExactly(claimed.id()),
                () -> assertThat(queue.announced(Set.of(claimed.id()))).isEmpty());
    }

    /** Even with other pictures: the listeners of both could want the same products, in another order. */
    @Test
    void oneAnnouncesAtATime() throws Exception {
        register(A, B);
        ClaimedSource one = claimed();
        ClaimedSource other = claimed();
        queue.finish(one, asset('a'));
        queue.finish(other, asset('a'));

        whileUncommitted(
                () -> queue.announced(Set.of(one.id())),
                () -> assertThat(queue.announced(Set.of(other.id()))).containsExactly(other.id()));
    }

    /** Building a page holds products and then pictures; a listener asks for products. */
    @Test
    void announcingLocksNoPicture() {
        register(A);
        queue.finish(claimed(), asset('a'));

        tx.executeWithoutResult(status -> {
            assertThat(queue.announced(unannounced().keySet())).hasSize(1);

            assertThat(elsewhere(() ->
                            dsl.selectFrom(SOURCES).forUpdate().skipLocked().fetch()))
                    .hasSize(1);
        });
    }

    @Test
    void aPictureIsDueUntilSomebodyHasItOrItHasToWait() {
        assertThat(queue.anyDue()).isFalse();
        register(A);
        assertThat(queue.anyDue()).isTrue();

        ClaimedSource claimed = claimed();
        assertThat(queue.anyDue()).isFalse();

        queue.retryLater(claimed, "No answer");
        assertThat(queue.anyDue()).isFalse();
        clock.advance(Duration.ofMinutes(1));
        assertThat(queue.anyDue()).isTrue();

        queue.reject(claimed(), "Not a picture");
        assertThat(queue.anyDue()).isFalse();
    }

    @Test
    void announcingNeedsATransaction() {
        assertThatThrownBy(() -> queue.announced(List.of())).isInstanceOf(IllegalTransactionStateException.class);
    }

    /** It would hold on to every row it has changed. */
    @Test
    void resettingRefusesATransaction() {
        assertThatThrownBy(() -> tx.execute(status -> queue.resetRejected()))
                .isInstanceOf(IllegalTransactionStateException.class);
    }

    @Test
    void theDatabaseRefusesWhatMakesNoSense() {
        register(A);
        queue.finish(claimed(), asset('a'));

        assertRefused(dsl.update(SOURCES).set(SOURCES.LEASED_UNTIL, Utc.now(clock)));
        assertRefused(dsl.update(ASSETS).set(ASSETS.WIDTH, 0));
        assertRefused(dsl.update(ASSETS).set(ASSETS.HEIGHT, 0));
        assertRefused(dsl.update(ASSETS).set(ASSETS.FALLBACK_WIDTH, 0));
        assertRefused(dsl.update(ASSETS).set(ASSETS.WIDTHS, new Integer[0]));
    }

    private static void assertRefused(Query change) {
        assertThatThrownBy(change::execute).isInstanceOf(DataIntegrityViolationException.class);
    }

    /** Until that many sessions wait for a lock of another one. */
    private void awaitWaiting(int sessions) {
        await().atMost(Duration.ofSeconds(10))
                .until(() -> dsl.fetchSingle(
                                "select count(*) from pg_stat_activity where cardinality(pg_blocking_pids(pid)) > 0")
                        .get(0, Integer.class)
                        .equals(sessions));
    }

    private void failTimes(int times) {
        for (int i = 0; i < times; i++) {
            clock.advance(Duration.ofHours(6));
            queue.retryLater(claimed(), "Status 503");
        }
    }

    private List<String> register(String... urls) {
        List<String> added = tx.execute(status -> queue.register(List.of(urls)));
        assertThat(added).isNotNull();
        return added;
    }

    private Map<String, Asset> ready(String... urls) {
        Map<String, Asset> ready = tx.execute(status -> queue.ready(List.of(urls)));
        assertThat(ready).isNotNull();
        return ready;
    }

    private Map<UUID, String> unannounced() {
        return queue.unannounced(10, Set.of());
    }

    private Set<UUID> announced(UUID... ids) {
        Set<UUID> announced = tx.execute(status -> queue.announced(List.of(ids)));
        assertThat(announced).isNotNull();
        return announced;
    }

    private ClaimedSource claimed() {
        return queue.claim().orElseThrow();
    }

    private SourcesRecord source(String url) {
        return dsl.fetchSingle(SOURCES, SOURCES.URL.eq(url));
    }

    /** On another connection, without waiting for the transaction of this one. */
    private static <T> T elsewhere(Supplier<T> call) {
        return CompletableFuture.supplyAsync(call)
                .orTimeout(10, TimeUnit.SECONDS)
                .join();
    }

    /** Runs {@code second} in a transaction of another thread, which has to wait for the one of {@code first} to commit. */
    private void whileUncommitted(Runnable first, Runnable second) throws Exception {
        CompletableFuture<Void> other = tx.execute(status -> {
            first.run();
            int session = dsl.fetchSingle("select pg_backend_pid()").get(0, Integer.class);
            CompletableFuture<Void> running =
                    CompletableFuture.runAsync(() -> tx.executeWithoutResult(inner -> second.run()));
            await().atMost(Duration.ofSeconds(10)).until(() -> running.isDone() || isWaitedFor(session));
            assertThat(running).isNotDone();
            return running;
        });
        assertThat(other).isNotNull();
        other.get(10, TimeUnit.SECONDS);
    }

    /** PostgreSQL itself says that another session is blocked by this one. */
    private boolean isWaitedFor(int session) {
        return dsl.fetchSingle(
                        "select exists(select 1 from pg_stat_activity where ? = any(pg_blocking_pids(pid)))", session)
                .get(0, Boolean.class);
    }
}
