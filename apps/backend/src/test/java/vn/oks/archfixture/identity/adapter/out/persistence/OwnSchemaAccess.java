package vn.oks.archfixture.identity.adapter.out.persistence;

import vn.oks.jooq.identity.Identity;

/**
 * Complies with {@code GENERATED_JOOQ_ONLY_IN_OWN_MODULE_OUTBOUND_ADAPTERS}: the identity module's outbound adapter reads
 * the identity schema.
 */
public class OwnSchemaAccess {

    public String schemaName() {
        return Identity.IDENTITY.getName();
    }
}
