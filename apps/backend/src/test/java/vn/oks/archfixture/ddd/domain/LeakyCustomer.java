package vn.oks.archfixture.ddd.domain;

import java.util.UUID;
import org.jmolecules.ddd.annotation.AggregateRoot;
import org.jmolecules.ddd.annotation.Identity;

/**
 * An aggregate root that {@code LeakyOrder} references directly.
 */
@AggregateRoot
public class LeakyCustomer {

    @Identity
    private final UUID id = UUID.randomUUID();

    public UUID id() {
        return id;
    }
}
