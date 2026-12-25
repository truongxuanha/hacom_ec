package vn.oks.catalog.events;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * The public pages of these products are different now, or are there or gone, or other categories list them. Published in the
 * transaction of the change; one event for a whole import batch.
 */
public record ProductsChanged(List<Change> changes) {

    public ProductsChanged {
        changes = List.copyOf(changes);
    }

    /**
     * @param slugs the addresses that answer differently now: the current slug, and every former one as well when the slug
     *     or the visibility of the product has changed; empty when its own page is the same and only the lists are not
     * @param categories the categories whose pages are different now, with everything they are inside: all that listed the
     *     product before or do so after when it came or went, or has another card, brand or primary category; those it was
     *     added to or taken from when only that has changed; empty when only its own page has changed
     * @param listed whether the page with all products can be different now: the product came or went, has another card, or
     *     is in other categories, since that page also shows how many products each top category has. A product without a
     *     category is on that page too
     */
    public record Change(UUID productId, Set<String> slugs, Set<CategoryPage> categories, boolean listed) {

        public Change {
            slugs = Set.copyOf(slugs);
            categories = Set.copyOf(categories);
        }

        /** With these slugs in addition. */
        public Change withSlugs(Set<String> more) {
            Set<String> all = new HashSet<>(slugs);
            all.addAll(more);
            return new Change(productId, all, categories, listed);
        }
    }

    /** @param slug the address of the category now, not a former one */
    public record CategoryPage(UUID id, String slug) {}
}
