package vn.oks.archfixture.ddd.domain;

import java.util.UUID;
import org.jmolecules.ddd.annotation.AggregateRoot;
import org.jmolecules.ddd.annotation.Identity;

/**
 * Violates {@code DDD}: an aggregate root that holds another aggregate root instead of its identifier.
 */
@AggregateRoot
public class LeakyOrder {

    @Identity
    private final UUID id = UUID.randomUUID();

    private final LeakyCustomer customer;

    public LeakyOrder(LeakyCustomer customer) {
        this.customer = customer;
    }

    public UUID id() {
        return id;
    }

    public LeakyCustomer customer() {
        return customer;
    }
}
