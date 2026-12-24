package vn.oks.catalog.events;

import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * The public pages of these products are different now, or are there or gone. Published in the transaction of the change; one
 * event for a whole import batch.
 */
public record ProductsChanged(List<Change> changes) {

    public ProductsChanged {
        changes = List.copyOf(changes);
    }

    /**
     * @param slugs the current slug and, after a rename, the former one
     * @param categoryIds primary categories before and after
     */
    public record Change(UUID productId, Set<String> slugs, Set<UUID> categoryIds) {

        public Change {
            slugs = Set.copyOf(slugs);
            categoryIds = Set.copyOf(categoryIds);
        }
    }
}
