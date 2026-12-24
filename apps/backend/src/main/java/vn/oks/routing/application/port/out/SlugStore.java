package vn.oks.routing.application.port.out;

import java.util.Optional;
import java.util.Set;
import vn.oks.routing.EntityRef;
import vn.oks.routing.RouteLookup.Route;
import vn.oks.routing.SlugRegistry.SlugChange;
import vn.oks.routing.domain.Slug;

/** The slugs of every entity, current and former. */
public interface SlugStore {

    /** Makes the slug the current one of the entity, or refuses when it is or was the slug of another. */
    SlugChange assign(EntityRef entity, Slug slug, boolean visible);

    /** Current and former ones, visible or not. */
    Set<String> slugsOf(EntityRef entity);

    /** Empty for an unknown slug and for one whose entity is not visible. */
    Optional<Route> find(String slug);
}
