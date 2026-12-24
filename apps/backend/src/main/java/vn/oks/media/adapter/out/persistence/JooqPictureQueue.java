package vn.oks.media.adapter.out.persistence;

import static java.nio.charset.StandardCharsets.UTF_8;
import static vn.oks.jooq.media.Tables.ASSETS;
import static vn.oks.jooq.media.Tables.SOURCES;
import static vn.oks.jooq.media.Tables.UNANNOUNCED;

import com.github.f4b6a3.uuid.UuidCreator;
import java.time.Clock;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.jooq.Condition;
import org.jooq.DSLContext;
import org.jooq.impl.DSL;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import vn.oks.jooq.media.tables.records.AssetsRecord;
import vn.oks.jooq.media.tables.records.SourcesRecord;
import vn.oks.media.application.ClaimedSource;
import vn.oks.media.application.SourceProblem;
import vn.oks.media.application.port.out.PictureQueue;
import vn.oks.media.domain.Asset;
import vn.oks.media.domain.ContentHash;
import vn.oks.media.domain.SourceStatus;
import vn.oks.platform.persistence.AdvisoryLock;
import vn.oks.platform.persistence.Utc;

@Repository
class JooqPictureQueue implements PictureQueue {

    /** By all workers together: the server the pictures come from is somebody else's. */
    private static final int MAX_LEASES = 2;

    private static final Duration LEASE = Duration.ofMinutes(5);

    private static final Duration LONGEST_WAIT = Duration.ofHours(6);

    /** The index on the addresses takes entries of about 2,700 bytes at most, and fails the statement for a longer one. */
    private static final int MAX_URL_BYTES = 2000;

    /** So many failures are no longer a passing one. */
    private static final int FAILURES_OF_A_PROBLEM = 3;

    /** For a picture whose lease ran out each time: the worker had no chance to say anything. */
    private static final String NO_REASON = "The worker stopped before the picture was done";

    private final DSLContext dsl;
    private final Clock clock;

    JooqPictureQueue(DSLContext dsl, Clock clock) {
        this.dsl = dsl;
        this.clock = clock;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public List<String> register(Collection<String> sourceUrls) {
        OffsetDateTime now = Utc.now(clock);
        // In the same order everywhere: two that add the same addresses wait for each other instead of ending in a
        // deadlock, which could otherwise happen within this one statement.
        List<SourcesRecord> rows = sourceUrls.stream()
                .filter(url -> url.getBytes(UTF_8).length <= MAX_URL_BYTES)
                .distinct()
                .sorted()
                .map(url -> newSource(url, now))
                .toList();
        if (rows.isEmpty()) {
            return List.of();
        }
        return dsl.insertInto(SOURCES)
                .set(rows)
                .onConflict(SOURCES.URL)
                .doNothing()
                .returningResult(SOURCES.URL)
                .fetch(SOURCES.URL);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public Map<String, Asset> ready(Collection<String> sourceUrls) {
        // On its own, before anything is read: a statement that had to wait for a row still sees the other tables
        // as they were when it started, and would miss the asset the row has just got.
        // Not FOR KEY SHARE, which lets an update pass.
        dsl.select(SOURCES.ID)
                .from(SOURCES)
                .where(SOURCES.URL.in(sourceUrls))
                .orderBy(SOURCES.URL)
                .forShare()
                .execute();
        return dsl.select(SOURCES.URL, ASSETS)
                .from(SOURCES)
                .join(ASSETS)
                .on(ASSETS.HASH.eq(SOURCES.ASSET_HASH))
                .where(SOURCES.URL.in(sourceUrls))
                .and(hasStatus(SourceStatus.READY))
                .fetchMap(row -> row.value1(), row -> toDomain(row.value2()));
    }

    @Override
    @Transactional
    public Optional<ClaimedSource> claim() {
        // One at a time: two that count the leases at once would both find room for one more.
        AdvisoryLock.MEDIA_CLAIM.acquire(dsl);
        OffsetDateTime now = Utc.now(clock);
        if (dsl.fetchCount(SOURCES, isLeased(now)) >= MAX_LEASES) {
            return Optional.empty();
        }
        return dsl.selectFrom(SOURCES)
                .where(isDue(now))
                .orderBy(SOURCES.NEXT_ATTEMPT_AT, SOURCES.ID)
                .limit(1)
                .forNoKeyUpdate()
                .skipLocked()
                .fetchOptional()
                .map(row -> lease(row, now));
    }

    @Override
    public Optional<Asset> asset(ContentHash hash) {
        return dsl.selectFrom(ASSETS).where(ASSETS.HASH.eq(hash.value())).fetchOptional(JooqPictureQueue::toDomain);
    }

    @Override
    @Transactional
    public void finish(ClaimedSource claimed, Asset asset) {
        SourcesRecord source = lock(claimed.id());
        if (source.getStatus().equals(SourceStatus.READY.name())) {
            return;
        }
        OffsetDateTime now = Utc.now(clock);
        dsl.insertInto(ASSETS)
                .set(ASSETS.HASH, asset.hash().value())
                .set(ASSETS.WIDTH, asset.width())
                .set(ASSETS.HEIGHT, asset.height())
                .set(ASSETS.WIDTHS, asset.widths().toArray(Integer[]::new))
                .set(ASSETS.FALLBACK_WIDTH, asset.fallbackWidth())
                .set(ASSETS.CREATED_AT, now)
                .onConflict(ASSETS.HASH)
                .doNothing()
                .execute();
        source.setStatus(SourceStatus.READY.name());
        source.setAssetHash(asset.hash().value());
        source.setReason(null);
        release(source, now);
        dsl.insertInto(UNANNOUNCED).set(UNANNOUNCED.SOURCE_ID, claimed.id()).execute();
    }

    @Override
    @Transactional
    public void reject(ClaimedSource claimed, String reason) {
        SourcesRecord source = lock(claimed.id());
        if (isStillOf(claimed, source)) {
            source.setStatus(SourceStatus.REJECTED.name());
            source.setReason(reason);
            release(source, Utc.now(clock));
        }
    }

    @Override
    @Transactional
    public void retryLater(ClaimedSource claimed, String reason) {
        SourcesRecord source = lock(claimed.id());
        if (isStillOf(claimed, source)) {
            OffsetDateTime now = Utc.now(clock);
            source.setNextAttemptAt(now.plus(waitAfter(source.getAttempts())));
            source.setReason(reason);
            release(source, now);
        }
    }

    @Override
    public boolean othersAreWorking() {
        return dsl.fetchExists(SOURCES, isLeased(Utc.now(clock)));
    }

    @Override
    public boolean anyDue() {
        return dsl.fetchExists(SOURCES, isDue(Utc.now(clock)));
    }

    @Override
    public Map<UUID, String> unannounced(int limit, Collection<UUID> except) {
        // A picture that is ready does not change any more, so the last change is when it became ready.
        return dsl.select(UNANNOUNCED.SOURCE_ID, SOURCES.URL)
                .from(UNANNOUNCED)
                .join(SOURCES)
                .on(SOURCES.ID.eq(UNANNOUNCED.SOURCE_ID))
                .where(UNANNOUNCED.SOURCE_ID.ne(DSL.all(except.toArray(UUID[]::new))))
                .orderBy(SOURCES.UPDATED_AT, UNANNOUNCED.SOURCE_ID)
                .limit(limit)
                .fetchMap(UNANNOUNCED.SOURCE_ID, SOURCES.URL);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public Set<UUID> announced(Collection<UUID> sourceIds) {
        // In a statement of its own: the next one sees what the one before us has deleted.
        AdvisoryLock.MEDIA_ANNOUNCE.acquire(dsl);
        return dsl.deleteFrom(UNANNOUNCED)
                .where(UNANNOUNCED.SOURCE_ID.in(sourceIds))
                .returningResult(UNANNOUNCED.SOURCE_ID)
                .fetchSet(UNANNOUNCED.SOURCE_ID);
    }

    /**
     * Refuses a transaction, on purpose: holding on to one row while waiting for the next could end in a deadlock with a
     * transaction that builds many pages and holds the rows of their pictures.
     */
    @Override
    @Transactional(propagation = Propagation.NEVER)
    public int resetRejected() {
        OffsetDateTime now = Utc.now(clock);
        return dsl.select(SOURCES.ID).from(SOURCES).where(hasStatus(SourceStatus.REJECTED)).fetch(SOURCES.ID).stream()
                .mapToInt(id -> dsl.update(SOURCES)
                        .set(SOURCES.STATUS, SourceStatus.PENDING.name())
                        .set(SOURCES.ATTEMPTS, 0)
                        .setNull(SOURCES.REASON)
                        .set(SOURCES.NEXT_ATTEMPT_AT, now)
                        .set(SOURCES.UPDATED_AT, now)
                        .where(SOURCES.ID.eq(id))
                        .and(hasStatus(SourceStatus.REJECTED))
                        .execute())
                .sum();
    }

    @Override
    public List<SourceProblem> problems() {
        // The attempt that is running has not failed.
        Condition failedOften = SOURCES.ATTEMPTS
                .gt(FAILURES_OF_A_PROBLEM)
                .or(SOURCES.ATTEMPTS.eq(FAILURES_OF_A_PROBLEM).and(DSL.not(isLeased(Utc.now(clock)))));
        return dsl.select(SOURCES.URL, SOURCES.STATUS, SOURCES.ATTEMPTS, DSL.coalesce(SOURCES.REASON, NO_REASON))
                .from(SOURCES)
                .where(hasStatus(SourceStatus.REJECTED))
                .or(hasStatus(SourceStatus.PENDING).and(failedOften))
                .orderBy(SOURCES.URL)
                .fetch(row -> new SourceProblem(
                        row.value1(), row.value2().equals(SourceStatus.REJECTED.name()), row.value3(), row.value4()));
    }

    private static SourcesRecord newSource(String url, OffsetDateTime now) {
        SourcesRecord row = new SourcesRecord();
        // UUIDv7: ordered by creation time, which keeps the primary key index compact.
        row.setId(UuidCreator.getTimeOrderedEpoch());
        row.setUrl(url);
        row.setStatus(SourceStatus.PENDING.name());
        row.setAttempts(0);
        row.setNextAttemptAt(now);
        row.setCreatedAt(now);
        row.setUpdatedAt(now);
        return row;
    }

    private static ClaimedSource lease(SourcesRecord row, OffsetDateTime now) {
        row.setAttempts(row.getAttempts() + 1);
        row.setLeasedUntil(now.plus(LEASE));
        // Should nobody come back from it, it queues behind those that are due by then. In its old place, two such
        // pictures would take both leases again each time, and no other would ever get one.
        row.setNextAttemptAt(now.plus(LEASE));
        row.setUpdatedAt(now);
        row.update();
        return new ClaimedSource(row.getId(), row.getUrl(), row.getAttempts());
    }

    /**
     * Waits for the pages that are being built with this picture, and for a claim of it that is under way: what is read here
     * decides whether the caller still has it.
     */
    private SourcesRecord lock(UUID sourceId) {
        return dsl.selectFrom(SOURCES)
                .where(SOURCES.ID.eq(sourceId))
                .forNoKeyUpdate()
                .fetchSingle();
    }

    /** Every claim counts one attempt more, so another number means that somebody else has taken the picture since. */
    private static boolean isStillOf(ClaimedSource claimed, SourcesRecord source) {
        return source.getStatus().equals(SourceStatus.PENDING.name()) && source.getAttempts() == claimed.attempts();
    }

    private static void release(SourcesRecord source, OffsetDateTime now) {
        source.setLeasedUntil(null);
        source.setUpdatedAt(now);
        source.update();
    }

    /** 1, 2, 4 minutes and so on. */
    private static Duration waitAfter(int attempts) {
        // Bounded before it is computed: 2^9 minutes are more than the longest wait already.
        int doublings = Math.clamp(attempts - 1, 0, 9);
        Duration wait = Duration.ofMinutes(1L << doublings);
        return wait.compareTo(LONGEST_WAIT) < 0 ? wait : LONGEST_WAIT;
    }

    private static Condition hasStatus(SourceStatus status) {
        // In the text of the statement, so that PostgreSQL sees that the index of the pending ones fits.
        return SOURCES.STATUS.eq(DSL.inline(status.name()));
    }

    private static Condition isDue(OffsetDateTime now) {
        return hasStatus(SourceStatus.PENDING)
                .and(SOURCES.NEXT_ATTEMPT_AT.le(now))
                .and(DSL.not(isLeased(now)));
    }

    /** Whether a worker has it: false also for one that nobody ever had. */
    private static Condition isLeased(OffsetDateTime now) {
        return hasStatus(SourceStatus.PENDING)
                .and(SOURCES.LEASED_UNTIL.isNotNull())
                .and(SOURCES.LEASED_UNTIL.gt(now));
    }

    private static Asset toDomain(AssetsRecord row) {
        return new Asset(
                new ContentHash(row.getHash()),
                row.getWidth(),
                row.getHeight(),
                List.of(row.getWidths()),
                row.getFallbackWidth());
    }
}
