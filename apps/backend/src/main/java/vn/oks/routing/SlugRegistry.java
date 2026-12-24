package vn.oks.routing;

import java.util.Set;
import org.jspecify.annotations.Nullable;

/** Gives out slugs. No two entities ever share one, current or former, whatever their type. */
public interface SlugRegistry {

    /**
     * Gives the entity this slug, in the transaction of the caller, which must have one. The slug the entity had
     * redirects to the new one from then on; an entity may take back a former slug of its own.
     *
     * @param visible whether the public can see the entity; false for a draft, whose slug is kept but not found
     * @throws vn.oks.shared.error.DomainException {@code routing.slug-taken} when the slug is or was the slug of another
     *     entity, {@code routing.invalid-slug} when it cannot be a slug
     */
    SlugChange assign(EntityRef entity, String slug, boolean visible);

    /**
     * Every slug the entity has or had, the ones assigned in this transaction included; none for an entity without one. What
     * all of them answer changes with a new slug and with the visibility, so these are the addresses to refresh.
     */
    Set<String> slugsOf(EntityRef entity);

    /**
     * What an assignment changed.
     *
     * @param previous the slug the entity had until now, or null when it had none or keeps it
     * @param visibilityChanged whether the public can see the page now and could not before, or the other way round
     */
    record SlugChange(String current, @Nullable String previous, boolean visibilityChanged) {}
}
