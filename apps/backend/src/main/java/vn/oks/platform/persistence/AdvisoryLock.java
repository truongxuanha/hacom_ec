package vn.oks.platform.persistence;

import org.jooq.DSLContext;

/**
 * The advisory locks of the application. PostgreSQL knows them by number only and has one set of numbers per database, so
 * every number is listed here.
 * <p>
 * Never change a number, nor the text given to {@link #acquireFor}: during a deployment the old and the new version run side
 * by side and have to wait for each other.
 * <p>
 * Each is held until the transaction ends. Without one it would be released at once, so asking for it then throws an {@link
 * IllegalStateException}.
 */
public enum AdvisoryLock {
    /** Identity: while the first administrator is created. */
    BOOTSTRAP_ADMIN(7_100_001),

    /** Catalog: between changes to brands and categories and changes to products. */
    CATALOG_TAXONOMY(7_100_002),

    /** Media: while a worker takes the next picture, so that no more are fetched at once than allowed. */
    MEDIA_CLAIM(7_100_003),

    /** Media: while finished pictures are announced. */
    MEDIA_ANNOUNCE(7_100_004);

    private final long key;

    AdvisoryLock(long key) {
        this.key = key;
    }

    /** Waits until nobody else holds the lock, shared or not. */
    public void acquire(DSLContext dsl) {
        RunningTransaction.require("An advisory lock");
        dsl.execute("select pg_advisory_xact_lock(?)", key);
    }

    /** Waits for a holder that is not sharing; any number can share it at once. */
    public void acquireShared(DSLContext dsl) {
        RunningTransaction.require("An advisory lock");
        dsl.execute("select pg_advisory_xact_lock_shared(?)", key);
    }

    /**
     * For one lock per entity.
     *
     * @param text starts with the schema and table it is about, such as {@code routing.slugs:}, so that two modules never
     *     lock the same one by accident
     */
    public static void acquireFor(DSLContext dsl, String text) {
        RunningTransaction.require("An advisory lock");
        dsl.execute("select pg_advisory_xact_lock(hashtextextended(?, 0))", text);
    }
}
