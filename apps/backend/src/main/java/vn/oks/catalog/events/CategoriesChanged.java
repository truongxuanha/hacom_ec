package vn.oks.catalog.events;

import java.util.Set;

/**
 * Categories were added, or are different now. Published in the transaction of the change; one event for a whole import batch.
 * The pages of other categories can be different as well: they name what they are inside and what is inside them.
 *
 * @param slugs every address these categories have or had
 */
public record CategoriesChanged(Set<String> slugs) {

    public CategoriesChanged {
        slugs = Set.copyOf(slugs);
    }
}
