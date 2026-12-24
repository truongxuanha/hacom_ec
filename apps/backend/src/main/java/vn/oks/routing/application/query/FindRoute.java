package vn.oks.routing.application.query;

import java.util.Optional;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.oks.routing.RouteLookup;
import vn.oks.routing.application.port.out.SlugStore;
import vn.oks.routing.domain.Slug;

@Service
class FindRoute implements RouteLookup {

    private final SlugStore slugs;

    FindRoute(SlugStore slugs) {
        this.slugs = slugs;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<Route> find(String slug) {
        return Slug.isWellFormed(slug) ? slugs.find(slug) : Optional.empty();
    }
}
