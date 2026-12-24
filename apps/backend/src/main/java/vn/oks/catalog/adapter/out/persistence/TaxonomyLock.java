package vn.oks.catalog.adapter.out.persistence;

import org.jooq.DSLContext;

/**
 * Keeps changes to brands and categories apart from changes to products until the transaction ends.
 * <p>
 * A page is made from the rows of both. Without this, one transaction could rename a brand and rebuild the pages it can see,
 * while another stores a product with the old name: each misses what the other has not committed, and the page stays wrong.
 * Row locks on the brands and categories would close that gap too, but the two sides take them in opposite order and would
 * end in a deadlock.
 * <p>
 * Additions take it as well, before anything else. A new category locks the row of its parent through the foreign key, and a
 * new brand the entry of its source id: a transaction that had one of those and came here afterwards could meet another that
 * is waiting for it with this lock in hand.
 * <p>
 * It is the first lock of every transaction that writes to the catalogue, before those of slugs and products: see
 * {@link vn.oks.catalog.application.port.out.TaxonomyRepository}.
 */
final class TaxonomyLock {

    /** Key of the PostgreSQL advisory lock; the identity module uses 7_100_001. */
    private static final long KEY = 7_100_002;

    private TaxonomyLock() {}

    /** For adding or changing brands or categories: waits for every product write under way and holds off new ones. */
    static void forTaxonomyChange(DSLContext dsl) {
        dsl.execute("select pg_advisory_xact_lock(?)", KEY);
    }

    /** For a change to products, any number of which can run at once. */
    static void forProductChange(DSLContext dsl) {
        dsl.execute("select pg_advisory_xact_lock_shared(?)", KEY);
    }
}
