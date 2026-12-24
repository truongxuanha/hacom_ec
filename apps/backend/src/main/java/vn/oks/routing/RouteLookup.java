package vn.oks.routing;

import java.util.Optional;

/** Finds the page behind a public address. */
public interface RouteLookup {

    /** Empty for a slug nobody has or had, for text that cannot be a slug, and for an entity the public cannot see. */
    Optional<Route> find(String slug);

    /**
     * @param slug the current slug of the entity
     * @param moved whether the slug that was asked for is a former one, so the visitor must be redirected
     */
    record Route(EntityRef entity, String slug, boolean moved) {}
}
