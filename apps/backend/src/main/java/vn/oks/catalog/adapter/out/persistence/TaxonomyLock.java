package vn.oks.catalog.adapter.out.persistence;

import org.jooq.DSLContext;

/**
 * Keeps changes to brands and categories apart from changes to products until the transaction ends.
 * <p>
 * A page is made from the rows of both. Without this, one transaction could rename a brand and rebuild the pages it can see,
 * while another stores a product with the old name: each misses what the other has not committed, and the page stays wrong.
 * Row locks on the brands and categories would close that gap too, but the two sides take them in opposite order and would
 * end in a deadlock.
 */
final class TaxonomyLock {

    /** Key of the PostgreSQL advisory lock; the identity module uses 7_100_001. */
    private static final long KEY = 7_100_002;

    private TaxonomyLock() {}

    /** For a change to brands or categories: waits for every product write under way and holds off new ones. */
    static void forTaxonomyChange(DSLContext dsl) {
        dsl.execute("select pg_advisory_xact_lock(?)", KEY);
    }

    /** For a change to products, any number of which can run at once. */
    static void forProductChange(DSLContext dsl) {
        dsl.execute("select pg_advisory_xact_lock_shared(?)", KEY);
    }
}
