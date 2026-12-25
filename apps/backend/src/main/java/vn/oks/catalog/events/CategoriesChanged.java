package vn.oks.catalog.events;

import java.util.Set;

/**
 * Categories were added, or are different now. Published in the transaction of the change; one event for a whole import batch.
 *
 * @param slugs the addresses that answer differently now: the slug of each new category, and every slug, current or former,
 *     of each one that got another; empty when no address has changed
 * @param allCategories the current slug of every category there is, changed or not: the page of a category also names what it
 *     is inside, its neighbours and what is inside it
 */
public record CategoriesChanged(Set<String> slugs, Set<String> allCategories) {

    public CategoriesChanged {
        slugs = Set.copyOf(slugs);
        allCategories = Set.copyOf(allCategories);
    }
}
