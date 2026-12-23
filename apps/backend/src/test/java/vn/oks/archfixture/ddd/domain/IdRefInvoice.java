package vn.oks.archfixture.ddd.domain;

import java.util.UUID;
import org.jmolecules.ddd.annotation.AggregateRoot;
import org.jmolecules.ddd.annotation.Identity;

/**
 * Complies with {@code DDD}: refers to another aggregate by its identifier.
 */
@AggregateRoot
public class IdRefInvoice {

    @Identity
    private final UUID id = UUID.randomUUID();

    private final UUID customerId;

    public IdRefInvoice(UUID customerId) {
        this.customerId = customerId;
    }

    public UUID id() {
        return id;
    }

    public UUID customerId() {
        return customerId;
    }
}
