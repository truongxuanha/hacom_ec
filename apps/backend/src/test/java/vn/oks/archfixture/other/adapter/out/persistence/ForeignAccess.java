package vn.oks.archfixture.other.adapter.out.persistence;

import vn.oks.jooq.identity.Identity;

/**
 * Violates {@code GENERATED_JOOQ_ONLY_IN_OWN_MODULE_OUTBOUND_ADAPTERS}: the "other" module reads the identity schema.
 */
public class ForeignAccess {

    public String schemaName() {
        return Identity.IDENTITY.getName();
    }
}
